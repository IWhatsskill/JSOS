package com.jsos.core.openclaw

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PcmBacklogTest {
    @Test
    fun fullTwoMinuteBurstRetainsEveryFrameInOrderAndStopsImmediately() {
        val budget = PcmBacklog()
        val buffer = java.util.concurrent.LinkedBlockingQueue<Int>(PcmBacklog.MAX_PACKETS)
        repeat(6_000) { index -> assertTrue(budget.offer(960, 24_000) { buffer.offer(index) }) }
        assertFalse(budget.offer(960, 24_000) { error("overflow must not enqueue") })
        repeat(3_000) { index ->
            assertEquals(index, buffer.remove())
            budget.consumed(960, 24_000)
        }
        repeat(3_000) { assertTrue(budget.offer(960, 24_000) { buffer.offer(6_000 + it) }) }
        assertEquals(6_000, buffer.size)
        assertEquals(8_999, buffer.last())
        buffer.clear()
        budget.clear()
        assertFalse(budget.offer(960, 24_000) { false })
        repeat(12_000) { index -> assertTrue(budget.offer(480, 24_000) { buffer.offer(index) }) }
        assertEquals(0, buffer.remove())
        assertFalse(budget.offer(2, 24_000) { true })
    }
}

class TalkSessionTest {
    private lateinit var gateway: FakeGateway
    private lateinit var scope: CoroutineScope
    private lateinit var client: OpenClawClient
    private lateinit var mic: FakeTalkAudioInput
    private lateinit var speaker: FakeTalkAudioOutput
    private lateinit var talk: TalkSession
    private var now = 1_000_000L

    @BeforeEach
    fun setUp() {
        gateway = FakeGateway()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        client =
            OpenClawClient(
                identity = DeviceIdentity.fromSeed(ByteArray(32) { it.toByte() }, InMemoryIdentityStore()),
                scope = scope,
                backoff = ReconnectBackoff(baseMs = 20, maxMs = 40, random = Random(1)),
                clock = { 1_700_000_000_000L },
                requestTimeoutMs = 3_000,
            )
        mic = FakeTalkAudioInput()
        speaker = FakeTalkAudioOutput()
        talk = TalkSession(client, mic, speaker, scope, clock = { now })
    }

    @AfterEach
    fun tearDown() {
        talk.stop()
        client.close()
        scope.cancel()
        gateway.close()
    }

    private suspend fun connect() {
        client.connect(gateway.start())
        withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
    }

    private suspend fun awaitRequest(method: String): JsonObject =
        withTimeout(5_000) {
            var found: JsonObject? = null
            while (found == null) {
                val next = gateway.requests.receive()
                if (next.string("method") == method) found = next
            }
            found
        }

    private suspend fun startListening() {
        talk.start()
        awaitRequest(Methods.TALK_SESSION_CREATE)
        withTimeout(5_000) { talk.state.first { it is TalkState.Listening } }
    }

    @Test
    fun `GPT-Live is created without a forced consult route, other models keep it`() =
        runBlocking<Unit> {
            connect()

            talk.start()
            val gptLive = awaitRequest(Methods.TALK_SESSION_CREATE)
            val params = gptLive["params"]?.jsonObject
            assertEquals(TalkSession.DEFAULT_REALTIME_MODEL, params?.get("model")?.jsonPrimitive?.content)
            assertNull(params?.get("brain"))
            talk.stop()

            val realtime =
                TalkSession(
                    client,
                    FakeTalkAudioInput(),
                    FakeTalkAudioOutput(),
                    scope,
                    clock = { now },
                    realtimeModel = "gpt-realtime-2.1",
                )
            realtime.start()
            val other = awaitRequest(Methods.TALK_SESSION_CREATE)
            assertEquals(
                "agent-consult",
                other["params"]
                    ?.jsonObject
                    ?.get("brain")
                    ?.jsonPrimitive
                    ?.content,
            )
            realtime.stop()
        }

