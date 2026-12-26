package com.jsos.transport.rokid

import com.jsos.core.protocol.Envelope
import com.jsos.core.protocol.HelloBody
import com.jsos.core.protocol.HudMediaCarrier
import com.jsos.core.protocol.HudMediaCommand
import com.jsos.core.protocol.HudMediaFrame
import com.jsos.core.protocol.HudMediaMetadata
import com.jsos.core.protocol.HudMediaProtocol
import com.jsos.core.protocol.HudMediaState
import com.jsos.core.protocol.HudMediaStatus
import com.jsos.core.protocol.HudMediaWire
import com.jsos.core.protocol.LinkCarrier
import com.jsos.core.protocol.LinkTypes
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.SurfaceTypes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GlassesLinkManagerTest {
    private class FakeCarrier(
        override val name: String,
        val attempt: Int,
    ) : LinkCarrier,
        GlassesDisplay,
        GlassesApps,
        HudMediaCarrier {
        var hudStarts = 0
        var installs = mutableListOf<String>()
        var startSucceeds = true

        override fun isHudInstalled(onResult: (Boolean) -> Unit) = onResult(true)

        override fun startHud(onResult: (Boolean) -> Unit) {
            hudStarts += 1
            onResult(startSucceeds)
        }

        override fun installHud(
            apkPath: String,
            onResult: (Boolean) -> Unit,
        ) {
            installs += apkPath
            onResult(true)
        }

        var listener: LinkCarrier.Listener? = null
        var mediaListener: ((String, ByteArray?) -> Unit)? = null
            private set
        val sent = mutableListOf<String>()
        var sendSucceeds = true
        private var statusSequence = 2L
        var stopped = 0
        var wakes = 0

        override fun wakeDisplay(): Boolean {
            wakes += 1
            return true
        }

        override fun start(listener: LinkCarrier.Listener) {
            this.listener = listener
        }

        override fun stop() {
            stopped += 1
            listener = null
            mediaListener = null
        }

        override fun setHudMediaListener(listener: ((String, ByteArray?) -> Unit)?) {
            mediaListener = listener
        }

        fun receiveMedia(wire: HudMediaWire) {
            mediaListener?.invoke(wire.text, wire.binary)
        }

        override fun sendFrame(text: String): Boolean {
            sent += text
            return sendSucceeds
        }

        fun cameraStatus(status: HudMediaStatus) {
            val body = checkNotNull(HudMediaProtocol.encodeStatus(status))
            val envelope = Envelope(type = HudMediaProtocol.CAMERA_STATUS, seq = statusSequence++, body = body)
            listener?.onFrame(ProtocolJson.encode(envelope))
        }

        fun cameraCommands(): List<HudMediaCommand> =
            sent.mapNotNull { text ->
                val envelope = ProtocolJson.decode(text)
                if (envelope.type != HudMediaProtocol.CAMERA_COMMAND) return@mapNotNull null
                HudMediaProtocol.readCommand(envelope.body)
            }

        /** The glasses come up and greet us. */
        fun hudReady(session: String = "hud-1") {
            listener?.onUp()
            val hello = HelloBody("hud", "3.0.0-dev", session = session)
            val body = ProtocolJson.codec.encodeToJsonElement(HelloBody.serializer(), hello)
            listener?.onFrame(ProtocolJson.encode(Envelope(type = LinkTypes.HELLO, seq = 1, body = body)))
        }
    }

    /** Hi Rokid reports transport failures but cannot light the display. */
    private class PlainCarrier(
        override val name: String,
    ) : LinkCarrier,
        CarrierFailurePolicy {
        var listener: LinkCarrier.Listener? = null
        var stopped = 0
        override var retryableFailure: Boolean = false
            private set

        override fun start(listener: LinkCarrier.Listener) {
            this.listener = listener
        }

        override fun stop() {
            stopped += 1
            listener = null
        }

        override fun sendFrame(text: String): Boolean = true

        fun fail(
            message: String,
            retryable: Boolean,
        ) {
            retryableFailure = retryable
            listener?.onFailure(message)
        }

        fun hudReady(session: String = "hud-1") {
            listener?.onUp()
            val hello = HelloBody("hud", "3.0.0-dev", session = session)
            val body = ProtocolJson.codec.encodeToJsonElement(HelloBody.serializer(), hello)
            listener?.onFrame(ProtocolJson.encode(Envelope(type = LinkTypes.HELLO, seq = 1, body = body)))
        }
    }

    private class FakeFactory : CarrierFactory {
        val direct = mutableListOf<FakeCarrier>()
        val hiRokid = mutableListOf<PlainCarrier>()
        var lastToken: String? = null
        val hiRokidTokens = mutableListOf<String>()

        override fun direct(
            pairing: DirectPairing,
            attempt: Int,
        ) = FakeCarrier("cxr-m", attempt).also { direct += it }

        override fun hiRokid(token: String): LinkCarrier {
            lastToken = token
            hiRokidTokens += token
            return PlainCarrier("hi-rokid").also { hiRokid += it }
        }
    }

    private val factory = FakeFactory()
    private val store = InMemoryGlassesStore()
    private val log = mutableListOf<String>()

    private fun TestScope.manager() =
        GlassesLinkManager(HelloBody("core", "3.0.0-dev"), backgroundScope, factory, store, {
            testScheduler.currentTime
        }, log::add)

    private fun TestScope.settle() = advanceTimeBy(1)

    private fun mediaFrame(
        stream: String,
        requestId: Int,
    ) = HudMediaFrame(
        HudMediaMetadata(
            streamId = stream,
            requestId = requestId,
            sceneRevision = 2,
            captureTimeNs = 1_000L + requestId,
            ageAtSendMs = 0L,
            detail = false,
            upright = true,
        ),
        ByteArray(3_000) { (it % 251).toByte() },
    )

    @Test
    fun `binary media requires an exact probe on the ready stream`() =
        runTest {
            val manager = manager()
            assertFalse(manager.requestHudMediaProbe("vision-1"))
            manager.connectDirect(DirectPairing.Saved(SavedGlasses("uuid", "mac")))
            settle()
            val carrier = factory.direct.single()
            carrier.hudReady()
            settle()

            assertTrue(manager.requestHudMediaProbe("vision-1"))
            assertTrue(carrier.sent.any { it.contains(HudMediaProtocol.PROBE_REQUEST) })
            val probe = checkNotNull(HudMediaProtocol.probeReply("vision-1"))
            val frame = mediaFrame("vision-1", 1)
            val parts = checkNotNull(HudMediaProtocol.frameParts(frame, binary = true))

            carrier.receiveMedia(checkNotNull(HudMediaProtocol.probeReply("wrong-stream")))
            carrier.receiveMedia(probe.copy(binary = ByteArray(HudMediaProtocol.MAX_BINARY_PART_BYTES)))
            parts.forEach(carrier::receiveMedia)
            settle()
            assertFalse(manager.hudMediaBinaryReady.value)
            assertNull(manager.hudMediaFrames.value)

            carrier.receiveMedia(probe)
            settle()
            assertTrue(manager.hudMediaBinaryReady.value)
            carrier.receiveMedia(parts.first())
            settle()
            assertNull(manager.hudMediaFrames.value)
            parts.drop(1).forEach(carrier::receiveMedia)
            settle()

            val received = checkNotNull(manager.hudMediaFrames.value)
            assertEquals(frame.metadata, received.metadata)
            assertArrayEquals(frame.jpeg, received.jpeg)
        }

    @Test
    fun `a timed out media probe leaves text available and ignores a late reply`() =
        runTest {
            val manager = manager()
            manager.connectDirect(DirectPairing.Saved(SavedGlasses("uuid", "mac")))
            settle()
            val carrier = factory.direct.single()
            carrier.hudReady()
            settle()

            assertTrue(manager.requestHudMediaProbe("vision-1"))
            val frame = mediaFrame("vision-1", 1)
            val parts = checkNotNull(HudMediaProtocol.frameParts(frame, binary = false))
            carrier.receiveMedia(parts.first())
            settle()
            assertNull(manager.hudMediaFrames.value)

            advanceTimeBy(2_000)
            carrier.receiveMedia(checkNotNull(HudMediaProtocol.probeReply("vision-1")))
            parts.drop(1).forEach(carrier::receiveMedia)
            settle()

            assertFalse(manager.hudMediaBinaryReady.value)
            assertArrayEquals(frame.jpeg, checkNotNull(manager.hudMediaFrames.value).jpeg)
        }

    @Test
    fun `inbound text fallback keeps the frame metadata and the last complete picture`() =
        runTest {
            val manager = manager()
            manager.connectDirect(DirectPairing.Saved(SavedGlasses("uuid", "mac")))
            settle()
            val carrier = factory.direct.single()
            carrier.hudReady()
            settle()

            assertTrue(manager.requestHudMediaProbe("vision-1"))
            carrier.receiveMedia(checkNotNull(HudMediaProtocol.probeReply("vision-1")))
            val previous = mediaFrame("vision-1", 1)
            checkNotNull(HudMediaProtocol.frameParts(previous, binary = true)).forEach(carrier::receiveMedia)
            settle()
            assertTrue(manager.hudMediaBinaryReady.value)
            assertEquals(previous.metadata, manager.hudMediaFrames.value?.metadata)

            val frame = mediaFrame("vision-1", 2)
            val binary = checkNotNull(HudMediaProtocol.frameParts(frame, binary = true))
            carrier.receiveMedia(binary.first())
            val wrong = frame.copy(metadata = frame.metadata.copy(sceneRevision = 3))
            checkNotNull(HudMediaProtocol.frameParts(wrong, binary = false)).forEach(carrier::receiveMedia)
            settle()
            assertFalse(manager.hudMediaBinaryReady.value)
            assertEquals(previous.metadata, manager.hudMediaFrames.value?.metadata)

            checkNotNull(HudMediaProtocol.frameParts(frame, binary = false)).forEach(carrier::receiveMedia)
            settle()
            val received = checkNotNull(manager.hudMediaFrames.value)
            assertEquals(frame.metadata, received.metadata)
            assertArrayEquals(frame.jpeg, received.jpeg)
        }

    @Test
    fun `a replacement binding and a text fallback reject retired media`() =
        runTest {
            val manager = manager()
            manager.connectDirect(DirectPairing.Saved(SavedGlasses("uuid", "mac")))
            settle()
            val carrier = factory.direct.single()
            carrier.hudReady()
            settle()

            assertTrue(manager.requestHudMediaProbe("vision-1"))
            val retired = checkNotNull(carrier.mediaListener)
            assertTrue(manager.requestHudMediaProbe("vision-2"))
            val probe = checkNotNull(HudMediaProtocol.probeReply("vision-2"))
            retired(probe.text, probe.binary)
            settle()
            assertFalse(manager.hudMediaBinaryReady.value)

            carrier.receiveMedia(probe)
            settle()
            assertTrue(manager.hudMediaBinaryReady.value)
            assertTrue(manager.fallBackHudMediaToText("vision-2", throughRequestId = 1))
            carrier.receiveMedia(probe)
            for (frame in listOf(mediaFrame("vision-1", 2), mediaFrame("vision-2", 1))) {
                checkNotNull(HudMediaProtocol.frameParts(frame, binary = false)).forEach(carrier::receiveMedia)
            }
            settle()
            assertFalse(manager.hudMediaBinaryReady.value)
            assertNull(manager.hudMediaFrames.value)

            val frame = mediaFrame("vision-2", 2)
            checkNotNull(HudMediaProtocol.frameParts(frame, binary = false)).forEach(carrier::receiveMedia)
            settle()
            assertEquals(frame.metadata, checkNotNull(manager.hudMediaFrames.value).metadata)

            manager.disconnect()
            assertFalse(manager.hudMediaBinaryReady.value)
            assertNull(manager.hudMediaFrames.value)
            assertNull(carrier.mediaListener)
        }

    private fun TestScope.readyDirect(): Pair<GlassesLinkManager, FakeCarrier> {
        val manager = manager()
        manager.connectDirect(DirectPairing.Saved(SavedGlasses("uuid", "mac")))
        settle()
        val carrier = factory.direct.single()
        carrier.hudReady()
        settle()
        return manager to carrier
    }

    @Test
    fun `camera accepts only the started issued frame for the current view`() =
        runTest {
            val (manager, carrier) = readyDirect()
            assertTrue(manager.startHudMedia("vision-1"))
            assertEquals(HudMediaCommand.Start("vision-1", fast = true), carrier.cameraCommands().single())
            assertFalse(manager.requestHudMediaFrame("vision-1", 1, detail = false))
            carrier.cameraStatus(HudMediaStatus("other", HudMediaState.STARTED))
            settle()
            assertNull(manager.hudMediaStatus.value)

            carrier.cameraStatus(HudMediaStatus("vision-1", HudMediaState.STARTED))
            settle()
            assertTrue(manager.requestHudMediaFrame("vision-1", 1, detail = false))
            assertTrue(manager.requestHudMediaFrame("vision-1", 2, detail = true))
            assertFalse(manager.requestHudMediaFrame("vision-1", 2, detail = true))
            carrier.cameraStatus(HudMediaStatus("vision-1", HudMediaState.SCENE, sceneRevision = 2))
            settle()
            val base = mediaFrame("vision-1", 2)
            val detail = base.copy(metadata = base.metadata.copy(detail = true))
            val rejected =
                listOf(
                    mediaFrame("vision-1", 1),
                    mediaFrame("vision-1", 3),
                    base,
                    detail.copy(metadata = detail.metadata.copy(sceneRevision = 1)),
                )
            for (frame in rejected) {
                checkNotNull(HudMediaProtocol.frameParts(frame, binary = false)).forEach(carrier::receiveMedia)
            }
            settle()
            assertNull(manager.hudMediaFrames.value)

            checkNotNull(HudMediaProtocol.frameParts(detail, binary = false)).forEach(carrier::receiveMedia)
            settle()
            val received = checkNotNull(manager.hudMediaFrames.value)
            assertEquals(detail.metadata, received.metadata)
            assertArrayEquals(detail.jpeg, received.jpeg)

            carrier.cameraStatus(HudMediaStatus("vision-1", HudMediaState.SCENE, sceneRevision = 3))
            settle()
            assertNull(manager.hudMediaFrames.value)
            assertEquals(3, manager.hudMediaStatus.value?.sceneRevision)
        }

    @Test
    fun `camera uses text pending the probe and does not revive a stopped stream`() =
        runTest {
            val (manager, carrier) = readyDirect()
            assertTrue(manager.startHudMedia("vision-1", fast = false))
            carrier.cameraStatus(HudMediaStatus("vision-1", HudMediaState.STARTED))
            carrier.cameraStatus(HudMediaStatus("vision-1", HudMediaState.SCENE, stable = true))
            settle()
            assertEquals(HudMediaState.SCENE, manager.hudMediaStatus.value?.state)
            assertEquals("vision-1", manager.hudMediaReadyStream.value)
            assertTrue(manager.requestHudMediaFrame("vision-1", 1, detail = false))
            assertEquals(
                HudMediaCommand.Frame("vision-1", 1, detail = false, preferBinary = false),
                carrier.cameraCommands().last(),
            )
            carrier.receiveMedia(checkNotNull(HudMediaProtocol.probeReply("vision-1")))
            settle()
            assertTrue(manager.hudMediaBinaryReady.value)

            val frame = mediaFrame("vision-1", 1)
            checkNotNull(HudMediaProtocol.frameParts(frame, binary = false)).forEach(carrier::receiveMedia)
            settle()
            assertEquals(frame.metadata, manager.hudMediaFrames.value?.metadata)
            assertTrue(manager.hudMediaBinaryReady.value)

            assertTrue(manager.setHudMediaDark("vision-1", dark = true))
            assertEquals(HudMediaCommand.Dark("vision-1", dark = true), carrier.cameraCommands().last())
            assertTrue(manager.requestHudMediaFrame("vision-1", 2, detail = false))
            assertEquals(
                HudMediaCommand.Frame("vision-1", 2, detail = false, preferBinary = true),
                carrier.cameraCommands().last(),
            )
            assertTrue(manager.stopHudMedia("vision-1"))
            assertEquals(HudMediaCommand.Stop("vision-1"), carrier.cameraCommands().last())
            assertNull(manager.hudMediaFrames.value)
            assertNull(manager.hudMediaStatus.value)
            assertNull(manager.hudMediaReadyStream.value)
            assertNull(carrier.mediaListener)
            assertFalse(manager.startHudMedia("vision-1"))
            carrier.cameraStatus(HudMediaStatus("vision-1", HudMediaState.STARTED))
            settle()
            assertNull(manager.hudMediaStatus.value)
            assertTrue(manager.startHudMedia("vision-2"))
        }

    @Test
    fun `camera retires only the matching failed frame and releases a terminal failure`() =
        runTest {
            val (manager, carrier) = readyDirect()
            assertTrue(manager.startHudMedia("vision-1"))
            carrier.cameraStatus(HudMediaStatus("vision-1", HudMediaState.STARTED))
            settle()
            assertTrue(manager.requestHudMediaFrame("vision-1", 1, detail = false))
            carrier.cameraStatus(HudMediaStatus("vision-1", HudMediaState.FRAME_FAILED, requestId = 2))
            settle()
            assertEquals(HudMediaState.STARTED, manager.hudMediaStatus.value?.state)
            val failed = HudMediaStatus("vision-1", HudMediaState.FRAME_FAILED, requestId = 1)
            carrier.cameraStatus(failed)
            settle()
            assertEquals(failed, manager.hudMediaStatus.value)

            checkNotNull(HudMediaProtocol.frameParts(mediaFrame("vision-1", 1), binary = false))
                .forEach(carrier::receiveMedia)
            settle()
            assertNull(manager.hudMediaFrames.value)
            assertTrue(manager.requestHudMediaFrame("vision-1", 2, detail = false))
            val unavailable = HudMediaStatus("vision-1", HudMediaState.UNAVAILABLE)
            carrier.cameraStatus(unavailable)
            settle()
            assertEquals(unavailable, manager.hudMediaStatus.value)
            assertNull(carrier.mediaListener)
            assertFalse(manager.requestHudMediaFrame("vision-1", 3, detail = false))
        }

    @Test
    fun `camera retries lost STOP and a matching acknowledgment leaves a replacement ready`() =
        runTest {
            val (manager, carrier) = readyDirect()
            assertTrue(manager.startHudMedia("vision-1"))
            carrier.cameraStatus(HudMediaStatus("vision-1", HudMediaState.STARTED))
            settle()

            val stop = HudMediaCommand.Stop("vision-1")
            assertTrue(manager.stopHudMedia("vision-1"))
            assertEquals(1, carrier.cameraCommands().count { it == stop })
            assertNull(manager.hudMediaReadyStream.value)
            advanceTimeBy(700)
            assertEquals(2, carrier.cameraCommands().count { it == stop })

            assertTrue(manager.startHudMedia("vision-2"))
            carrier.cameraStatus(HudMediaStatus("vision-2", HudMediaState.STARTED))
            carrier.cameraStatus(HudMediaStatus("vision-1", HudMediaState.STOPPED))
            settle()
            assertEquals("vision-2", manager.hudMediaReadyStream.value)

            advanceTimeBy(4_000)
            assertEquals(2, carrier.cameraCommands().count { it == stop })
            assertEquals("vision-2", manager.hudMediaReadyStream.value)
        }

    @Test
    fun `camera STOP clears local state even when sending fails`() =
        runTest {
            val (manager, carrier) = readyDirect()
            assertTrue(manager.startHudMedia("vision-1"))
            carrier.cameraStatus(HudMediaStatus("vision-1", HudMediaState.STARTED))
            settle()
            assertTrue(manager.requestHudMediaFrame("vision-1", 1, detail = false))
            carrier.sendSucceeds = false

            assertFalse(manager.stopHudMedia("vision-1"))
            assertNull(manager.hudMediaStatus.value)
            assertNull(manager.hudMediaFrames.value)
            assertNull(carrier.mediaListener)
        }

    @Test
    fun `direct pairing becomes ready and remembers the carrier`() =
        runTest {
            val manager = manager()
            store.savedGlasses = SavedGlasses("uuid", "mac")

            assertTrue(manager.reconnect())
            settle()
            assertEquals(HudLinkState.Connecting(CarrierKind.DIRECT, 1), manager.state.value)
            factory.direct.single().hudReady()
            settle()

            assertEquals(HudLinkState.Ready(CarrierKind.DIRECT, "3.0.0-dev", "hud-1"), manager.state.value)
            assertEquals(CarrierKind.DIRECT, store.preferredCarrier)
            assertTrue(manager.send(SurfaceTypes.HUD_DOCUMENT, buildJsonObject {}))
            assertTrue(
                factory.direct
                    .single()
                    .sent
                    .any { it.contains(SurfaceTypes.HUD_DOCUMENT) },
            )
        }

    @Test
    fun `a dropped direct link comes back with growing delays until the user stops it`() =
        runTest {
            val manager = manager()
            manager.connectDirect(DirectPairing.Saved(SavedGlasses("uuid", "mac")))
            settle()
            factory.direct.single().hudReady()
            settle()

            factory.direct
                .single()
                .listener
                ?.onDown("bluetooth off")
            settle()
            assertEquals(HudLinkState.Waiting(CarrierKind.DIRECT, 1, 1_000), manager.state.value)
            assertEquals(1, factory.direct.single().stopped)

            advanceTimeBy(1_001)
            assertEquals(2, factory.direct.size)
            assertEquals(2, factory.direct.last().attempt)
            assertEquals(HudLinkState.Connecting(CarrierKind.DIRECT, 2), manager.state.value)

            // No link within the attempt timeout counts as a failure and backs off further.
            advanceTimeBy(GlassesLinkManager.ATTEMPT_TIMEOUT_MS + 1)
            assertEquals(HudLinkState.Waiting(CarrierKind.DIRECT, 2, 1_500), manager.state.value)
            advanceTimeBy(1_501)
            assertEquals(3, factory.direct.size)
            advanceTimeBy(GlassesLinkManager.ATTEMPT_TIMEOUT_MS + 1)
            assertEquals(HudLinkState.Waiting(CarrierKind.DIRECT, 3, 2_250), manager.state.value)

            manager.disconnect()
            advanceTimeBy(120_000)
            assertEquals(HudLinkState.Off, manager.state.value)
            assertEquals(3, factory.direct.size)
        }

    @Test
    fun `Hi Rokid retries transport failures with the supplied authorization and its own timeout`() {
        runTest {
            val manager = manager()
            manager.connectHiRokid("token-1")
            settle()
            assertEquals(HudLinkState.Connecting(CarrierKind.HI_ROKID, 1), manager.state.value)

            // Hi Rokid owns the service timeout; the manager must not use DIRECT's 10 s limit.
            advanceTimeBy(GlassesLinkManager.ATTEMPT_TIMEOUT_MS * 6)
            assertEquals(HudLinkState.Connecting(CarrierKind.HI_ROKID, 1), manager.state.value)
            assertEquals(1, factory.hiRokid.size)

            factory.hiRokid.single().fail("service bind failed", retryable = true)
            settle()
            assertEquals(HudLinkState.Waiting(CarrierKind.HI_ROKID, 1, 1_000), manager.state.value)
            assertEquals(1, factory.hiRokid.single().stopped)
            assertFalse(manager.send(SurfaceTypes.HUD_DOCUMENT, buildJsonObject {}))

            advanceTimeBy(1_001)
            assertEquals(HudLinkState.Connecting(CarrierKind.HI_ROKID, 2), manager.state.value)
            assertEquals(listOf("token-1", "token-1"), factory.hiRokidTokens)
            assertTrue(log.none { "token-1" in it })
        }
    }

    @Test
    fun `a dropped Hi Rokid link backs off and recovery resets the delay`() {
        runTest {
            val manager = manager()
            manager.connectHiRokid("token-1")
            settle()
            factory.hiRokid.single().hudReady()
            settle()

            factory.hiRokid
                .single()
                .listener
                ?.onDown("glasses disconnected")
            settle()
            assertEquals(HudLinkState.Waiting(CarrierKind.HI_ROKID, 1, 1_000), manager.state.value)
            advanceTimeBy(1_001)

            factory.hiRokid.last().fail("Hi Rokid link timed out", retryable = true)
            settle()
            assertEquals(HudLinkState.Waiting(CarrierKind.HI_ROKID, 2, 1_500), manager.state.value)
            advanceTimeBy(1_501)

            factory.hiRokid.last().hudReady("hud-recovered")
            settle()
            assertEquals(HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev", "hud-recovered"), manager.state.value)
            factory.hiRokid
                .last()
                .listener
                ?.onDown("Hi Rokid service gone")
            settle()
            assertEquals(HudLinkState.Waiting(CarrierKind.HI_ROKID, 1, 1_000), manager.state.value)
            assertTrue(factory.direct.isEmpty())
        }
    }

    @Test
    fun `Hi Rokid retry delays grow to the existing sixty second limit`() {
        runTest {
            val manager = manager()
            manager.connectHiRokid("token-1")
            settle()
            val waits = mutableListOf<Long>()
            repeat(14) {
                factory.hiRokid.last().fail("service bind failed", retryable = true)
                settle()
                val waiting = manager.state.value as HudLinkState.Waiting
                waits += waiting.retryInMs
                advanceTimeBy(waiting.retryInMs + 1)
            }

            assertEquals(listOf(1_000L, 1_500L, 2_250L), waits.take(3))
            assertTrue(waits.all { it <= 60_000L })
            assertEquals(listOf(60_000L, 60_000L, 60_000L), waits.takeLast(3))
            assertEquals(15, factory.hiRokid.size)
            assertTrue(log.none { "token-1" in it })
        }
    }

    @Test
    fun `terminal Hi Rokid failures never retry even with a saved authorization`() {
        runTest {
            val manager = manager()
            val failures =
                listOf(
                    "Hi Rokid authorization missing",
                    "Hi Rokid CUSTOMAPP session refused",
                    "Hi Rokid assistant ownership could not be protected",
                )
            failures.forEach { reason ->
                manager.connectHiRokid("token-1")
                settle()
                val count = factory.hiRokid.size
                factory.hiRokid.last().fail(reason, retryable = false)
                settle()

                assertEquals(HudLinkState.Failed(CarrierKind.HI_ROKID, reason), manager.state.value)
                advanceTimeBy(120_000)
                assertEquals(count, factory.hiRokid.size)
                assertFalse(manager.send(SurfaceTypes.HUD_DOCUMENT, buildJsonObject {}))
            }
        }
    }

    @Test
    fun `blank Hi Rokid authorization never creates a carrier or schedules a retry`() {
        runTest {
            val manager = manager()
            manager.connectHiRokid(" ")
            settle()

            assertEquals(
                HudLinkState.Failed(CarrierKind.HI_ROKID, "Hi Rokid authorization missing"),
                manager.state.value,
            )
            advanceTimeBy(120_000)
            assertTrue(factory.hiRokid.isEmpty())
            assertTrue(factory.direct.isEmpty())
        }
    }

    @Test
    fun `manual disconnect cancels Hi Rokid retry and ignores late callbacks`() {
        runTest {
            val manager = manager()
            manager.connectHiRokid("token-1")
            settle()
            val old = factory.hiRokid.single()
            val late = old.listener!!
            old.hudReady()
            settle()
            late.onDown("glasses disconnected")
            settle()
            assertEquals(HudLinkState.Waiting(CarrierKind.HI_ROKID, 1, 1_000), manager.state.value)

            manager.disconnect()
            late.onUp()
            late.onFailure("late failure")
            late.onDown("late disconnect")
            advanceTimeBy(120_000)

            assertEquals(HudLinkState.Off, manager.state.value)
            assertEquals(1, factory.hiRokid.size)
            assertEquals(1, old.stopped)
            assertTrue(factory.direct.isEmpty())
        }
    }

    @Test
    fun `switching to direct cancels Hi Rokid retry and rejects its late callbacks`() {
        runTest {
            val manager = manager()
            manager.connectHiRokid("token-1")
            settle()
            val late = factory.hiRokid.single().listener!!
            factory.hiRokid.single().hudReady()
            settle()
            late.onDown("Hi Rokid service gone")
            settle()

            manager.connectDirect(DirectPairing.Saved(SavedGlasses("uuid", "mac")))
            settle()
            factory.direct.single().hudReady("direct-hud")
            settle()
            late.onUp()
            late.onFailure("late Hi Rokid failure")
            advanceTimeBy(120_000)

            assertEquals(HudLinkState.Ready(CarrierKind.DIRECT, "3.0.0-dev", "direct-hud"), manager.state.value)
            assertEquals(CarrierKind.DIRECT, store.preferredCarrier)
            assertEquals(1, factory.hiRokid.size)
            assertEquals(1, factory.direct.size)
        }
    }

    @Test
    fun `switching to Hi Rokid cancels a pending direct retry`() {
        runTest {
            val manager = manager()
            manager.connectDirect(DirectPairing.Saved(SavedGlasses("uuid", "mac")))
            settle()
            val late = factory.direct.single().listener!!
            factory.direct.single().hudReady()
            settle()
            late.onDown("bluetooth off")
            settle()

            manager.connectHiRokid("token-1")
            settle()
            factory.hiRokid.single().hudReady("hi-rokid-hud")
            settle()
            late.onUp()
            late.onFailure("late direct failure")
            advanceTimeBy(120_000)

            assertEquals(HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev", "hi-rokid-hud"), manager.state.value)
            assertEquals(CarrierKind.HI_ROKID, store.preferredCarrier)
            assertEquals(1, factory.direct.size)
            assertEquals(1, factory.hiRokid.size)
        }
    }

    @Test
    fun `only the direct carrier lights the display, and at most every five seconds`() =
        runTest {
            val manager = manager()
            manager.connectDirect(DirectPairing.Saved(SavedGlasses("uuid", "mac")))
            settle()
            factory.direct.single().hudReady()
            settle()

            assertTrue(manager.wakeDisplay())
            assertEquals(1, factory.direct.single().wakes)
            // Two documents in a row cost one hardware wake.
            assertTrue(manager.wakeDisplay())
            assertEquals(1, factory.direct.single().wakes)
            advanceTimeBy(GlassesLinkManager.WAKE_INTERVAL_MS + 1)
            assertTrue(manager.wakeDisplay())
            assertEquals(2, factory.direct.single().wakes)
            assertTrue(manager.refreshDisplaySettings())
            assertEquals(3, factory.direct.single().wakes)
            assertTrue(manager.wakeDisplay())
            assertEquals(3, factory.direct.single().wakes)

            manager.connectHiRokid("token-1")
            settle()
            factory.hiRokid.single().hudReady()
            settle()

            // Hi Rokid has no such call; the glasses app wakes itself.
            assertFalse(manager.wakeDisplay())
        }

    @Test
    fun quietModePreventsEvenAnAlreadyScheduledAutomaticLaunch() =
        runTest {
            var quiet = false
            val manager = GlassesLinkManager(
                HelloBody("core", "3.0.0-dev"), backgroundScope, factory, store,
                allowAutomaticStart = { !quiet },
            )
            manager.connectDirect(DirectPairing.Saved(SavedGlasses("uuid", "mac")))
            settle()
            val carrier = factory.direct.single()
            carrier.listener?.onUp()
            settle()
            quiet = true
            advanceTimeBy(GlassesLinkManager.HUD_START_DELAY_MS + 1)
            assertEquals(0, carrier.hudStarts)
            carrier.hudReady()
            settle()
            assertTrue(manager.state.value is HudLinkState.Ready)
        }

    @Test
    fun `when nobody greets, Core starts the HUD on the glasses once`() =
        runTest {
            val manager = manager()
            manager.connectDirect(DirectPairing.Saved(SavedGlasses("uuid", "mac")))
            settle()
            val carrier = factory.direct.single()
            carrier.listener?.onUp()
            settle()
            assertEquals(0, carrier.hudStarts)

            advanceTimeBy(GlassesLinkManager.HUD_START_DELAY_MS + 1)
            assertEquals(1, carrier.hudStarts)

            // Not again on the same link, even if the HUD stays silent.
            advanceTimeBy(GlassesLinkManager.ATTEMPT_TIMEOUT_MS - GlassesLinkManager.HUD_START_DELAY_MS - 100)
            assertEquals(1, carrier.hudStarts)
            assertEquals(carrier, manager.apps)
        }

    @Test
    fun `a HUD that greets in time is never started`() =
        runTest {
            val manager = manager()
            manager.connectDirect(DirectPairing.Saved(SavedGlasses("uuid", "mac")))
            settle()
            factory.direct.single().hudReady()
            settle()

            advanceTimeBy(GlassesLinkManager.HUD_START_DELAY_MS * 3)

            assertEquals(0, factory.direct.single().hudStarts)
        }

    @Test
    fun `reconnect needs saved glasses`() =
        runTest {
            val manager = manager()

            assertFalse(manager.reconnect())
            assertEquals(HudLinkState.Off, manager.state.value)
            assertTrue(factory.direct.isEmpty())
        }
}
