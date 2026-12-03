package com.jsos.design.watch

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * JSOS Watch colour roles: the dark, AMOLED-first counterpart of the Core palette. Black stays
 * black (burn-in and battery), surfaces are the deep blue-grey JSOS 2.x used for its dark deck
 * accents, and the status hues are the bright variants that read on black at a glance. Same
 * semantics as Core: cyan = structure, green = genuine OK / live, yellow = busy, orange = warning,
 * red = error. See docs/design/01_PALETTE.md.
 */
@Immutable
data class JsosWatchColors(
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    val disabled: Color,
    val accent: Color,
    val accentSoft: Color,
    val ok: Color,
    val okSoft: Color,
    val caution: Color,
    val warn: Color,
    val error: Color,
)

private val Cyan = Color(0xFF22D3EE)
private val Green = Color(0xFF63F45C)

val JsosWatchDarkColors =
    JsosWatchColors(
        background = Color(0xFF000000),
        surface = Color(0xFF12191C),
        surfaceRaised = Color(0xFF1A2327),
        border = Cyan.copy(alpha = 0.30f),
        text = Color(0xFFE7EDF2),
        muted = Color(0xFF9EB7A8),
        disabled = Color(0xFF587465),
        accent = Cyan,
        accentSoft = Cyan.copy(alpha = 0.16f),
        ok = Green,
        okSoft = Green.copy(alpha = 0.16f),
        caution = Color(0xFFFFD166),
        warn = Color(0xFFFF9F1C),
        error = Color(0xFFFF5F56),
    )

val LocalJsosWatchColors = staticCompositionLocalOf { JsosWatchDarkColors }