    @Test
    fun `start creates the session like 2x and streams microphone frames`() =
        runBlocking<Unit> {
            connect()

            talk.start()

            val create = awaitRequest(Methods.TALK_SESSION_CREATE).objectOrNull("params")
            assertEquals("agent:main:main", create.string("sessionKey"))
            assertEquals("openai", create.string("provider"))
            assertEquals("realtime", create.string("mode"))
            assertEquals("gateway-relay", create.string("transport"))
            // GPT-Live routes to the agent itself; the consult route is only for other models.
            assertNull(create.string("brain"))
            assertEquals("gpt-live-1-codex", create.string("model"))
            withTimeout(5_000) { talk.state.first { it is TalkState.Listening } }
            assertEquals(1, mic.starts.get())
            assertEquals(1, speaker.starts.get())
            assertTrue(talk.isActive)

            val frame = FakeTalkAudioInput.quietFrame(480)
            assertTrue(mic.push(frame))

            val append = awaitRequest(Methods.TALK_SESSION_APPEND_AUDIO).objectOrNull("params")
            assertEquals("talk-1", append.string("sessionId"))
            assertEquals(Base64.getEncoder().encodeToString(frame), append.string("audioBase64"))
        }

    @Test
    fun `muted frames never reach relay and stop clears mute`() =
        runBlocking<Unit> {
            connect()
            startListening()
            talk.setInputMuted(true)
            assertTrue(mic.push(FakeTalkAudioInput.loudFrame()))
            assertEquals(0, talk.micLevel.value)
            assertNull(withTimeoutOrNull(300) { awaitRequest(Methods.TALK_SESSION_APPEND_AUDIO) })
            talk.setInputMuted(false)
            assertTrue(mic.push(FakeTalkAudioInput.quietFrame()))
            awaitRequest(Methods.TALK_SESSION_APPEND_AUDIO)
            talk.setInputMuted(true)
            talk.stop()
            assertEquals(false, talk.inputMuted.value)
        }

    @Test
    fun delayedSpeakerAudioStillGatesEchoAndStopImmediatelyReleasesIt() = runBlocking<Unit> {
        connect()
        startListening()
        talk.gateMicrophoneDuringPlayback = true
        speaker.buffered = true
        now += 20_000
        assertTrue(mic.push(FakeTalkAudioInput.loudFrame()))
        assertNull(withTimeoutOrNull(250) { awaitRequest(Methods.TALK_SESSION_APPEND_AUDIO) })
        talk.stopSpeaking()
        assertFalse(speaker.hasPendingAudio())
        assertTrue(mic.push(FakeTalkAudioInput.quietFrame()))
        awaitRequest(Methods.TALK_SESSION_APPEND_AUDIO)
    }

    @Test
    fun `assistant audio plays and gates the microphone until it has been heard`() =
        runBlocking<Unit> {
            connect()
            startListening()
            val pcm = ByteArray(48_000) { 1 } // one second of assistant audio gates the mic for 1.25 s

            gateway.pushTalkEvent("audio") { put("audioBase64", Base64.getEncoder().encodeToString(pcm)) }

            withTimeout(5_000) { talk.state.first { it is TalkState.Speaking } }
            assertEquals(1, speaker.written.size)
            // Even loud input is not fed back while the speaker plays: interruption is server-side.
            assertTrue(mic.push(FakeTalkAudioInput.loudFrame()))
            assertNull(withTimeoutOrNull(300) { awaitRequest(Methods.TALK_SESSION_APPEND_AUDIO) })
            assertNull(withTimeoutOrNull(100) { awaitRequest(Methods.TALK_SESSION_CANCEL_OUTPUT) })

            gateway.pushTalkEvent("clear")
            withTimeout(5_000) { talk.state.first { it is TalkState.Listening } }
            assertEquals(1, speaker.clears.get())

            now += 1_300 // the gate has run out
            assertTrue(mic.push(FakeTalkAudioInput.quietFrame()))
            awaitRequest(Methods.TALK_SESSION_APPEND_AUDIO)
            talk.stopSpeaking()
            assertEquals(2, speaker.clears.get())
        }

    @Test
    fun `with the microphone ungated, speech during playback reaches the relay`() =
        runBlocking<Unit> {
            connect()
            talk.gateMicrophoneDuringPlayback = false
            startListening()
            val pcm = ByteArray(48_000) { 1 }

            gateway.pushTalkEvent("audio") { put("audioBase64", Base64.getEncoder().encodeToString(pcm)) }
            withTimeout(5_000) { talk.state.first { it is TalkState.Speaking } }
            assertTrue(mic.push(FakeTalkAudioInput.loudFrame()))

            awaitRequest(Methods.TALK_SESSION_APPEND_AUDIO)
            assertNull(withTimeoutOrNull(100) { awaitRequest(Methods.TALK_SESSION_CANCEL_OUTPUT) })
            gateway.pushTalkEvent("clear")
            withTimeout(5_000) { talk.state.first { it is TalkState.Listening } }
            assertEquals(1, speaker.clears.get())
        }

