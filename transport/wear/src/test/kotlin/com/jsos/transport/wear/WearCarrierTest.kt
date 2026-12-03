package com.jsos.transport.wear

import com.jsos.core.protocol.LinkCarrier
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WearCarrierTest {
    private class FakeMessaging : WearMessaging {
        var nodes = listOf<String>()
        var sendSucceeds = true
        var holdSend = false
        var held: ((Boolean) -> Unit)? = null
        val sent = mutableListOf<Pair<String, String>>()
        var listening = false
        private var onMessage: ((String, ByteArray) -> Unit)? = null

        var lookups = 0
        var topology: (() -> Unit)? = null

        override fun connectedNodes(onResult: (List<String>) -> Unit) {
            lookups++
            onResult(nodes)
        }

        override fun observeTopology(onChanged: () -> Unit) { topology = onChanged }

        override fun send(
            nodeId: String,
            bytes: ByteArray,
            onResult: (Boolean) -> Unit,
        ) {
            sent += nodeId to String(bytes, Charsets.UTF_8)
            if (holdSend) held = onResult else onResult(sendSucceeds)
        }

        override fun listen(onMessage: (String, ByteArray) -> Unit) {
            listening = true
            this.onMessage = onMessage
        }

        override fun stopListening() {
            listening = false
            onMessage = null
        }

        fun deliver(
            nodeId: String,
            text: String,
        ) = onMessage?.invoke(nodeId, text.toByteArray(Charsets.UTF_8))
    }

    private class Events : LinkCarrier.Listener {
        var ups = 0
        var downs = mutableListOf<String?>()
        val frames = mutableListOf<String>()
        val failures = mutableListOf<String>()

        override fun onUp() {
            ups += 1
        }

        override fun onDown(reason: String?) {
            downs += reason
        }

        override fun onFrame(text: String) {
            frames += text
        }

        override fun onFailure(message: String) {
            failures += message
        }
    }

    private val messaging = FakeMessaging()
    private val events = Events()

    @Test
    fun `a failed send wakes lookup even after long idle`() = runTest {
        val carrier = WearCarrier(messaging, backgroundScope)
        messaging.nodes = listOf("watch")
        carrier.start(events)
        advanceTimeBy(600_001)
        val before = messaging.lookups
        messaging.sendSucceeds = false
        carrier.sendFrame("attempt")
        messaging.nodes = listOf("new")
        advanceTimeBy(1)
        assertTrue(messaging.lookups > before)
        assertEquals(2, events.ups)
        carrier.stop()
    }

    @Test
    fun `quiet ten minutes use bounded fallback and a changed peer reconnects immediately`() = runTest {
        val carrier = WearCarrier(messaging, backgroundScope)
        messaging.nodes = listOf("watch")
        carrier.start(events)
        advanceTimeBy(600_001)
        assertTrue("quiet lookups=${messaging.lookups}", messaging.lookups in 10..16)
        val before = messaging.lookups
        messaging.nodes = listOf("replacement")
        messaging.topology?.invoke()
        advanceTimeBy(1)
        assertEquals(before + 1, messaging.lookups)
        assertEquals(2, events.ups)
        assertEquals(1, events.downs.size)
        carrier.stop()
        messaging.topology?.invoke()
        advanceTimeBy(120_000)
        assertEquals(before + 1, messaging.lookups)
    }

    @Test
    fun `a different node gets a fresh handshake and an old send failure cannot disconnect it`() = runTest {
        val carrier = WearCarrier(messaging, backgroundScope)
        messaging.nodes = listOf("first")
        carrier.start(events)
        advanceTimeBy(1)
        messaging.holdSend = true
        assertTrue(carrier.sendFrame("queued"))
        messaging.nodes = listOf("second")
        advanceTimeBy(6_000)
        assertEquals(2, events.ups)
        assertEquals(1, events.downs.size)
        messaging.held?.invoke(false)
        messaging.deliver("first", "late")
        assertTrue(events.frames.isEmpty())
        assertTrue(carrier.sendFrame("new"))
        assertEquals("second", messaging.sent.last().first)
        carrier.stop()
    }

    @Test
    fun `the carrier waits for the other device and comes up when it appears`() =
        runTest {
            val carrier = WearCarrier(messaging, backgroundScope)
            carrier.start(events)
            advanceTimeBy(1)

            assertTrue(messaging.listening)
            assertEquals(0, events.ups)
            assertFalse(carrier.sendFrame("hello"))

            messaging.nodes = listOf("watch-node")
            advanceTimeBy(6_000)

            assertEquals(1, events.ups)
            assertTrue(carrier.sendFrame("hello"))
            assertEquals("watch-node" to "hello", messaging.sent.single())

            // The node list does not change: no second up.
            advanceTimeBy(20_000)
            assertEquals(1, events.ups)
        }

    @Test
    fun `a frame proves the peer is there even before the node list knows`() =
        runTest {
            val carrier = WearCarrier(messaging, backgroundScope)
            carrier.start(events)
            advanceTimeBy(1)

            messaging.deliver("phone-node", "{\"type\":\"link.hello\"}")

            assertEquals(1, events.ups)
            assertEquals(listOf("{\"type\":\"link.hello\"}"), events.frames)
            assertTrue(carrier.sendFrame("answer"))
            assertEquals("phone-node", messaging.sent.single().first)
        }

    @Test
    fun `the link goes down when the device leaves or a send is refused`() =
        runTest {
            val carrier = WearCarrier(messaging, backgroundScope)
            messaging.nodes = listOf("watch-node")
            carrier.start(events)
            advanceTimeBy(1)
            assertEquals(1, events.ups)

            messaging.nodes = emptyList()
            advanceTimeBy(6_000)
            assertEquals(listOf("the other device is away"), events.downs)
            assertFalse(carrier.sendFrame("gone"))

            messaging.nodes = listOf("watch-node")
            advanceTimeBy(6_000)
            assertEquals(2, events.ups)
            messaging.sendSucceeds = false
            carrier.sendFrame("refused")
            assertEquals(2, events.downs.size)

            carrier.stop()
            assertFalse(messaging.listening)
        }
}
