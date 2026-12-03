package com.jsos.phone.core

import com.jsos.core.openclaw.ChatMessage
import com.jsos.core.openclaw.Role
import com.jsos.core.openclaw.TalkState
import com.jsos.core.protocol.Envelope
import com.jsos.core.protocol.HelloBody
import com.jsos.core.protocol.LinkCarrier
import com.jsos.core.protocol.LinkTypes
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.WatchAction
import com.jsos.core.protocol.WatchMessage
import com.jsos.core.protocol.WatchOption
import com.jsos.core.protocol.WatchResult
import com.jsos.core.protocol.WatchSnapshot
import com.jsos.core.protocol.WatchWire
import com.jsos.extension.phone.ExtensionHudEntry
import com.jsos.extension.phone.ExtensionWatchChannel
import com.jsos.extension.phone.ExtensionWatchState
import com.jsos.phone.tts.TtsOutput
import com.jsos.phone.ui.testClient
import com.jsos.transport.rokid.CarrierKind
import com.jsos.transport.rokid.HudLinkState
import com.jsos.transport.wear.WearLink
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WatchCompanionTest {
    private val codec get() = ProtocolJson.codec

    private class PairedWatch(var reject: Int = 0) : LinkCarrier {
        var attempts = 0
        override val name = "test-wear"
        lateinit var receiver: LinkCarrier.Listener
        val sent = mutableListOf<Envelope>()
        private var greeted = false
        override fun start(listener: LinkCarrier.Listener) { receiver = listener; listener.onUp() }
        override fun stop() = Unit
        override fun sendFrame(text: String): Boolean {
            val packet = ProtocolJson.decode(text)
            if (packet.type == WatchWire.STATE) {
                attempts++
                if (reject > 0) { reject--; return false }
            }
            sent += packet
            if (packet.type == LinkTypes.HELLO && !greeted) {
                greeted = true
                val hello = HelloBody("watch", "test", session = "watch-1", watchControls = true)
                send(Envelope(type = LinkTypes.HELLO, seq = 1, body = ProtocolJson.codec.encodeToJsonElement(HelloBody.serializer(), hello)))
            }
            return true
        }
        fun send(packet: Envelope) = receiver.onFrame(ProtocolJson.encode(packet))
    }

    private class Channel : ExtensionWatchChannel {
        override val id = "test-bridge"
        override val label = "Testkanal"
        override val state = MutableStateFlow(ExtensionWatchState("initial", "Sitzung A", true, false, true, true,
            listOf(ExtensionHudEntry("Agent", "Antwort im Kanal"))))
        val messages = mutableListOf<String>()
        var stops = 0
        override fun send(expectedContext: String, text: String): Boolean {
            if (expectedContext != state.value.context) return false
            messages += text
            return true
        }
        override fun stop(expectedContext: String): Boolean {
            if (expectedContext != state.value.context) return false
            stops++
            return true
        }
    }

    private inner class Fixture(private val time: TestScope, failures: Int = 0) {
        val carrier = PairedWatch(failures)
        val link = WearLink("core", "test", time.backgroundScope, { carrier })
        val client = testClient(time.backgroundScope)
        val bridge = Channel()
        val visibleHud = MutableStateFlow<HudLinkState>(HudLinkState.Off)
        val reading = MutableStateFlow<Pair<String, Boolean>?>(null)
        val darkVoice = MutableStateFlow(true)
        var darkRequests = 0
        private var n = 0
        init {
            WatchCompanion(link, client, MutableStateFlow(emptyList()), MutableStateFlow(listOf(bridge)),
                MutableStateFlow(emptySet()), MutableStateFlow(emptySet()), MutableStateFlow(TalkState.Idle),
                MutableStateFlow(null), MutableStateFlow(""), MutableStateFlow(TtsOutput.PHONE), visibleHud, reading, darkVoice,
                setOutput = { }, setLive = { false }, setDark = { darkRequests++; true }, scope = time.backgroundScope).start()
            link.start()
            step()
        }
        fun step() { time.advanceTimeBy(220); time.runCurrent() }
        fun snap(): WatchSnapshot = carrier.sent.last { it.type == WatchWire.STATE }.let {
            codec.decodeFromJsonElement(WatchSnapshot.serializer(), it.body)
        }
        fun command(kind: String, value: String = "", context: String = snap().context, id: String = "command-" + (++n)): String {
            val action = WatchAction(id, context, kind, value)
            carrier.send(Envelope(type = WatchWire.ACTION, seq = 100L + n, body = codec.encodeToJsonElement(WatchAction.serializer(), action)))
            step()
            return id
        }
        fun result(id: String): WatchResult = carrier.sent.asReversed().filter { it.type == WatchWire.RESULT }
            .map { codec.decodeFromJsonElement(WatchResult.serializer(), it.body) }.first { it.id == id }
    }

    @Test fun bridgeSpeechIsBoundToOneVisitAndDoesNotNeedAnOpenClawConnection() = runTest {
        val f = Fixture(this)
        try {
            val core = f.snap()
            assertFalse(core.connected)
            assertFalse(WatchWire.SEND in core.capabilities)
            assertTrue(f.result(f.command(WatchWire.CHANNEL_OPEN, f.bridge.id)).ok)
            val a = f.snap()
            assertEquals(f.bridge.label, a.agentName)
            assertEquals("Antwort im Kanal", a.messages.single().text)
            assertNull(f.client.currentSessionKey.value)
            val id = f.command(WatchWire.SEND, "mein Diktat")
            assertTrue(f.result(id).ok)
            f.command(WatchWire.SEND, "mein Diktat", a.context, id)
            assertEquals(listOf("mein Diktat"), f.bridge.messages)
            f.bridge.state.value = f.bridge.state.value.copy(context = "second", sessionName = "Sitzung B")
            f.step()
            assertFalse(f.result(f.command(WatchWire.SEND, "zu spät", a.context)).ok)
            assertFalse(f.result(f.command(WatchWire.CHANNEL_STOP, context = a.context)).ok)
            assertEquals(0, f.bridge.stops)
            assertTrue(f.result(f.command(WatchWire.CHANNEL_STOP)).ok)
            assertEquals(1, f.bridge.stops)
            assertTrue(f.result(f.command(WatchWire.CHANNEL_CLOSE)).ok)
            assertFalse(f.result(f.command(WatchWire.SEND, "falscher Chat")).ok)
            assertEquals(listOf("mein Diktat"), f.bridge.messages)
            assertEquals("core", f.snap().currentChannel)
        } finally { f.client.close() }
    }

    @Test fun onlyTheConfirmedRunningHudMayAcknowledgeAWatchDisplayRequest() = runTest {
        val f = Fixture(this)
        try {
            f.visibleHud.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "old", "peer-1")
            f.reading.value = "peer-1" to false
            f.step()
            assertFalse(WatchWire.HUD_DARK in f.snap().capabilities)
            f.visibleHud.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "new", "peer-2", watchDisplayControl = true)
            f.step()
            assertFalse(f.snap().hudDarkKnown)
            f.reading.value = "peer-2" to false
            f.step()
            val id = f.command(WatchWire.HUD_DARK)
            assertEquals(1, f.darkRequests)
            assertFalse(f.snap().hudDark)
            f.reading.value = "peer-2" to true
            f.step()
            assertTrue(f.result(id).ok)
            assertTrue(f.snap().hudDark)
            val timeout = f.command(WatchWire.HUD_WAKE)
            advanceTimeBy(3_100)
            runCurrent()
            assertFalse(f.result(timeout).ok)
        } finally { f.client.close() }
    }

    @Test fun refusedSnapshotIsRetriedOnceWithoutAnotherUiEvent() = runTest {
        val recovered = Fixture(this, failures = 1)
        try {
            assertEquals(2, recovered.carrier.attempts)
            assertEquals("core", recovered.snap().currentChannel)
            advanceTimeBy(3_000)
            assertEquals(2, recovered.carrier.attempts)
        } finally { recovered.client.close() }
    }

    @Test fun repeatedSnapshotRefusalStopsAfterFourAttempts() = runTest {
        val failing = Fixture(this, failures = 100)
        try {
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(4, failing.carrier.attempts)
            assertTrue(failing.carrier.sent.none { it.type == WatchWire.STATE })
        } finally { failing.client.close() }
    }

    @Test fun retriesObserveNewStateAndStopWhenTheSamePairedNodeLosesTheLink() = runTest {
        val f = Fixture(this)
        try {
            f.carrier.reject = 100
            f.bridge.state.value = f.bridge.state.value.copy(sessionName = "Neue Sitzung")
            f.command(WatchWire.CHANNEL_OPEN, f.bridge.id)
            val attempts = f.carrier.attempts
            f.link.stop()
            runCurrent()
            advanceTimeBy(2_000)
            assertEquals(attempts, f.carrier.attempts)
        } finally { f.client.close() }
    }

    @Test fun largeMultilingualCatalogAndTextFitInOneWearPacketAndKeepSelectedEntries() {
        val strange = "船😎\n\t\u0001\"".repeat(150)
        val rows = (0..640).map { WatchOption(it.toString() + strange, strange, strange, strange) }
        val current = rows.last().id
        val raw = WatchSnapshot("visit", sessionName = strange, agentName = strange, modelName = strange,
            currentSession = current, currentModel = current, currentChannel = current,
            sessions = rows, models = rows, channels = rows, transcript = strange, output = strange,
            messages = List(24) { WatchMessage("assistant", strange.repeat(3), strange) })
        val safe = WatchPayload.fit(raw)
        assertTrue(safe.moreSessions && safe.moreModels && safe.moreChannels)
        assertEquals(WatchPayload.handle(current), safe.sessions.first().id)
        assertEquals(safe.currentSession, safe.sessions.first().id)
        assertEquals(safe.currentModel, safe.models.first().id)
        assertEquals(safe.currentChannel, safe.channels.first().id)
        assertTrue(safe.messages.isNotEmpty())
        val packet = Envelope(type = WatchWire.STATE, seq = 2, body = codec.encodeToJsonElement(WatchSnapshot.serializer(), safe))
        val bytes = ProtocolJson.encode(packet).toByteArray().size
        assertTrue("snapshot contained " + bytes + " bytes", bytes <= WatchPayload.MAX_BYTES)
    }

    @Test fun recentConversationKeepsTheRealMessageAndAnUnambiguousLimit() {
        val rows = listOf(ChatMessage("a", Role.User, "x".repeat(12_000), 1),
            ChatMessage("b", Role.Assistant, "Die vollständige neue Antwort.", 2))
        val slice = WatchCompanion.watchMessages(rows)
        assertEquals(2, slice.size)
        assertEquals("a", slice.first().id)
        assertTrue(slice.first().text.startsWith("…"))
        assertEquals(rows[1].content, slice.last().text)
        assertEquals("assistant", slice.last().role)
    }
}
