package com.jsos.glasses

import android.view.KeyEvent
import com.jsos.core.protocol.Gesture
import org.junit.Assert.*
import org.junit.Test

class LauncherDpadTest {
    private val dpad = LauncherDpad()
    private val steps = mutableListOf<Gesture>()
    private fun down(key: Int, time: Long, repeats: Int = 0) = dpad.handle(key, repeats, time) { steps.add(it) }

    @Test fun physicalRokidPairsEmitTheFirstStepImmediatelyAndConsumeOnlyItsCompanion() {
        assertTrue(down(KeyEvent.KEYCODE_DPAD_RIGHT, 1000))
        assertEquals(listOf(Gesture.SWIPE_BACKWARD), steps)
        down(KeyEvent.KEYCODE_DPAD_DOWN, 1026)
        down(KeyEvent.KEYCODE_DPAD_LEFT, 1600)
        down(KeyEvent.KEYCODE_DPAD_UP, 1645)
        assertEquals(listOf(Gesture.SWIPE_BACKWARD, Gesture.SWIPE_FORWARD), steps)
    }

    @Test fun fastSwipesAndChangesOfDirectionAreIndependent() {
        down(KeyEvent.KEYCODE_DPAD_RIGHT, 100)
        down(KeyEvent.KEYCODE_DPAD_RIGHT, 125)
        down(KeyEvent.KEYCODE_DPAD_DOWN, 135)
        down(KeyEvent.KEYCODE_DPAD_DOWN, 148)
        down(KeyEvent.KEYCODE_DPAD_LEFT, 163)
        down(KeyEvent.KEYCODE_DPAD_UP, 184)
        assertEquals(listOf(Gesture.SWIPE_BACKWARD, Gesture.SWIPE_BACKWARD, Gesture.SWIPE_FORWARD), steps)
    }

    @Test fun independentVerticalKeysAreStillStepsAndRepeatsDoNotMove() {
        down(KeyEvent.KEYCODE_DPAD_RIGHT, 0)
        down(KeyEvent.KEYCODE_DPAD_RIGHT, 10, 1)
        down(KeyEvent.KEYCODE_DPAD_UP, 25)
        down(KeyEvent.KEYCODE_DPAD_DOWN, 90)
        down(KeyEvent.KEYCODE_DPAD_DOWN, 108)
        down(KeyEvent.KEYCODE_DPAD_DOWN, 120, 2)
        assertFalse(down(KeyEvent.KEYCODE_ENTER, 125))
        assertEquals(listOf(Gesture.SWIPE_BACKWARD, Gesture.SWIPE_FORWARD, Gesture.SWIPE_BACKWARD, Gesture.SWIPE_BACKWARD), steps)
    }

    @Test fun returningToTheLauncherDoesNotReuseAnOldCompanion() {
        down(KeyEvent.KEYCODE_DPAD_LEFT, 1000)
        dpad.reset()
        down(KeyEvent.KEYCODE_DPAD_UP, 1015)
        assertEquals(listOf(Gesture.SWIPE_FORWARD, Gesture.SWIPE_FORWARD), steps)
    }
}
