package com.jsos.core.protocol

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/** What the wearer can do on the temple touchpad or with the ring. */
enum class Gesture {
    SWIPE_FORWARD,
    SWIPE_BACKWARD,
    TAP,
    DOUBLE_TAP,
    LONG_PRESS,
    ;

    /**
     * What Core is asked to do. Forward is towards the eyes and moves back in time, the way the
     * JSOS 2.x HUD maps it; a tap returns to the newest entry and a long press starts talking.
     * The double tap differs by where it came from, as in 2.x: on the temple (and the glasses'
     * back key) it opens the menu, on the ring it goes back or, in the conversation, starts
     * talking. While the menu is open Core reads the same intents as moving and choosing.
     */
    fun toInputKind(source: String = HudInputSources.TOUCHPAD): String =
        when (this) {
            SWIPE_FORWARD -> HudInputKinds.OLDER
            SWIPE_BACKWARD -> HudInputKinds.NEWER
            TAP -> HudInputKinds.NEWEST
            DOUBLE_TAP -> if (source == HudInputSources.RING) HudInputKinds.BACK else HudInputKinds.MENU
            LONG_PRESS -> HudInputKinds.VOICE
        }
}

/**
 * Turns touchpad movement into gestures. Android types stay outside so this runs on the JVM:
 * the activity feeds it coordinates and a timestamp. Thresholds are the device-proven JSOS 2.x
 * values for the Rokid temple touchpad, which is linear, so a horizontal swipe towards the eyes
 * counts the same as a vertical one. Calls and the supplied scope run on one thread.
 */
class GestureRecognizer(
    private val scope: CoroutineScope,
    private val onSequenceStart: () -> Unit,
    private val onGesture: (Gesture) -> Unit,
) {
    constructor(scope: CoroutineScope, onGesture: (Gesture) -> Unit) : this(scope, {}, onGesture)

    private var startX = 0f
    private var startY = 0f
    private var startedAt = 0L
    private var tracking = false
    private var rightAdvances = false
    private var lastTapAt: Long? = null
    private var pendingTap: Job? = null

    fun down(
        x: Float,
        y: Float,
        timeMs: Long,
        rightAdvances: Boolean = false,
    ) {
        if (!scope.isActive) {
            cancel()
            return
        }
        this.rightAdvances = rightAdvances
        lastTapAt?.let { previous ->
            if (timeMs - previous in 0 until DOUBLE_TAP_MS) {
                // A possible second touch must finish before a single tap can run a control.
                pendingTap?.cancel()
                pendingTap = null
            } else {
                flushTap()
            }
        }
        if (lastTapAt == null) onSequenceStart()
        startX = x
        startY = y
        startedAt = timeMs
        tracking = true
    }

    fun up(
        x: Float,
        y: Float,
        timeMs: Long,
    ) {
        if (!scope.isActive) {
            cancel()
            return
        }
        if (!tracking) return
        tracking = false
        val dx = x - startX
        val dy = y - startY
        val held = timeMs - startedAt
        val still = abs(dx) < TAP_MOVE && abs(dy) < TAP_MOVE
        if (still && held > LONG_PRESS_MS) {
            discardTap()
            onGesture(Gesture.LONG_PRESS)
            return
        }
        if (abs(dx) > SWIPE || abs(dy) > SWIPE) {
            discardTap()
            val primary = when {
                abs(dy) > abs(dx) -> dy
                rightAdvances -> dx
                else -> -dx
            }
            onGesture(if (primary < 0) Gesture.SWIPE_FORWARD else Gesture.SWIPE_BACKWARD)
            return
        }
        if (!still || held < 0) {
            discardTap()
            return
        }
        val previous = lastTapAt
        if (previous != null && timeMs - previous in 0 until DOUBLE_TAP_MS) {
            discardTap()
            onGesture(Gesture.DOUBLE_TAP)
        } else {
            // If the second touch ended too late, the two taps remain independent.
            flushTap()
            lastTapAt = timeMs
            pendingTap =
                scope.launch {
                    delay(DOUBLE_TAP_MS)
                    if (lastTapAt == timeMs) {
                        pendingTap = null
                        lastTapAt = null
                        onGesture(Gesture.TAP)
                    }
                }
        }
    }

    /** Cancels both an unfinished touch and a deferred single tap when the surface leaves. */
    fun cancel() {
        tracking = false
        discardTap()
    }

    private fun flushTap() {
        val hadTap = lastTapAt != null
        discardTap()
        if (hadTap) onGesture(Gesture.TAP)
    }

    private fun discardTap() {
        pendingTap?.cancel()
        pendingTap = null
        lastTapAt = null
    }

    companion object {
        const val SWIPE = 100f
        const val TAP_MOVE = 50f
        const val LONG_PRESS_MS = 500L

        /** The temple touchpad is easy to mistime, so 2.x allows 400 ms between taps. */
        const val DOUBLE_TAP_MS = 400L
    }
}
