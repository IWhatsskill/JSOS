package com.jsos.glasses

import android.view.KeyEvent
import com.jsos.core.protocol.Gesture
import java.util.ArrayDeque

/** Rokid also reports a temple LEFT swipe as UP, and RIGHT as DOWN, shortly after the horizontal key. */
internal class LauncherDpad {
    private data class Horizontal(val at: Long, val step: Gesture)
    private val pending = ArrayDeque<Horizontal>()

    fun reset() = pending.clear()

    /** Called for key-down events. Consume only directional keys belonging to the launcher. */
    fun handle(key: Int, repeat: Int, at: Long, onStep: (Gesture) -> Unit): Boolean {
        val step = when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> Gesture.SWIPE_FORWARD
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> Gesture.SWIPE_BACKWARD
            else -> return false
        }
        if (repeat > 0) return true
        pending.removeAll { at - it.at !in 0L..COMPANION_MS }
        if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
            pending.addLast(Horizontal(at, step))
        } else {
            // Each horizontal key can account for exactly one companion key, even in a burst.
            val matching = pending.firstOrNull { it.step == step }
            if (matching != null) {
                pending.remove(matching)
                return true
            }
        }
        onStep(step)
        return true
    }

    private companion object {
        const val COMPANION_MS = 75L
    }
}
