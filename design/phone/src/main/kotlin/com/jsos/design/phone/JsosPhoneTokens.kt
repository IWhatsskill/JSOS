package com.jsos.design.phone

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * JSOS Core colour roles. One value per role, one role per value; the full contract with usage
 * rules and contrast figures is docs/design/01_PALETTE.md and PaletteContrastTest guards it.
 *
 * The original light palette uses off-white screens, white cards, cyan as the structural
 * language, green strictly for real OK / online / ready / live signals, yellow for busy, orange
 * for warnings, red for errors. Full-colour hue is allowed here - unlike the HUD - but the
 * semantics are fixed so that Core, Watch and HUD tell the same story.
 */
@Immutable
data class JsosPhoneColors(
    // Surfaces
    val screenTop: Color,
    val screenMid: Color,
    val screenBottom: Color,
    val card: Color,
    val cardAlt: Color,
    val cardDark: Color,
    // Text
    val text: Color,
    val mutedStrong: Color,
    val muted: Color,
    val disabled: Color,
    // Structure: cyan is the UI language (borders, icons, active selection, section labels)
    val accent: Color,
    /** Darker cyan for small text; [accent] itself stays for icons, borders and large labels. */
    val accentInk: Color,
    val accentSoft: Color,
    val border: Color,
    val borderSubtle: Color,
    // Status: green only for genuine OK / online / paired / ready / live
    val ok: Color,
    val okInk: Color,
    val okSoft: Color,
    /** Yellow: busy, thinking, recognising, wake. */
    val caution: Color,
    val cautionInk: Color,
    /** Orange: warning, retry, degraded, offline-but-recoverable. */
    val warn: Color,
    val warnInk: Color,
    val warnSoft: Color,
    /** Red: error, disconnect action, destructive. */
    val error: Color,
    val errorInk: Color,
    val errorSoft: Color,
    // Overlay
    val scrim: Color,
    val onAccent: Color = Color.White,
)

private val Cyan = Color(0xFF168CAA)
private val Green = Color(0xFF22A35A)
private val Orange = Color(0xFFC98024)
private val Red = Color(0xFFD84B4B)
private val Ink = Color(0xFF171A1D)

val JsosPhoneLightColors =
    JsosPhoneColors(
        screenTop = Color(0xFFF4F5F2),
        screenMid = Color(0xFFEEF0ED),
        screenBottom = Color(0xFFE5E9E5),
        card = Color(0xFFFFFFFF),
        cardAlt = Color(0xFFF7F8F5),
        cardDark = Color(0xFFE8ECE8),
        text = Ink,
        mutedStrong = Color(0xFF3C444A),
        muted = Color(0xFF6F777D),
        disabled = Color(0xFF9AA3A8),
        accent = Cyan,
        accentInk = Color(0xFF0F6F87),
        accentSoft = Cyan.copy(alpha = 0.12f),
        border = Cyan.copy(alpha = 0.54f),
        borderSubtle = Cyan.copy(alpha = 0.24f),
        ok = Green,
        okInk = Color(0xFF177540),
        okSoft = Green.copy(alpha = 0.12f),
        caution = Color(0xFFB88414),
        cautionInk = Color(0xFF8A6210),
        warn = Orange,
        warnInk = Color(0xFF8F5A16),
        warnSoft = Orange.copy(alpha = 0.12f),
        error = Red,
        errorInk = Color(0xFFB63A3A),
        errorSoft = Red.copy(alpha = 0.12f),
        scrim = Ink.copy(alpha = 0.40f),
    )

/** Spacing and shape tokens shared by Core panels and conversation surfaces. */
object JsosPhoneSpacing {
    val sectionSpacing = 10.dp
    val panelRadius = 18.dp
    val panelPadding = 10.dp
    val messageSpacing = 8.dp
    val bubbleRadius = 15.dp
}

val LocalJsosPhoneColors = staticCompositionLocalOf { PhoneColorWorld.defaultWorld.colors }
