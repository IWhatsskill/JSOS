package com.jsos.transport.rokid.hud

import com.jsos.core.protocol.RingKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the ring did: swipes, taps, or a single tap followed by a swipe. */
enum class RingGesture {
    SWIPE_FORWARD,
    SWIPE_BACKWARD,
    TAP,
    DOUBLE_TAP,
    TRIPLE_TAP,
    QUADRUPLE_TAP,
    TAP_SWIPE_FORWARD,
    TAP_SWIPE_BACKWARD,
}

/**
 * The ring, inside JSOS and out (JSOS 2.x `RingMediaKeyHandler` with `R08TapSequenceRecognizer`):
 * a single pending tap combines with a swipe. Otherwise swipes fire at once and taps are counted
 * until [windowMs] passes without another one or the fourth arrives. A second tap inside [bounceMs]
 * is the ring bouncing.
 */
class RingTaps(
    private val scope: CoroutineScope,
    private val bounceMs: Long = RingKeys.BOUNCE_MS,
    private val windowMs: Long = WINDOW_MS,
    private val maxTaps: Int = MAX_TAPS,
    private val onSequenceStart: () -> Unit = {},
    private val onGesture: (RingGesture) -> Unit,
) {
    private var pending: Job? = null
    private var lastTapAt = 0L
    private var taps = 0

    /** True when the key belongs to the ring (and was taken). */
    fun onKeyDown(
        keyCode: Int,
        timeMs: Long,
    ): Boolean {
        when (keyCode) {
            RingKeys.KEY_PREVIOUS -> swipe(timeMs, RingGesture.SWIPE_FORWARD, RingGesture.TAP_SWIPE_FORWARD)
            RingKeys.KEY_NEXT -> swipe(timeMs, RingGesture.SWIPE_BACKWARD, RingGesture.TAP_SWIPE_BACKWARD)
            RingKeys.KEY_PLAY, RingKeys.KEY_PAUSE, RingKeys.KEY_PLAY_PAUSE, RingKeys.KEY_HEADSET_HOOK -> tap(timeMs)
            else -> return false
        }
        return true
    }

    fun cancel() {
        pending?.cancel()
        pending = null
        lastTapAt = 0L
        taps = 0
    }

    private fun swipe(
        now: Long,
        swipe: RingGesture,
        combo: RingGesture,
    ) {
        val count = taps.takeIf { pending != null && now - lastTapAt in 0L..windowMs } ?: 0
        cancel()
        if (count == 0) onSequenceStart()
        if (count == 1) {
            onGesture(combo)
        } else {
            onGesture(swipe)
            if (count > 1) emitTaps(count)
        }
    }

    private fun tap(now: Long) {
        if (pending != null) {
            val delta = now - lastTapAt
            if (delta < bounceMs) return
            if (delta <= windowMs) {
                pending?.cancel()
                taps++
                lastTapAt = now
                if (taps >= maxTaps) resolve() else schedule()
                return
            }
            cancel()
        }
        onSequenceStart()
        taps = 1
        lastTapAt = now
        schedule()
    }

    private fun schedule() {
        pending =
            scope.launch {
                delay(windowMs)
                resolve()
            }
    }

    private fun resolve() {
        val count = taps.coerceIn(1, maxTaps)
        pending = null
        lastTapAt = 0L
        taps = 0
        emitTaps(count)
    }

    private fun emitTaps(count: Int) {
        onGesture(
            when (count) {
                1 -> RingGesture.TAP
                2 -> RingGesture.DOUBLE_TAP
                3 -> RingGesture.TRIPLE_TAP
                else -> RingGesture.QUADRUPLE_TAP
            },
        )
    }

    companion object {
        /** JSOS 2.x global values: taps up to 650 ms apart belong together, at most four. */
        const val WINDOW_MS = 650L
        const val MAX_TAPS = 4
    }
}
