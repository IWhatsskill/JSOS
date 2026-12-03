package com.jsos.glasses

import android.content.Context
import android.os.PowerManager

/**
 * Lights the glasses display for a few seconds when Core sends new content.
 *
 * The glasses sleep on their own. Over the direct CXR-M link the phone can light the display
 * through the SDK, but the Hi Rokid client cannot, so the glasses app has to do it: a bright
 * wake lock with `ACQUIRE_CAUSES_WAKEUP` is the only way an app can, deprecated but honoured by
 * this device, and it is held for seconds, never permanently.
 */
internal class HudWake(
    context: Context,
    private val log: (String) -> Unit = {},
) {
    @Suppress("DEPRECATION")
    private val lock =
        context.getSystemService(PowerManager::class.java).newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
            WAKE_TAG,
        )

    /** Wakes the display and keeps it on for [millis]; a second call restarts that window. */
    fun nudge(millis: Long = WINDOW_MS) {
        runCatching { lock.acquire(millis) }
            .onFailure { log("wake lock refused (${it.javaClass.simpleName})") }
    }

    private companion object {
        const val WAKE_TAG = "jsos-hud:content"
        const val WINDOW_MS = 8_000L
    }
}
