package com.jsos.glasses

import android.view.KeyEvent
import com.jsos.core.protocol.RingKeys

/** Routes HUD-owned keys before a focused view can consume them. */
internal object HudKeyDispatch {
    fun handles(keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_NOTIFICATION,
            RingKeys.KEY_PREVIOUS,
            RingKeys.KEY_NEXT,
            RingKeys.KEY_PLAY,
            RingKeys.KEY_PAUSE,
            RingKeys.KEY_PLAY_PAUSE,
            RingKeys.KEY_HEADSET_HOOK,
            -> true
            else -> false
        }

    /** Repeats and releases of owned keys are consumed without repeating the gesture. */
    fun dispatch(
        keyCode: Int,
        action: Int,
        repeatCount: Int,
        onFirstDown: () -> Unit,
        fallback: () -> Boolean,
    ): Boolean {
        if (!handles(keyCode)) return fallback()
        if (action == KeyEvent.ACTION_DOWN && repeatCount == 0) onFirstDown()
        return true
    }
}