    @Test
    fun `clear drops delayed audio of the cancelled turn but the next answer still plays`() =
        runBlocking<Unit> {
            connect()
            talk.gateMicrophoneDuringPlayback = false
            startListening()

            fun audio(
                turn: String,
                response: String,
                value: Byte,
                relay: String = "relay-1",
            ) = gateway.pushTalkEvent("audio") {
                put("relaySessionId", relay)
                putJsonObject("talkEvent") { put("turnId", turn) }
                put("responseId", response)
                put("audioBase64", Base64.getEncoder().encodeToString(byteArrayOf(value, 0)))
            }

            fun clear(turn: String) =
                gateway.pushTalkEvent("clear") {
                    put("relaySessionId", "relay-1")
                    putJsonObject("talkEvent") { put("turnId", turn) }
                }
            audio("a", "r-a", 1)
            withTimeout(5_000) { talk.state.first { it is TalkState.Speaking } }
            clear("a")
            withTimeout(5_000) { talk.state.first { it is TalkState.Listening } }
            audio("a", "r-a", 2)
            audio("unrelated", "other", 3, relay = "another-call")
            audio("b", "r-b", 4)
            withTimeout(5_000) { talk.state.first { it is TalkState.Speaking } }
            clear("a")
            audio("b", "r-b", 5)
            withTimeout(5_000) { while (speaker.written.none { it.first() == 5.toByte() }) delay(5) }
            assertEquals(listOf(1, 4, 5), speaker.written.map { it.first().toInt() })
            assertEquals(1, speaker.clears.get())
            assertTrue(talk.isActive)
        }

    @Test
    fun `transcripts flow out and a final one returns to listening`() =
        runBlocking<Unit> {
            connect()
            startListening()
            val seen = CopyOnWriteArrayList<TalkTranscript>()
            val collector =
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    talk.transcripts.collect { seen += it }
                }

            gateway.pushTalkEvent("transcript") {
                put("role", "user")
                put("text", "wie spät")
                put("final", false)
            }
            gateway.pushTalkEvent("transcript") {
                put("role", "assistant")
                put("text", "Es ist drei Uhr.")
                put("final", true)
            }

