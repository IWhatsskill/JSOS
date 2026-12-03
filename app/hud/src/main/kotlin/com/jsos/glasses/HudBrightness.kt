package com.jsos.glasses

import android.content.Context
import android.provider.Settings
import android.view.Window
import kotlin.math.roundToInt

/** The same 15-level scale used on Rokid's settings page. A window-only change needs no special access. */
internal object HudBrightness {
    const val STEPS = 15
    private const val MAX_RAW = 255

    fun nextLevel(raw: Int, delta: Int): Int {
        val current = (raw.coerceIn(1, MAX_RAW) * STEPS.toFloat() / MAX_RAW).roundToInt().coerceIn(1, STEPS)
        return (current + delta).coerceIn(1, STEPS)
    }

    /** Returns the applied level or null when neither the system nor an active HUD window accepted it. */
    fun adjust(context: Context, window: Window?, delta: Int): Int? {
        if (delta != 1 && delta != -1) return null
        val resolver = context.contentResolver
        val setting = Settings.System.SCREEN_BRIGHTNESS
        val overrideRaw = window?.attributes?.screenBrightness?.takeIf { it in 0f..1f }?.let { (it * MAX_RAW).roundToInt() }
        val raw = overrideRaw ?: runCatching { Settings.System.getInt(resolver, setting) }.getOrNull() ?: return null
        val level = nextLevel(raw, delta)
        val next = level * MAX_RAW / STEPS
        // Android may use a raw brightness below the first Rokid step. Never brighten on "darker".
        if ((delta < 0 && next >= raw) || (delta > 0 && next <= raw)) return level
        val global = runCatching {
            Settings.System.canWrite(context) && Settings.System.putInt(resolver, setting, next)
        }.getOrDefault(false)
        if (!global && window == null) return null
        if (window != null && (!global || overrideRaw != null)) {
            val attributes = window.attributes
            attributes.screenBrightness = if (global) -1f else next.toFloat() / MAX_RAW
            window.attributes = attributes
        }
        return level
    }
}
