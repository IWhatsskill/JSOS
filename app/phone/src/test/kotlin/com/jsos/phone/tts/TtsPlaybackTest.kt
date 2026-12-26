package com.jsos.phone.tts

import com.jsos.core.openclaw.FakeGateway
import com.jsos.core.openclaw.Methods
import com.jsos.phone.core.GatewaySettings
import com.jsos.phone.audio.SpeechMotionFrame
import com.jsos.phone.hud.HudReadingSource
import com.jsos.phone.ui.MainDispatcherRule
import com.jsos.phone.ui.TestRuntime
import com.jsos.phone.ui.awaitRequest
import com.jsos.phone.ui.forGateway
import com.jsos.phone.ui.testClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class TtsPlaybackTest {
    @Test
    fun longAnswersKeepTheLastSyllableAndStopDoesNotContinue() {
        for (size in listOf(3999, 4000, 4001, 11128)) {
            val text = "a".repeat(3899) + "\uD83D\uDE00" + "b".repeat(size - 3901) + " Endwort"
            val parts = speechParts(text)
            assertEquals(text, parts.joinToString(""))
            assertTrue(parts.all { it.length <= 3900 && !it.last().isHighSurrogate() })
        }
        val text = "First sentence. ".repeat(600) + "Endwort"
        runtime.tts.read(text)
        assertEquals(1, runtime.ttsEngine.spoken.size)
        runtime.ttsEngine.finish()
        assertEquals(2, runtime.ttsEngine.spoken.size)
        runtime.tts.stop()
        runtime.ttsEngine.finish()
        assertEquals(2, runtime.ttsEngine.spoken.size)
    }

    @get:Rule
    val main = MainDispatcherRule()

    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = testClient(scope)
    private val runtime = TestRuntime(client)

    @After
    fun tearDown() {
        runtime.talk.stop()
        client.close()
        scope.cancel()
        gateway.close()
    }

    /** `speaking` turns true a moment before the engine has the text; wait for the text itself. */
    private suspend fun awaitSpoken() =
        withTimeout(5_000) {
            while (runtime.ttsEngine.spoken.isEmpty()) delay(10)
        }

    private suspend fun connectAndAsk(text: String) {
        runtime.saveSettings(GatewaySettings.forGateway(gateway))
        runtime.connect()
        withTimeout(5_000) { client.connectionState.first { it is com.jsos.core.openclaw.ConnectionState.Connected } }
        assertTrue(client.sendMessage(text))
        gateway.awaitRequest(Methods.CHAT_SEND)
    }

    @Test
    fun automaticReadingSkipsTheLocalImageLineButKeepsBothParagraphs() = runBlocking<Unit> {
        runtime.tts.setEnabled(true)
        connectAndAsk("Bildprobe")
        gateway.pushChatEvent("run-1", "final", "Anfang.\n\nMEDIA:/example/photos/demo.png\n\nEnde.")
        awaitSpoken()
        assertEquals(listOf("Anfang. Ende."), runtime.ttsEngine.spoken)
    }

    @Test
    fun `reads a finished reply aloud as plain text when enabled`() =
        runBlocking<Unit> {
            runtime.tts.setEnabled(true)
            assertEquals(true, runtime.ttsEnabledSaved)
            connectAndAsk("hallo")

            gateway.pushChatEvent("run-1", "final", "**Zwei** Termine\n- Zahnarzt")

            awaitSpoken()
            assertEquals(listOf("Zwei Termine • Zahnarzt"), runtime.ttsEngine.spoken)
            assertTrue(runtime.tts.speaking.value)
            val answer = client.messages.value.last { it.role == com.jsos.core.openclaw.Role.Assistant }
            val chat = HudReadingSource.Chat(checkNotNull(client.currentSessionKey.value))
            val queued = HudQueuedReading(chat, answer.id)
            assertEquals(queued, runtime.tts.queuedReading.value)
            assertEquals(null, runtime.tts.readingSource.value)
            runtime.ttsEngine.playFirstWord()
            assertEquals(chat, runtime.tts.readingSource.value)
            assertEquals(queued, runtime.tts.queuedReading.value)
            runtime.ttsEngine.finish()
            withTimeout(5_000) { runtime.tts.speaking.first { !it } }
            assertEquals(null, runtime.tts.readingSource.value)
            assertEquals(null, runtime.tts.queuedReading.value)
        }

    @Test
    fun `local reply acknowledgement follows the audio decision and works while reading is off`() =
        runBlocking<Unit> {
            val playback = runtime.tts
            connectAndAsk("Erste Frage")
            val silent = async(start = CoroutineStart.UNDISPATCHED) { playback.processedReplies.first() }
            gateway.pushChatEvent("run-1", "final", "Stumme Antwort")
            val silentId = withTimeout(5_000) { silent.await() }
            assertEquals(client.messages.value.last().id, silentId)
            assertFalse(playback.speaking.value)
            assertTrue(runtime.ttsEngine.spoken.isEmpty())

            playback.setEnabled(true)
            val answerId = "second-answer"
            assertTrue(client.sendMessage("Zweite Frage", localMessageId = null, assistantMessageId = answerId))
            gateway.awaitRequest(Methods.CHAT_SEND)
            val reading = async(start = CoroutineStart.UNDISPATCHED) { playback.processedReplies.first { it == answerId } }
            gateway.pushChatEvent("run-2", "final", "Vorgelesene Antwort")
            withTimeout(5_000) { reading.await() }
            assertTrue(playback.speaking.value)
            assertEquals(listOf("Vorgelesene Antwort"), runtime.ttsEngine.spoken)
            runtime.ttsEngine.finish()
            withTimeout(5_000) { playback.speaking.first { !it } }
        }

    @Test
    fun `temporary speech reads only new replies and restores the saved off choice`() =
        runBlocking<Unit> {
            val playback = runtime.tts
            connectAndAsk("erst vorher")
            gateway.pushChatEvent("run-1", "final", "Alte Antwort")
            withTimeout(5_000) { client.messages.first { messages -> messages.any { it.content == "Alte Antwort" } } }
            delay(300)
            assertFalse(playback.enabled.value)

            playback.setForcedEnabled(true)
            assertTrue(playback.enabled.value)
            assertEquals(null, runtime.ttsEnabledSaved)
            assertTrue(runtime.ttsEngine.spoken.isEmpty())

            assertTrue(client.sendMessage("jetzt"))
            gateway.awaitRequest(Methods.CHAT_SEND)
            gateway.pushChatEvent("run-2", "final", "Neue Antwort")
            awaitSpoken()
            assertEquals(listOf("Neue Antwort"), runtime.ttsEngine.spoken)

            playback.setForcedEnabled(false)
            assertFalse(playback.enabled.value)
            assertFalse(playback.speaking.value)
            assertEquals(null, runtime.ttsEnabledSaved)
        }

    @Test
    fun `forcing speech keeps saved on and defers an explicit preference change`() {
        val playback = runtime.tts
        playback.setEnabled(true)
        playback.setForcedEnabled(true)
        playback.setForcedEnabled(false)
        assertTrue(playback.enabled.value)
        assertEquals(true, runtime.ttsEnabledSaved)

        playback.setForcedEnabled(true)
        playback.toggle()
        assertTrue(playback.enabled.value)
        assertEquals(false, runtime.ttsEnabledSaved)
        playback.setForcedEnabled(false)
        assertFalse(playback.enabled.value)
    }

    @Test
    fun `TTS OUT routes the voice to the glasses or the phone and gives the route back, OFF stays silent`() =
        runBlocking<Unit> {
            val engine = FakeTtsEngine()
            var output = TtsOutput.GLASSES
            val routes = CopyOnWriteArrayList<TtsOutput?>()
            val playback =
                TtsPlayback(client, runtime.talk, engine, scope, enabledInitially = true, output = { output }, route = {
                    routes +=
                        it
                })
            connectAndAsk("hallo")

            gateway.pushChatEvent("run-1", "final", "Erste Antwort")
            withTimeout(5_000) { while (engine.spoken.isEmpty()) delay(10) }
            engine.finish()
            withTimeout(5_000) { playback.speaking.first { !it } }
            assertEquals(listOf(TtsOutput.GLASSES, null), routes.toList())

            output = TtsOutput.OFF
            assertTrue(client.sendMessage("noch was"))
            gateway.pushChatEvent("run-2", "final", "Zweite Antwort")
            delay(300)
            assertEquals(listOf("Erste Antwort"), engine.spoken)
            assertEquals(null, playback.queuedReading.value)
            playback.release()
        }

    @Test
    fun `avatar waits for real audio and ignores stopped or replaced turns`() {
        val callbacks = mutableListOf<(SpeechMotionFrame) -> Unit>()
        val completions = mutableListOf<(Boolean) -> Unit>()
        val frames = mutableListOf<SpeechMotionFrame?>()
        val engine = object : TtsEngine {
            override val ready = true
            override val provider = "test"
            override fun speak(text: String, onDone: (Boolean) -> Unit) = error("Expected tracked playback")
            override fun stop() = Unit
            override fun release() = Unit
            override fun speakTracked(
                text: String,
                voice: String?,
                onMotion: (SpeechMotionFrame) -> Unit,
                onDone: (Boolean) -> Unit,
            ) {
                callbacks += onMotion
                completions += onDone
            }
        }
        val playback = TtsPlayback(client, runtime.talk, engine, scope, onReadingMotion = { frames += it })
        val chat = HudReadingSource.Chat("first")
        val room = HudReadingSource.Extension("room")
        val loud = SpeechMotionFrame(1, 1, .7f)
        playback.readFor(chat, "First reply")
        assertEquals(HudQueuedReading(chat), playback.queuedReading.value)
        assertEquals(null, playback.readingSource.value)
        callbacks[0](loud.copy(level = 0f))
        assertEquals(null, playback.readingSource.value)
        callbacks[0](loud)
        assertEquals(chat, playback.readingSource.value)
        val firstGeneration = frames.last()!!.generation
        callbacks[0](loud.copy(level = 0f))
        assertEquals(chat, playback.readingSource.value)
        playback.readFor(room, "Second reply")
        assertEquals(null, playback.readingSource.value)
        callbacks[0](loud)
        completions[0](true)
        assertEquals(HudQueuedReading(room), playback.queuedReading.value)
        assertEquals(null, playback.readingSource.value)
        callbacks[1](loud)
        assertEquals(room, playback.readingSource.value)
        assertTrue(frames.last()!!.generation > firstGeneration)
        playback.stop()
        assertEquals(null, playback.queuedReading.value)
        callbacks[1](loud)
        assertEquals(null, frames.last())
        assertEquals(null, playback.readingSource.value)
        playback.readFor(chat, "Final reply")
        callbacks[2](loud)
        completions[2](false)
        assertEquals(null, playback.queuedReading.value)
        assertEquals(null, playback.readingSource.value)
        assertEquals(null, frames.last())
    }

    @Test
    fun `unselected default chat has stable identity and disabling clears its queued reply before speech`() =
        runBlocking<Unit> {
            val engine = FakeTtsEngine()
            val immediate = CoroutineScope(scope.coroutineContext + Dispatchers.Unconfined)
            val playback = TtsPlayback(client, runtime.talk, engine, immediate, enabledInitially = true)
            assertEquals(null, client.currentSessionKey.value)
            val answer = client.appendLocalMessage(com.jsos.core.openclaw.Role.Assistant, "Antwort", voice = false)
            val queued = withTimeout(5_000) { playback.queuedReading.first { it != null } }
            assertEquals(HudQueuedReading(HudReadingSource.Chat("main"), answer.id), queued)
            assertEquals(null, playback.readingSource.value)
            playback.setEnabled(false)
            assertEquals(null, playback.queuedReading.value)
            engine.playFirstWord()
            assertEquals(null, playback.readingSource.value)
        }

    @Test
    fun `failure to start restores the visible reply and releases the audio route`() {
        val engine = object : TtsEngine {
            override val ready = true
            override val provider = "test"
            override fun speak(text: String, onDone: (Boolean) -> Unit): Unit = throw IllegalStateException()
            override fun stop() = Unit
            override fun release() = Unit
        }
        val routes = mutableListOf<TtsOutput?>()
        val completion = mutableListOf<Boolean>()
        val playback = TtsPlayback(client, runtime.talk, engine, scope, route = routes::add)
        playback.readFor(HudReadingSource.Extension("room"), "Antwort", onDone = { completion += it })
        assertEquals(listOf(false), completion)
        assertEquals(listOf(TtsOutput.GLASSES, null), routes)
        assertEquals(null, playback.queuedReading.value)
        assertEquals(null, playback.readingSource.value)
        assertFalse(playback.speaking.value)
    }

    @Test
    fun `a late completion leaves the next utterance routed and stop clears it`() {
        val callbacks = mutableListOf<(Boolean) -> Unit>()
        val routes = mutableListOf<TtsOutput?>()
        val completion = mutableListOf<Boolean>()
        val engine =
            object : TtsEngine {
                override val ready = true
                override val provider = "test"

                override fun speak(
                    text: String,
                    onDone: (Boolean) -> Unit,
                ) {
                    callbacks += onDone
                }

                override fun stop() = Unit

                override fun release() = Unit
            }
        val playback = TtsPlayback(client, runtime.talk, engine, scope, route = { routes += it })

        playback.read("old", onDone = { completion += it })
        playback.read("new", onDone = { completion += it })
        callbacks[0](true)
        assertTrue(playback.speaking.value)
        assertEquals(listOf(TtsOutput.GLASSES, TtsOutput.GLASSES), routes)

        playback.stop()
        callbacks[1](true)
        assertFalse(playback.speaking.value)
        assertEquals(listOf(TtsOutput.GLASSES, TtsOutput.GLASSES, null), routes)
        assertEquals(listOf(false, false), completion)
    }

    @Test
    fun `stays silent when disabled, for spoken messages and during live talk`() =
        runBlocking<Unit> {
            connectAndAsk("hallo")
            gateway.pushChatEvent("run-1", "final", "leise")
            delay(300)
            assertTrue(runtime.ttsEngine.spoken.isEmpty())

            runtime.tts.setEnabled(true)
            client.appendLocalMessage(com.jsos.core.openclaw.Role.Assistant, "aus dem Gespraech", voice = true)
            delay(300)
            assertTrue(runtime.ttsEngine.spoken.isEmpty())

            runtime.startLiveTalk()
            gateway.awaitRequest(Methods.TALK_SESSION_CREATE)
            withTimeout(5_000) { runtime.talk.state.first { it is com.jsos.core.openclaw.TalkState.Listening } }
            assertTrue(client.sendMessage("noch was"))
            gateway.awaitRequest(Methods.CHAT_SEND)
            gateway.pushChatEvent("run-2", "final", "waehrend des Anrufs")
            delay(300)
            assertTrue(runtime.ttsEngine.spoken.isEmpty())
            runtime.stopLiveTalk()
        }

    @Test
    fun newRepliesFromCoreAndWebReadInOrderOnceWithOneContinuousBusyState() = runBlocking<Unit> {
        runtime.tts.setEnabled(true)
        connectAndAsk("eins")
        gateway.pushChatEvent("run-1", "final", "Erste Antwort")
        awaitSpoken()

        gateway.pushChatEvent("run-web", "final", "Zweite Antwort")
        gateway.pushRaw("""{"type":"event","event":"session.message","payload":{"sessionKey":"${gateway.mainSessionKey}","runId":"run-web","messageId":"web-message","message":{"role":"assistant","content":"Zweite Antwort"}}}""")
        gateway.pushChatEvent("run-other", "final", "Anderer Chat", sessionKey = "agent:lab:other")
        gateway.pushRaw("""{"type":"event","event":"session.message","payload":{"sessionKey":"${gateway.mainSessionKey}","runId":"run-delivered","messageId":"delivered-message","message":{"role":"assistant","content":"Dritte Antwort"}}}""")
        delay(300)
        assertEquals(listOf("Erste Antwort"), runtime.ttsEngine.spoken)
        assertTrue(runtime.tts.speaking.value)
        assertEquals(0, runtime.ttsEngine.stops)

        runtime.ttsEngine.finish()
        assertTrue(runtime.tts.speaking.value)
        assertEquals(listOf("Erste Antwort", "Zweite Antwort"), runtime.ttsEngine.spoken)
        runtime.ttsEngine.finish()
        assertTrue(runtime.tts.speaking.value)
        assertEquals(listOf("Erste Antwort", "Zweite Antwort", "Dritte Antwort"), runtime.ttsEngine.spoken)
        runtime.ttsEngine.finish()
        assertFalse(runtime.tts.speaking.value)
    }

    @Test
    fun quietModeAllowsDirectAnswersButSuppressesUnsolicitedSpeechAndOldQueue() = runBlocking<Unit> {
        val silent = java.util.concurrent.atomic.AtomicBoolean(true)
        val reader = TtsPlayback(client, runtime.talk, runtime.ttsEngine, scope, enabledInitially = true, quiet = silent::get)
        connectAndAsk("eine Frage")
        gateway.pushChatEvent("run-1", "final", "Erste Antwort")
        awaitSpoken()
        gateway.pushChatEvent("run-external", "final", "Stille Meldung")
        delay(300)
        runtime.ttsEngine.finish()
        assertEquals(listOf("Erste Antwort"), runtime.ttsEngine.spoken)
        assertFalse(reader.speaking.value)
        silent.set(false)
        gateway.pushChatEvent("run-unmuted", "final", "Neue Meldung")
        withTimeout(5_000) { reader.speaking.first { it } }
        gateway.pushChatEvent("run-waiting", "final", "In der Warteschlange")
        delay(200)
        silent.set(true)
        reader.quietChanged()
        assertFalse(reader.speaking.value)
        silent.set(false)
        runtime.ttsEngine.finish()
        assertEquals(listOf("Erste Antwort", "Neue Meldung"), runtime.ttsEngine.spoken)
        assertTrue(reader.enabled.value)
    }

    @Test
    fun switchingTheChatDiscardsAutomaticRepliesAndStopsTheOldChatAudio() = runBlocking<Unit> {
        runtime.tts.setEnabled(true)
        connectAndAsk("eins")
        gateway.pushChatEvent("run-1", "final", "Erste Antwort")
        awaitSpoken()
        gateway.pushChatEvent("run-web", "final", "Wartende Antwort")
        delay(300)
        assertEquals(listOf("Erste Antwort"), runtime.ttsEngine.spoken)
        client.switchSession("agent:lab:other", loadHistory = false)
        withTimeout(5_000) { runtime.tts.speaking.first { !it } }
        runtime.ttsEngine.finish()
        assertEquals(listOf("Erste Antwort"), runtime.ttsEngine.spoken)
        assertEquals(1, runtime.ttsEngine.stops)
    }

    @Test
    fun temporarySpeechDoesNotOptIntoWebReplies() = runBlocking<Unit> {
        runtime.tts.setForcedEnabled(true)
        connectAndAsk("eins")
        gateway.pushChatEvent("run-1", "final", "Eigene Antwort")
        awaitSpoken()
        gateway.pushChatEvent("run-web", "final", "Web-Antwort")
        delay(300)
        runtime.ttsEngine.finish()
        assertEquals(listOf("Eigene Antwort"), runtime.ttsEngine.spoken)
        assertFalse(runtime.tts.speaking.value)
    }

    @Test
    fun `stop cuts the current utterance and discards queued replies`() =
        runBlocking<Unit> {
            runtime.tts.setEnabled(true)
            connectAndAsk("eins")
            gateway.pushChatEvent("run-1", "final", "erste Antwort")
            awaitSpoken()
            gateway.pushChatEvent("run-web-stop", "final", "Wartende Antwort")
            delay(300)
            assertEquals(listOf("erste Antwort"), runtime.ttsEngine.spoken)

            runtime.tts.stop()
            runtime.ttsEngine.finish()

            assertFalse(runtime.tts.speaking.value)
            assertEquals(listOf("erste Antwort"), runtime.ttsEngine.spoken)
            assertEquals(1, runtime.ttsEngine.stops)
            runtime.tts.setEnabled(false)
            assertEquals(false, runtime.ttsEnabledSaved)
        }

    @Test fun explicitReadOnceDoesNotChangeTheSavedModeAndUsesTheGlasses() {
        val routes = mutableListOf<TtsOutput?>()
        val playback = TtsPlayback(client, runtime.talk, runtime.ttsEngine, scope,
            enabledInitially = false, output = { TtsOutput.OFF }, route = routes::add,
            onEnabledChanged = { error("one-shot changed stored setting") })
        assertFalse(playback.readOnceOnGlasses(HudReadingSource.Chat("test"), " "))
        assertTrue(playback.readOnceOnGlasses(HudReadingSource.Chat("test"), "Einmal"))
        assertEquals(listOf("Einmal"), runtime.ttsEngine.spoken)
        assertFalse(playback.enabled.value)
        assertEquals(TtsOutput.GLASSES, routes.last())
        playback.stop()
        assertFalse(playback.speaking.value)
        assertEquals(null, routes.last())
    }
}
