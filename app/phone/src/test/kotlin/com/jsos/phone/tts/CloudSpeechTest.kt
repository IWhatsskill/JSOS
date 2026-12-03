package com.jsos.phone.tts

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class CloudSpeechTest {
    private val server = MockWebServer().apply { start() }
    private val base = server.url("/v1").toString().trimEnd('/')
    private val speech = CloudSpeech(elevenLabsBase = base, openAiBase = base)
    private val mp3 = byteArrayOf(0x49, 0x44, 0x33, 0x04, 0x00)

    @After
    fun tearDown() = server.close()

    private fun audio() =
        MockResponse
            .Builder()
            .code(200)
            .body(Buffer().write(mp3))
            .build()

    private fun json(text: String?) = Json.parseToJsonElement(text.orEmpty()).jsonObject

    @Test
    fun `elevenlabs speaks with the 2x model and the key in its header`() =
        runBlocking<Unit> {
            server.enqueue(audio())

            val clip = speech.elevenLabs("el-key", "voice-1", "Hallo")

            assertArrayEquals(mp3, clip)
            val request = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("/v1/text-to-speech/voice-1/stream", request.url.encodedPath)
            assertEquals("el-key", request.headers["xi-api-key"])
            val body = json(request.body?.utf8())
            assertEquals("Hallo", body["text"]?.jsonPrimitive?.content)
            assertEquals(TtsCatalog.ELEVENLABS_MODEL, body["model_id"]?.jsonPrimitive?.content)
        }

    @Test
    fun `openai speaks mp3 with the chosen model and voice`() =
        runBlocking<Unit> {
            server.enqueue(audio())

            val clip = speech.synthesize(TtsSettings(provider = TtsProvider.OPENAI, openAiKey = "oa-key"), "Hallo")

            assertArrayEquals(mp3, clip)
            val request = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("/v1/audio/speech", request.url.encodedPath)
            assertEquals("Bearer oa-key", request.headers["Authorization"])
            val body = json(request.body?.utf8())
            assertEquals(TtsCatalog.DEFAULT_OPENAI_MODEL, body["model"]?.jsonPrimitive?.content)
            assertEquals("cedar", body["voice"]?.jsonPrimitive?.content)
            assertEquals("mp3", body["response_format"]?.jsonPrimitive?.content)
            assertEquals("1.0", body["speed"]?.jsonPrimitive?.content)
        }

    @Test
    fun `the 2x speed goes with both voices, elevenlabs only when it is not the default`() =
        runBlocking<Unit> {
            server.enqueue(audio())
            server.enqueue(audio())
            speech.synthesize(TtsSettings(provider = TtsProvider.OPENAI, openAiKey = "k", speed = 1.2f), "Hallo")
            speech.elevenLabs("k", "v", "Hallo", speed = 0.8f)

            val openAi = json(server.takeRequest(5, TimeUnit.SECONDS)!!.body?.utf8())
            assertEquals("1.2", openAi["speed"]?.jsonPrimitive?.content)
            val elevenLabs = json(server.takeRequest(5, TimeUnit.SECONDS)!!.body?.utf8())
            assertEquals(
                "0.8",
                elevenLabs["voice_settings"]
                    ?.jsonObject
                    ?.get("speed")
                    ?.jsonPrimitive
                    ?.content,
            )
        }

    @Test
    fun `the account's voices are listed and a refused key says only the status`() =
        runBlocking<Unit> {
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(200)
                    .body("""{"voices":[{"voice_id":"v1","name":"Rachel"},{"voice_id":"v2"},{"name":"broken"}]}""")
                    .build(),
            )
            assertEquals(listOf(TtsVoice("v1", "Rachel"), TtsVoice("v2", "v2")), speech.elevenLabsVoices("el-key"))

            server.enqueue(
                MockResponse
                    .Builder()
                    .code(401)
                    .body("""{"detail":"invalid key el-key"}""")
                    .build(),
            )
            try {
                speech.elevenLabsVoices("el-key")
                fail("a refused key must fail")
            } catch (refused: CloudSpeech.Failure) {
                assertEquals("ElevenLabs answered HTTP 401", refused.message)
                assertFalse(refused.message.orEmpty().contains("el-key"))
            }
        }

    @Test
    fun `an extension can read with another voice of the provider, an unknown one is ignored`() =
        runBlocking<Unit> {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val player =
                object : AudioClipPlayer {
                    override fun play(
                        clip: ByteArray,
                        onDone: (interrupted: Boolean) -> Unit,
                    ) = onDone(false)

                    override fun stop() = Unit
                }
            val settings = TtsSettings(provider = TtsProvider.OPENAI, openAiKey = "k")
            val engine = SwitchingTtsEngine({ settings }, FakeTtsEngine(), speech, player, scope)
            try {
                server.enqueue(audio())
                server.enqueue(audio())
                engine.speakAs("Eins", "coral")
                val first = json(server.takeRequest(5, TimeUnit.SECONDS)!!.body?.utf8())
                assertEquals("coral", first["voice"]?.jsonPrimitive?.content)
                engine.speakAs("Zwei", "no-such-voice")
                val second = json(server.takeRequest(5, TimeUnit.SECONDS)!!.body?.utf8())
                assertEquals("cedar", second["voice"]?.jsonPrimitive?.content)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `a failing cloud voice hands the reply to the device voice, a working one plays the clip`() =
        runBlocking<Unit> {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val device = FakeTtsEngine()
            val played = CopyOnWriteArrayList<ByteArray>()
            val player =
                object : AudioClipPlayer {
                    override fun play(
                        clip: ByteArray,
                        onDone: (interrupted: Boolean) -> Unit,
                    ) {
                        played += clip
                        onDone(false)
                    }

                    override fun stop() = Unit
                }
            var settings = TtsSettings(provider = TtsProvider.OPENAI, openAiKey = "oa-key")
            val fallbacks = CopyOnWriteArrayList<String>()
            val engine =
                SwitchingTtsEngine({ settings }, device, speech, player, scope, onFallback = { fallbacks += it })
            try {
                assertEquals("OpenAI", engine.provider)

                server.enqueue(audio())
                engine.speak("Eins")
                withTimeout(5_000) { while (played.isEmpty()) delay(10) }
                assertArrayEquals(mp3, played.single())
                assertTrue(device.spoken.isEmpty())

                server.enqueue(MockResponse.Builder().code(500).build())
                engine.speak("Zwei")
                withTimeout(5_000) { while (device.spoken.isEmpty()) delay(10) }
                assertEquals(listOf("Zwei"), device.spoken)
                assertEquals(listOf("OpenAI answered HTTP 500"), fallbacks)

                // Not set up: straight to the device voice, no request.
                settings = TtsSettings(provider = TtsProvider.ELEVENLABS, elevenLabsKey = "el-key")
                engine.speak("Drei")
                assertEquals(listOf("Zwei", "Drei"), device.spoken)
                assertEquals(2, server.requestCount)
            } finally {
                scope.cancel()
            }
        }
}
