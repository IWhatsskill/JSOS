package com.jsos.core.protocol

/**
 * The R08 ring shows up as a Bluetooth remote and sends media keys (JSOS 2.x
 * `RingMediaKeyHandler`). Key codes are plain integers to keep this testable on the JVM. This
 * reading reports a tap at once; the glasses count taps first (`RingTaps`), as 2.x does, and use
 * the key codes and the bounce from here.
 */
class RingKeys(
    private val onGesture: (Gesture) -> Unit,
) {
    private var lastTapAt = 0L
    private var lastKey = 0

    /** True when the key belonged to the ring and was handled. */
    fun onKeyDown(
        keyCode: Int,
        timeMs: Long,
    ): Boolean {
        when (keyCode) {
            KEY_PREVIOUS -> onGesture(Gesture.SWIPE_FORWARD)
            KEY_NEXT -> onGesture(Gesture.SWIPE_BACKWARD)
            KEY_PLAY, KEY_PAUSE, KEY_PLAY_PAUSE, KEY_HEADSET_HOOK -> tap(keyCode, timeMs)
            else -> return false
        }
        return true
    }

    private fun tap(
        keyCode: Int,
        timeMs: Long,
    ) {
        // The ring bounces: the same key twice within a few dozen milliseconds is one press.
        if (keyCode == lastKey && timeMs - lastTapAt < BOUNCE_MS) return
        val double = timeMs - lastTapAt < DOUBLE_TAP_MS
        lastKey = keyCode
        lastTapAt = timeMs
        if (double) {
            lastTapAt = 0
            onGesture(Gesture.DOUBLE_TAP)
        } else {
            onGesture(Gesture.TAP)
        }
    }

    companion object {
        const val KEY_PREVIOUS = 88
        const val KEY_NEXT = 87
        const val KEY_PLAY = 126
        const val KEY_PAUSE = 127
        const val KEY_PLAY_PAUSE = 85
        const val KEY_HEADSET_HOOK = 79

        /** JSOS 2.x values for the ring's own bounce and its tap sequences. */
        const val BOUNCE_MS = 75L
        const val DOUBLE_TAP_MS = 400L
    }
}
