package com.jsos.core.protocol

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class GesturesTest {
    private val seen = mutableListOf<Gesture>()
    private val ring = RingKeys(seen::add)

    private fun TestScope.touch() = GestureRecognizer(backgroundScope, seen::add)

    private fun TestScope.tap(
        touch: GestureRecognizer,
        startAt: Long,
        durationMs: Long = 50,
    ) {
        advanceTimeBy(startAt - testScheduler.currentTime)
        touch.down(50f, 50f, testScheduler.currentTime)
        advanceTimeBy(durationMs)
        touch.up(50f, 50f, testScheduler.currentTime)
    }

    @Test
    fun delayedDoubleTapKeepsTheFirstDownTarget() = runTest {
        var visible = "A"
        var captured = ""
        val events = mutableListOf<Pair<Gesture,String>>()
        val touch = GestureRecognizer(backgroundScope, { captured = visible }) { events += it to captured }
        tap(touch, 10)
        visible = "B"
        tap(touch, 120)
        assertEquals(listOf(Gesture.DOUBLE_TAP to "A"), events)
    }

    @Test
    fun `right advances only when the touch started on the circular launcher`() = runTest {
        val touch = touch()
        fun swipe(from: Float, to: Float, launcher: Boolean) {
            touch.down(from, 100f, 0, rightAdvances = launcher)
            touch.up(to, 100f, 120)
        }
        swipe(20f, 220f, true)
        swipe(220f, 20f, true)
        swipe(20f, 220f, false)
        swipe(220f, 20f, false)
        assertEquals(listOf(Gesture.SWIPE_BACKWARD, Gesture.SWIPE_FORWARD, Gesture.SWIPE_FORWARD, Gesture.SWIPE_BACKWARD), seen)
    }

    @Test
    fun `the touchpad tells swipes and a hold apart`() {
        runTest {
            val touch = touch()
            touch.down(100f, 100f, 0)
            touch.up(100f, 900f, 120)
            touch.down(100f, 900f, 200)
            touch.up(100f, 100f, 320)
            assertEquals(listOf(Gesture.SWIPE_BACKWARD, Gesture.SWIPE_FORWARD), seen)
            seen.clear()

            touch.down(50f, 50f, 1_000)
            touch.up(60f, 55f, 1_000 + GestureRecognizer.LONG_PRESS_MS + 10)
            assertEquals(listOf(Gesture.LONG_PRESS), seen)
            advanceTimeBy(GestureRecognizer.DOUBLE_TAP_MS * 2)
            runCurrent()
            assertEquals(listOf(Gesture.LONG_PRESS), seen)
        }
    }

    @Test
    fun `a single touch waits until the double tap window ends`() {
        runTest {
            val touch = touch()
            tap(touch, 0)
            assertTrue(seen.isEmpty())
            advanceTimeBy(GestureRecognizer.DOUBLE_TAP_MS - 1)
            runCurrent()
            assertTrue(seen.isEmpty())
            advanceTimeBy(1)
            runCurrent()
            assertEquals(listOf(Gesture.TAP), seen)
        }
    }

    @Test
    fun `a touch double tap never emits a preceding single tap`() {
        runTest {
            val touch = touch()
            tap(touch, 1_000)
            tap(touch, 1_100)
            assertEquals(listOf(Gesture.DOUBLE_TAP), seen)
            advanceTimeBy(GestureRecognizer.DOUBLE_TAP_MS * 2)
            runCurrent()
            assertEquals(listOf(Gesture.DOUBLE_TAP), seen)
        }
    }

    @Test
    fun `two taps outside the double tap window remain separate`() {
        runTest {
            val touch = touch()
            tap(touch, 1_000)
            tap(touch, 2_000)
            assertEquals(listOf(Gesture.TAP), seen)
            advanceTimeBy(GestureRecognizer.DOUBLE_TAP_MS)
            runCurrent()
            assertEquals(listOf(Gesture.TAP, Gesture.TAP), seen)
        }
    }

    @Test
    fun `a pending tap waits for a possible second touch to finish`() {
        runTest {
            val touch = touch()
            tap(touch, 1_000)
            advanceTimeBy(350)
            touch.down(50f, 50f, testScheduler.currentTime)
            advanceTimeBy(100)
            runCurrent()
            assertTrue(seen.isEmpty(), "a possible second touch must not execute a control while held")
            touch.up(50f, 50f, testScheduler.currentTime)
            assertEquals(listOf(Gesture.TAP), seen)
            advanceTimeBy(GestureRecognizer.DOUBLE_TAP_MS)
            runCurrent()
            assertEquals(listOf(Gesture.TAP, Gesture.TAP), seen)
        }
    }

    @Test
    fun `a hold after a pending tap produces no ghost single tap`() {
        runTest {
            val touch = touch()
            tap(touch, 1_000)
            advanceTimeBy(50)
            touch.down(50f, 50f, testScheduler.currentTime)
            advanceTimeBy(GestureRecognizer.LONG_PRESS_MS + 1)
            runCurrent()
            assertTrue(seen.isEmpty())
            touch.up(50f, 50f, testScheduler.currentTime)
            advanceTimeBy(GestureRecognizer.DOUBLE_TAP_MS)
            runCurrent()
            assertEquals(listOf(Gesture.LONG_PRESS), seen)
        }
    }

    @Test
    fun `a swipe after a pending tap produces no ghost single tap`() {
        runTest {
            val touch = touch()
            tap(touch, 1_000)
            advanceTimeBy(50)
            touch.down(50f, 50f, testScheduler.currentTime)
            advanceTimeBy(100)
            touch.up(50f, 300f, testScheduler.currentTime)
            advanceTimeBy(GestureRecognizer.DOUBLE_TAP_MS)
            runCurrent()
            assertEquals(listOf(Gesture.SWIPE_BACKWARD), seen)
        }
    }

    @Test
    fun `cancelling discards unfinished touches and pending taps`() {
        runTest {
            val touch = touch()
            touch.down(10f, 10f, 0)
            touch.cancel()
            touch.up(10f, 900f, 100)
            tap(touch, 1_000)
            touch.cancel()
            tap(touch, 1_100)
            assertTrue(seen.isEmpty())
            advanceTimeBy(GestureRecognizer.DOUBLE_TAP_MS)
            runCurrent()
            assertEquals(listOf(Gesture.TAP), seen)
        }
    }

    @Test
    fun `ending the surface scope prevents deferred and later gestures`() {
        runTest {
            val lifetime = Job()
            val touch = GestureRecognizer(CoroutineScope(StandardTestDispatcher(testScheduler) + lifetime), seen::add)
            tap(touch, 1_000)
            lifetime.cancel()
            advanceTimeBy(GestureRecognizer.DOUBLE_TAP_MS)
            runCurrent()
            touch.down(50f, 50f, 2_000)
            touch.up(50f, 50f, 2_050)
            assertTrue(seen.isEmpty())
        }
    }

    @Test
    fun `the ring maps media keys and swallows its own bounce`() {
        assertTrue(ring.onKeyDown(RingKeys.KEY_PREVIOUS, 0))
        assertTrue(ring.onKeyDown(RingKeys.KEY_NEXT, 100))
        assertFalse(ring.onKeyDown(999, 200))
        assertEquals(listOf(Gesture.SWIPE_FORWARD, Gesture.SWIPE_BACKWARD), seen)
        seen.clear()

        ring.onKeyDown(RingKeys.KEY_PLAY, 1_000)
        ring.onKeyDown(RingKeys.KEY_PLAY, 1_030)
        assertEquals(listOf(Gesture.TAP), seen)
        seen.clear()

        ring.onKeyDown(RingKeys.KEY_PLAY, 1_200)
        assertEquals(listOf(Gesture.DOUBLE_TAP), seen)
    }

    @Test
    fun `every gesture keeps its existing Core intent and source distinction`() {
        assertEquals(HudInputKinds.OLDER, Gesture.SWIPE_FORWARD.toInputKind())
        assertEquals(HudInputKinds.NEWER, Gesture.SWIPE_BACKWARD.toInputKind())
        assertEquals(HudInputKinds.NEWEST, Gesture.TAP.toInputKind())
        assertEquals(HudInputKinds.VOICE, Gesture.LONG_PRESS.toInputKind())
        assertEquals(HudInputKinds.MENU, Gesture.DOUBLE_TAP.toInputKind(HudInputSources.TOUCHPAD))
        assertEquals(HudInputKinds.MENU, Gesture.DOUBLE_TAP.toInputKind(HudInputSources.KEY))
        assertEquals(HudInputKinds.BACK, Gesture.DOUBLE_TAP.toInputKind(HudInputSources.RING))
        assertEquals(HudInputKinds.NEWEST, Gesture.TAP.toInputKind(HudInputSources.RING))
    }
}
