package com.jsos.glasses

import com.jsos.core.protocol.HelloBody
import com.jsos.core.protocol.HudMediaCommand
import com.jsos.core.protocol.HudMediaFrame
import com.jsos.core.protocol.HudMediaState
import com.jsos.core.protocol.HudMediaStatus
import com.jsos.core.protocol.LinkState
import com.jsos.extension.hud.HudCameraFrame
import com.jsos.extension.hud.HudCameraListener
import com.jsos.extension.hud.HudCameraRequest
import com.jsos.extension.hud.HudCameraSession
import com.jsos.transport.rokid.hud.ReadyHudCameraCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HudCameraControllerTest {
    @Test
    fun `camera waits for the resumed permission owner and first usable preview`() =
        runTest {
            val work = Fixture(backgroundScope)
            work.handle(HudMediaCommand.Start("a", fast = true))
            assertEquals(HudMediaState.UNAVAILABLE, work.statuses.single().state)
            assertEquals(0, work.providerLookups)

            work.controller.resume(work.owner)
            work.handle(HudMediaCommand.Start("b", fast = true))
            assertTrue(work.sessions.isEmpty())
            work.controller.pause(work.owner)
            work.owner.grantPermission()
            assertTrue(work.sessions.isEmpty())
            work.controller.resume(work.owner)
            val session = work.sessions.single()
            assertTrue(session.started)
            session.listener.onSceneChanged(0, true)
            assertEquals(listOf(HudMediaState.UNAVAILABLE), work.statuses.map { it.state })
            session.listener.onReady()
            assertEquals(
                listOf(HudMediaState.UNAVAILABLE, HudMediaState.STARTED, HudMediaState.SCENE),
                work.statuses.map { it.state },
            )
        }

    @Test
    fun `STOP retires pending permission and rejects starts before its sequence`() =
        runTest {
            val work = Fixture(backgroundScope)
            work.controller.resume(work.owner)
            work.handle(HudMediaCommand.Start("a", fast = true))
            work.handle(HudMediaCommand.Stop("a"), sequence = 3)
            work.owner.grantPermission()
            work.handle(HudMediaCommand.Start("new", fast = true), sequence = 2)
            work.handle(HudMediaCommand.Start("a", fast = true), sequence = 4)

            assertTrue(work.sessions.isEmpty())
            assertEquals(HudMediaState.STOPPED, work.statuses.single().state)
            assertFalse(work.controller.presentation.value.active)
        }

    @Test
    fun `dark mode keeps the latest tagged frame and reveals without closing`() =
        runTest {
            val work = Fixture(backgroundScope)
            val session = work.startWithPermission()
            work.handle(HudMediaCommand.Dark("a", dark = true))
            assertTrue(work.controller.presentation.value.dark)
            session.listener.onSceneChanged(2, true)
            work.handle(HudMediaCommand.Frame("a", 7, detail = false, preferBinary = true))
            work.handle(HudMediaCommand.Frame("a", 8, detail = false, preferBinary = true))
            session.listener.onFrame(7, picture(2))
            session.listener.onFrame(8, picture(2).copy(capturedAfterRequest = true))
            runCurrent()
            assertEquals(listOf(7, 8), session.requests.map { it.requestId })
            val frame = work.frames.single()
            assertEquals(8, frame.metadata.requestId)
            assertEquals(2, frame.metadata.sceneRevision)
            assertEquals(42L, frame.metadata.captureTimeNs)
            assertTrue(frame.metadata.capturedAfterRequest)
            assertTrue(work.controller.presentation.value.dark)
            assertTrue(work.controller.reveal())
            assertFalse(work.controller.presentation.value.dark)
            assertFalse(session.closed)
        }

    @Test
    fun `replacement peer closes camera and cancels transfer before stale callbacks`() =
        runTest {
            val work = Fixture(backgroundScope)
            val session = work.startWithPermission()
            work.holdFrame = true
            work.handle(HudMediaCommand.Frame("a", 1, detail = false, preferBinary = false))
            session.listener.onFrame(1, picture(0))
            runCurrent()
            assertEquals(1, work.frames.size)

            work.ready = LinkState.Ready("fake", HelloBody("core", "test", session = "second"))
            work.controller.onLinkChanged()
            runCurrent()
            session.listener.onReady()
            session.listener.onSceneChanged(1, true)
            session.listener.onFrame(1, picture(1))

            assertTrue(session.closed)
            assertTrue(work.transferCancelled)
            assertFalse(work.controller.presentation.value.active)
            assertEquals(listOf(HudMediaState.STARTED), work.statuses.map { it.state })
            assertEquals(1, work.frames.size)
        }

    @Test
    fun `screen off closes a dark capture and resume does not restart it`() =
        runTest {
            val work = Fixture(backgroundScope)
            val session = work.startWithPermission()
            work.handle(HudMediaCommand.Dark("a", dark = true))
            work.controller.screenOff(work.owner)
            work.controller.pause(work.owner)
            work.controller.resume(work.owner)
            work.handle(HudMediaCommand.Start("a", fast = true))

            assertTrue(session.closed)
            assertEquals(1, work.sessions.size)
            assertEquals(HudMediaState.STOPPED, work.statuses.last().state)
            assertFalse(work.controller.presentation.value.active)
            assertFalse(work.controller.presentation.value.dark)
        }

    @Test
    fun `dark camera times out but a current frame request renews contact`() =
        runTest {
            val work = Fixture(backgroundScope)
            val session = work.startWithPermission()
            work.handle(HudMediaCommand.Dark("a", dark = true))
            runCurrent()
            advanceTimeBy(8_000)
            work.handle(HudMediaCommand.Frame("a", 1, detail = false, preferBinary = false))
            runCurrent()
            advanceTimeBy(1_000)
            runCurrent()
            assertFalse(session.closed)
            assertTrue(work.controller.presentation.value.dark)

            advanceTimeBy(7_999)
            work.handle(HudMediaCommand.Dark("another-stream", dark = true))
            work.handle(HudMediaCommand.Frame("a", 1, detail = false, preferBinary = false))
            runCurrent()
            assertFalse(session.closed)

            advanceTimeBy(1)
            runCurrent()
            assertTrue(work.ready != null)
            assertTrue(session.closed)
            assertFalse(work.controller.presentation.value.active)
            assertFalse(work.controller.presentation.value.dark)
            assertEquals(HudMediaState.STOPPED, work.statuses.last().state)
        }

    @Test
    fun `pending camera request keeps waiting for the settled new scene`() =
        runTest {
            val work = Fixture(backgroundScope)
            val session = work.startWithPermission()
            work.handle(HudMediaCommand.Frame("a", 1, detail = false, preferBinary = true))

            session.listener.onSceneChanged(1, false)
            session.listener.onSceneChanged(1, true)
            session.listener.onFrame(1, picture(1))
            runCurrent()

            assertEquals(listOf(1), session.requests.map { it.requestId })
            assertEquals(1, work.frames.single().metadata.requestId)
            assertEquals(1, work.frames.single().metadata.sceneRevision)
            assertFalse(work.statuses.any { it.state == HudMediaState.FRAME_FAILED })
        }

    @Test
    fun `new scene invalidates an already submitted frame exactly once`() =
        runTest {
            val work = Fixture(backgroundScope)
            val session = work.startWithPermission()
            work.handle(HudMediaCommand.Frame("a", 1, detail = false, preferBinary = true))
            session.listener.onFrame(1, picture(0))
            runCurrent()
            assertEquals(1, work.frames.single().metadata.requestId)

            session.listener.onSceneChanged(1, false)
            session.listener.onSceneChanged(1, false)
            session.listener.onSceneChanged(1, true)
            val failure = work.statuses.single { it.state == HudMediaState.FRAME_FAILED }
            assertEquals(1, failure.requestId)
            assertEquals(1, failure.sceneRevision)

            work.handle(HudMediaCommand.Frame("a", 2, detail = false, preferBinary = true))
            session.listener.onSceneChanged(2, false)
            session.listener.onSceneChanged(2, true)
            session.listener.onFrame(2, picture(2))
            runCurrent()
            assertEquals(listOf(1, 2), work.frames.map { it.metadata.requestId })
            assertEquals(1, work.statuses.count { it.state == HudMediaState.FRAME_FAILED })
        }

    private class FakeOwner : HudCameraController.Owner {
        var permission = false
        private var result: ((Boolean) -> Unit)? = null

        override fun isInteractive(): Boolean = true

        override fun hasCameraPermission(): Boolean = permission

        override fun requestCameraPermission(result: (Boolean) -> Unit): Boolean {
            this.result = result
            return true
        }

        fun grantPermission() {
            permission = true
            val pendingResult = result
            result = null
            pendingResult?.invoke(true)
        }
    }

    private class FakeSession(
        val listener: HudCameraListener,
    ) : HudCameraSession {
        var started = false
        var closed = false
        val requests = mutableListOf<HudCameraRequest>()

        override fun start(fast: Boolean) {
            started = true
        }

        override fun requestFrame(request: HudCameraRequest) {
            requests += request
        }

        override fun close() {
            closed = true
        }
    }

    private class Fixture(
        scope: CoroutineScope,
    ) {
        var ready: LinkState.Ready? = LinkState.Ready("fake", HelloBody("core", "test", session = "first"))
        val owner = FakeOwner()
        var providerLookups = 0
        var holdFrame = false
        var transferCancelled = false
        val sessions = mutableListOf<FakeSession>()
        val statuses = mutableListOf<HudMediaStatus>()
        val frames = mutableListOf<HudMediaFrame>()
        private var nextSequence = 1L
        val controller =
            HudCameraController(
                scope = scope,
                readyLink = { ready },
                findCamera = {
                    providerLookups += 1
                    val factory: (HudCameraListener) -> HudCameraSession =
                        { listener -> FakeSession(listener).also(sessions::add) }
                    factory
                },
                sendStatus = { _, status -> statuses.add(status) },
                sendFrame = { _, frame, _ ->
                    frames += frame
                    if (holdFrame) {
                        try {
                            awaitCancellation()
                        } finally {
                            transferCancelled = true
                        }
                    }
                    true
                },
            )

        fun handle(
            command: HudMediaCommand,
            sequence: Long = nextSequence++,
        ) {
            controller.handle(ReadyHudCameraCommand(checkNotNull(ready), sequence, command))
        }

        fun startWithPermission(): FakeSession {
            owner.permission = true
            controller.resume(owner)
            handle(HudMediaCommand.Start("a", fast = true))
            return sessions.single().also { it.listener.onReady() }
        }
    }

    private fun picture(revision: Int): HudCameraFrame =
        HudCameraFrame(
            jpeg = byteArrayOf(1, 2, 3),
            sceneRevision = revision,
            captureTimeNs = 42L,
            ageAtSendMs = 0L,
            detail = false,
            upright = true,
        )
}
