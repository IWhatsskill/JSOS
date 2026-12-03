package com.jsos.phone.voice

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudTranscribersTest {
    private val server = MockWebServer().apply { start() }
    private val http = OkHttpClient()
    private val speech = Utterance(ByteArray(24_000))

    @After
    fun tearDown() = server.close()

    private fun base() = server.url("/v1").toString().trimEnd('/')

    @Test
    fun `OpenAI gets gpt-transcribe, the words as keywords, German and English, the key as bearer`() =
        runBlocking<Unit> {
            server.enqueue(MockResponse.Builder().body("""{"text":" Assistant, wie spät ist es? "}""").build())
            val openAi = OpenAiTranscriber(key = { "oa-key" }, http = { http }, base = base())
            val result = openAi.transcribe(speech, "de", listOf("Assistant", "Workbench"))
            assertEquals(Transcript.Text("Assistant, wie spät ist es?"), result)

            val request = server.takeRequest()
            assertEquals("/v1/audio/transcriptions", request.url.encodedPath)
            assertEquals("Bearer oa-key", request.headers["Authorization"])
            val body = request.body!!.utf8()
            assertTrue(body.contains("name=\"model\"\r\n\r\ngpt-transcribe"))
            assertTrue(body.contains("name=\"keywords[]\"\r\n\r\nAssistant"))
            assertTrue(body.contains("name=\"keywords[]\"\r\n\r\nWorkbench"))
            assertTrue(body.contains("name=\"languages[]\"\r\n\r\nde"))
            assertTrue(body.contains("name=\"languages[]\"\r\n\r\nen"))
            assertTrue(body.contains("filename=\"speech.wav\""))
        }

    @Test
    fun `ElevenLabs gets Scribe v2, the words as keyterms, the language, the key in its header`() =
        runBlocking<Unit> {
            server.enqueue(
                MockResponse.Builder().body("""{"text":"Review, schreib Mama.","language_code":"deu"}""").build(),
            )
            val eleven = ElevenLabsTranscriber(key = { "xi-key" }, http = { http }, base = base())
            assertEquals(
                Transcript.Text("Review, schreib Mama."),
                eleven.transcribe(speech, "de", listOf("Review", "Mama")),
            )

            val request = server.takeRequest()
            assertEquals("/v1/speech-to-text", request.url.encodedPath)
            assertEquals("xi-key", request.headers["xi-api-key"])
            val body = request.body!!.utf8()
            assertTrue(body.contains("name=\"model_id\"\r\n\r\nscribe_v2"))
            assertTrue(body.contains("name=\"keyterms\"\r\n\r\nReview"))
            assertTrue(body.contains("name=\"keyterms\"\r\n\r\nMama"))
            assertTrue(body.contains("name=\"language_code\"\r\n\r\nde"))
            assertTrue(body.contains("name=\"tag_audio_events\"\r\n\r\nfalse"))
        }

    @Test
    fun `a refused key says the status only, a missing key says where to set it, empty text is no speech`() =
        runBlocking<Unit> {
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(401)
                    .body("""{"error":"bad key"}""")
                    .build(),
            )
            server.enqueue(MockResponse.Builder().body("""{"text":""}""").build())
            val openAi = OpenAiTranscriber(key = { "oa-key" }, http = { http }, base = base())
            assertEquals(Transcript.Failed("OpenAI refused (HTTP 401)"), openAi.transcribe(speech, "de", emptyList()))
            assertEquals(Transcript.NoSpeech, openAi.transcribe(speech, "de", emptyList()))

            assertNull(openAi.unavailable())
            assertNotNull(OpenAiTranscriber(key = { "" }).unavailable())
            assertNotNull(ElevenLabsTranscriber(key = { " " }).unavailable())
            assertEquals(listOf("en", "de"), OpenAiTranscriber.languagesFor("en"))
        }
}
