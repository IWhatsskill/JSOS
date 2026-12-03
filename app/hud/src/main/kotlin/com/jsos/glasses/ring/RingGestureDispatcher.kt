package com.jsos.glasses.ring

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path

/** Taps, long presses and swipes on the glasses' screen for the ring (JSOS 2.x `R08GestureDispatcher`). */
internal class RingGestureDispatcher(
    private val service: AccessibilityService,
    private val log: (String) -> Unit,
) {
    fun tap(
        x: Float,
        y: Float,
    ) {
        dispatch(Path().apply { moveTo(x, y) }, TAP_MS)
        log("ring gesture tap")
    }

    fun longPress(
        x: Float,
        y: Float,
    ) {
        val submitted = dispatch(Path().apply { moveTo(x, y) }, LONG_PRESS_MS)
        log("ring gesture long press submitted=$submitted")
    }

    fun horizontalSwipe(forward: Boolean) {
        val metrics = service.resources.displayMetrics
        val y = metrics.heightPixels * 0.52f
        val startX = metrics.widthPixels * if (forward) 0.78f else 0.22f
        val endX = metrics.widthPixels * if (forward) 0.22f else 0.78f
        dispatch(
            Path().apply {
                moveTo(startX, y)
                lineTo(endX, y)
            },
            HORIZONTAL_SWIPE_MS,
        )
    }

    fun verticalSwipe(forward: Boolean) {
        val metrics = service.resources.displayMetrics
        val x = metrics.widthPixels * 0.50f
        val startY = metrics.heightPixels * if (forward) 0.74f else 0.28f
        val endY = metrics.heightPixels * if (forward) 0.28f else 0.74f
        dispatch(
            Path().apply {
                moveTo(x, startY)
                lineTo(x, endY)
            },
            VERTICAL_SWIPE_MS,
        )
    }

    private fun dispatch(
        path: Path,
        durationMs: Long,
    ): Boolean =
        service.dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, durationMs)).build(),
            null,
            null,
        )

    private companion object {
        const val TAP_MS = 70L
        const val LONG_PRESS_MS = 850L
        const val HORIZONTAL_SWIPE_MS = 130L
        const val VERTICAL_SWIPE_MS = 160L
    }
}
