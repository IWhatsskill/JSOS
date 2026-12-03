package com.jsos.core.protocol

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LinkSessionTest {
    /** In-memory carrier; frames go straight to the peer carrier's listener. */
    private class FakeCarrier(
        override val name: String,
    ) : LinkCarrier {
        var listener: LinkCarrier.Listener? = null
        var peer: FakeCarrier? = null
        val sent = mutableListOf<String>()
        var stopped = 0
        var writable = true

        override fun start(listener: LinkCarrier.Listener) {
            this.listener = listener
        }

        override fun stop() {
            stopped += 1
            listener = null
        }

        override fun sendFrame(text: String): Boolean {
            sent += text
            if (!writable) return false
            val target = peer?.listener ?: return false
            target.onFrame(text)
            return true
        }

        fun up() = listener?.onUp()

        fun down(reason: String?) = listener?.onDown(reason)

        fun hellos() = sent.count { it.contains("\"type\":\"link.hello\"") }
    }

    /** Runs everything due now, including the sessions' background coroutines. */
    private fun kotlinx.coroutines.test.TestScope.settle() = advanceTimeBy(1)

    private fun pair(): Pair<FakeCarrier, FakeCarrier> {
        val a = FakeCarrier("a")
        val b = FakeCarrier("b")
        a.peer = b
        b.peer = a
        return a to b
    }

    @Test
    fun `a peer hello before carrier up cannot make the link ready`() {
        runTest {
            val core = LinkSession(HelloBody("core", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            val hud = LinkSession(HelloBody("hud", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            val (a, b) = pair()
            val received = mutableListOf<Envelope>()
            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { hud.incoming.collect { received += it } }
            a.writable = false
            core.attach(a)
            hud.attach(b)

            // CXR-L can receive a HUD hello before the local SDK permits outgoing frames.
            b.up()
            settle()
            assertIs<LinkState.Connecting>(core.state.value)
            assertIs<LinkState.Handshaking>(hud.state.value)
            assertFalse(core.send(SurfaceTypes.HUD_DOCUMENT, buildJsonObject {}))

            a.writable = true
            a.up()
            settle()
            assertIs<LinkState.Ready>(core.state.value)
            assertIs<LinkState.Ready>(hud.state.value)
            assertTrue(core.send(SurfaceTypes.HUD_DOCUMENT, buildJsonObject { put("revision", JsonPrimitive(1)) }))
            settle()
            assertEquals(SurfaceTypes.HUD_DOCUMENT, received.single().type)

            val coreHellos = a.hellos()
            val hudHellos = b.hellos()
            advanceTimeBy(LinkSession.HELLO_INTERVAL_MS * 20)
            assertEquals(coreHellos, a.hellos(), "hello replies must stop after both peers become ready")
            assertEquals(hudHellos, b.hellos(), "hello replies must stop after both peers become ready")
        }
    }

    @Test
    fun `a failed hello reply stays retryable when the same peer greets again`() {
        runTest {
            val core = LinkSession(HelloBody("core", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            val hud = LinkSession(HelloBody("hud", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            val (a, b) = pair()
            a.writable = false
            core.attach(a)
            hud.attach(b)
            a.up()
            b.up()
            settle()

            assertIs<LinkState.Handshaking>(core.state.value)
            assertIs<LinkState.Handshaking>(hud.state.value)
            val repeatedHello = b.sent.single()
            a.writable = true
            a.listener?.onFrame(repeatedHello)
            settle()

            assertIs<LinkState.Ready>(core.state.value)
            assertIs<LinkState.Ready>(hud.state.value)
            val coreHellos = a.hellos()
            val hudHellos = b.hellos()
            advanceTimeBy(LinkSession.HELLO_INTERVAL_MS * 20)
            assertEquals(coreHellos, a.hellos())
            assertEquals(hudHellos, b.hellos())
        }
    }

    @Test
    fun `two sessions greet each other once per side and exchange envelopes`() =
        runTest {
            val logA = mutableListOf<String>()
            val core =
                LinkSession(HelloBody("core", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime }, logA::add)
            val hud = LinkSession(HelloBody("hud", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            val (a, b) = pair()
            val received = mutableListOf<Envelope>()
            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { hud.incoming.collect { received += it } }

            core.attach(a)
            hud.attach(b)
            assertIs<LinkState.Connecting>(core.state.value)
            a.up()
            b.up()
            settle()

            val ready = assertIs<LinkState.Ready>(core.state.value)
            assertEquals("hud", ready.peer.surface)
            assertIs<LinkState.Ready>(hud.state.value)
            assertTrue(a.hellos() <= 2, "core sent ${a.hellos()} hellos")
            assertTrue(b.hellos() <= 2, "hud sent ${b.hellos()} hellos")

            assertTrue(core.send(SurfaceTypes.HUD_DOCUMENT, buildJsonObject { put("revision", JsonPrimitive(1)) }))
            settle()
            assertEquals(1, received.size)
            assertEquals(SurfaceTypes.HUD_DOCUMENT, received.single().type)

            // A large document is chunked, acknowledged by the HUD and leaves nothing outstanding.
            val big = buildJsonObject { put("text", JsonPrimitive("y".repeat(3_000))) }
            assertTrue(core.send(SurfaceTypes.HUD_DOCUMENT, big))
            settle()
            assertEquals(2, received.size)
            assertEquals(0, core.unacknowledged.value)
            advanceTimeBy(LinkSession.HELLO_INTERVAL_MS * 20)
            assertTrue(a.hellos() <= 2, "hellos kept flowing: ${a.hellos()}")
        }

    @Test
    fun `a ping goes over the carrier and never reaches the surface`() =
        runTest {
            val core = LinkSession(HelloBody("core", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            val hud = LinkSession(HelloBody("hud", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            val (a, b) = pair()
            val received = mutableListOf<Envelope>()
            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { core.incoming.collect { received += it } }
            assertFalse(hud.ping(), "a ping before the link is ready")

            core.attach(a)
            hud.attach(b)
            a.up()
            b.up()
            settle()
            assertTrue(hud.ping())
            settle()

            assertEquals(1, b.sent.count { it.contains("\"type\":\"${LinkTypes.PING}\"") })
            assertTrue(received.isEmpty(), "the ping reached the surface: $received")
        }

    @Test
    fun `without a peer the hellos stop after the attempts and the link keeps waiting`() =
        runTest {
            val log = mutableListOf<String>()
            val core =
                LinkSession(HelloBody("core", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime }, log::add)
            val a = FakeCarrier("a")
            core.attach(a)
            a.up()

            advanceTimeBy(LinkSession.HELLO_INTERVAL_MS * LinkSession.HELLO_ATTEMPTS + 1)

            assertEquals(LinkSession.HELLO_ATTEMPTS, a.hellos())
            assertIs<LinkState.Handshaking>(core.state.value)
            assertFalse(core.send("hud.document", buildJsonObject {}))
            assertTrue(log.any { it.contains("no hello") }, log.toString())

            // A late peer still gets greeted: slow hellos keep going while the carrier is up.
            advanceTimeBy(LinkSession.HELLO_SLOW_INTERVAL_MS * 6)
            assertEquals(LinkSession.HELLO_ATTEMPTS + 6, a.hellos())
            val b = FakeCarrier("b")
            a.peer = b
            b.peer = a
            val hud = LinkSession(HelloBody("hud", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            hud.attach(b)
            b.up()
            settle()
            assertIs<LinkState.Ready>(core.state.value)
            assertIs<LinkState.Ready>(hud.state.value)
        }

    @Test
    fun `a second up during the handshake keeps the session and the peer answers once`() =
        runTest {
            val core = LinkSession(HelloBody("core", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            val hud = LinkSession(HelloBody("hud", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            val (a, b) = pair()
            core.attach(a)
            hud.attach(b)
            b.up()
            b.up()
            a.up()
            settle()

            assertIs<LinkState.Ready>(core.state.value)
            assertIs<LinkState.Ready>(hud.state.value)
            assertTrue(a.hellos() <= 2, "core sent ${a.hellos()} hellos")
            assertTrue(b.hellos() <= 2, "hud sent ${b.hellos()} hellos")
        }

    @Test
    fun `a peer on another protocol major fails the link`() =
        runTest {
            val core = LinkSession(HelloBody("core", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            val a = FakeCarrier("a")
            core.attach(a)
            a.up()
            a.listener?.onFrame(
                """{"v":{"major":2,"minor":0},"type":"link.hello","seq":1,"body":{"surface":"hud","app":"2.0.15"}}""",
            )
            settle()

            assertIs<LinkState.Failed>(core.state.value)
        }

    @Test
    fun `a dropped carrier goes down and greets again with a new session when it comes back`() =
        runTest {
            val core = LinkSession(HelloBody("core", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            val hud = LinkSession(HelloBody("hud", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            val (a, b) = pair()
            core.attach(a)
            hud.attach(b)
            a.up()
            b.up()
            settle()
            val first = assertIs<LinkState.Ready>(hud.state.value).peer.session

            a.down("bluetooth off")
            settle()
            assertEquals(LinkState.Down("a", "bluetooth off"), core.state.value)
            assertFalse(core.send("hud.document", buildJsonObject {}))

            a.up()
            settle()
            assertIs<LinkState.Ready>(core.state.value)
            val second = assertIs<LinkState.Ready>(hud.state.value).peer.session
            assertTrue(first != second)
        }

    @Test
    fun `detach stops the carrier and ignores its late events`() =
        runTest {
            val core = LinkSession(HelloBody("core", "3.0.0-dev"), backgroundScope, { testScheduler.currentTime })
            val a = FakeCarrier("a")
            core.attach(a)
            val listener = a.listener
            core.detach()

            assertEquals(1, a.stopped)
            assertEquals(LinkState.Idle, core.state.value)
            listener?.onUp()
            settle()
            assertEquals(LinkState.Idle, core.state.value)
        }
}