            withTimeout(5_000) { while (seen.size < 2) delay(10) }
            assertEquals(listOf("user" to false, "assistant" to true), seen.map { it.role to it.final })
            assertEquals("Es ist drei Uhr.", seen[1].text)
            assertIs<TalkState.Listening>(talk.state.value)
            collector.cancel()
        }

    private suspend fun transcript(
        text: String = "JSOS, leiser",
        role: String = "user",
        final: Boolean = true,
        item: String? = null,
        turn: String? = null,
    ): TalkTranscript =
        kotlinx.coroutines.coroutineScope {
            val result = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { talk.transcripts.first() } }
            gateway.pushTalkEvent("transcript") {
                put("role", role)
                put("text", text)
                put("final", final)
                item?.let { put("itemId", it) }
                turn?.let { putJsonObject("talkEvent") { put("turnId", it) } }
            }
            result.await()
        }

    @Test
    fun `local commands only claim scoped final user turns once across turn aliases`() =
        runBlocking {
            connect()
            startListening()
            assertFalse(talk.isCurrentUserCommand(transcript(final = false, item = "one")))
            assertFalse(talk.isCurrentUserCommand(transcript(role = "assistant", item = "one")))
            val first = transcript(item = "one", turn = "turn-one")
            assertFalse(talk.isCurrentUserCommand(first.copy()))
            assertTrue(talk.isCurrentUserCommand(first))
            assertFalse(talk.isCurrentUserCommand(first))
            assertFalse(talk.isCurrentUserCommand(transcript(item = "one")))
            assertFalse(talk.isCurrentUserCommand(transcript(turn = "turn-one")))
            assertTrue(talk.isCurrentUserCommand(transcript(item = "two")))
            val delayed = transcript(item = "three")
            talk.stop()
            assertFalse(talk.isCurrentUserCommand(delayed))
            startListening()
            assertTrue(talk.isCurrentUserCommand(transcript(item = "one", turn = "turn-one")))
        }

    @Test
    fun `old relay finals expire and near duplicate legacy transcripts do not double execute`() =
        runBlocking {
            connect()
            startListening()
            assertTrue(talk.isCurrentUserCommand(transcript()))
            assertFalse(talk.isCurrentUserCommand(transcript("  JSOS,   leiser! ")))
            assertFalse(talk.isCurrentUserCommand(transcript(item = "late-id")))
            now += 3_000
            assertTrue(talk.isCurrentUserCommand(transcript()))
            val stale = transcript(item = "stale")
            now += 20_000
            assertFalse(talk.isCurrentUserCommand(stale))
            val oldCall = transcript(item = "abandoned")
            talk.stop()
            startListening()
            assertFalse(talk.isCurrentUserCommand(oldCall))
        }

    @Test
    fun `tool calls run through the chat and report their result`() =
        runBlocking<Unit> {
            connect()
            startListening()

            gateway.pushTalkEvent("toolCall") {
                put("callId", "call-7")
                put("name", "calendar.today")
            }

            val call = awaitRequest(Methods.TALK_CLIENT_TOOL_CALL).objectOrNull("params")
            assertEquals("call-7", call.string("callId"))
            assertEquals("calendar.today", call.string("name"))
            assertEquals("relay-1", call.string("relaySessionId"))
            gateway.pushChatEvent("tool-run-1", "delta", "Zwei")
            gateway.pushChatEvent("tool-run-1", "final", "Zwei Termine.")

            val result = awaitRequest(Methods.TALK_SESSION_SUBMIT_TOOL_RESULT).objectOrNull("params")
            assertEquals("talk-1", result.string("sessionId"))
            assertEquals("call-7", result.string("callId"))
            assertEquals("Zwei Termine.", result.objectOrNull("result").string("text"))
        }

    @Test
    fun `stopped pending create cannot start devices or replace the next call`() =
        runBlocking<Unit> {
            connect()
            gateway.holdTalkCreate = true
            talk.start()
            val old = awaitRequest(Methods.TALK_SESSION_CREATE).string("id")!!
            talk.stop()
            talk.start()
            val current = awaitRequest(Methods.TALK_SESSION_CREATE).string("id")!!
            gateway.answerTalkCreate(current)
            withTimeout(5_000) { talk.state.first { it is TalkState.Listening } }
            gateway.answerTalkCreate(old, "abandoned-talk")
            val close = awaitRequest(Methods.TALK_SESSION_CLOSE)
            assertEquals("abandoned-talk", close.objectOrNull("params").string("sessionId"))
            assertTrue(talk.isActive)
            assertIs<TalkState.Listening>(talk.state.value)
            assertEquals(1, mic.starts.get())
            assertEquals(1, speaker.starts.get())
        }

    @Test
    fun terminalErrorReleasesMicAndOutputAndIgnoresLateEvents() = runBlocking<Unit> {
        connect()
        startListening()
        gateway.pushTalkEvent("error") { put("message", "unavailable") }
        val failed = withTimeout(5_000) { talk.state.first { it is TalkState.Error } }
        assertEquals("unavailable", (failed as TalkState.Error).message)
        assertFalse(talk.isActive)
        assertEquals(1, mic.stops.get())
        awaitRequest(Methods.TALK_SESSION_CLOSE)
        gateway.pushTalkEvent("close")
        delay(50)
        assertEquals(failed, talk.state.value)
    }

    @Test
    fun `close event, stop and connection loss end the session`() =
        runBlocking<Unit> {
            connect()
            startListening()

            gateway.pushTalkEvent("close")
            withTimeout(5_000) { talk.state.first { it is TalkState.Idle } }
            assertEquals(1, mic.stops.get())
            assertFalse(talk.isActive)

            startListening()
            talk.stop()
            assertEquals("talk-1", awaitRequest(Methods.TALK_SESSION_CLOSE).objectOrNull("params").string("sessionId"))
            assertIs<TalkState.Idle>(talk.state.value)

            gateway.enqueueUpgrade()
            startListening()
            gateway.closeLatest()
            val lost = withTimeout(5_000) { talk.state.first { it is TalkState.Error } }
            assertEquals("Connection lost", (lost as TalkState.Error).message)
        }
}
