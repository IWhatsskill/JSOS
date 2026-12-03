package com.jsos.design.hud

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Tokens for the Rokid Glasses HUD.
 *
 * The optics are two monochrome green micro-LED engines behind diffractive waveguides: there is
 * exactly one hue. Every lit pixel is the same green at some luminance over a black floor that
 * the wearer sees as transparent. Hue therefore carries no information on this display; hierarchy
 * and state are expressed with a luminance ladder, line weight and style, glyphs and labels.
 *
 * The ladder follows Rokid's AIUI monochrome-green spec (100 / 72 / 48 / 24 / 12 / 6 %). The
 * device-proven JSOS 2.x values map onto it (see docs/decisions/0003). The base green is the
 * spec's #40FF5E; its green channel is 255 like JSOS 2.x's #00FF00, so it renders at least as
 * bright under any channel- or luminance-based mapping the firmware may apply.
 */
object HudLuminance {
    /** Scarce: the selected value, the streaming message outline, the active point. */
    const val FULL = 1f

    /** Normal readable text and active structural lines. */
    const val PRIMARY = 0.72f

    /** Secondary text, normal frames, inactive controls. */
    const val SECONDARY = 0.48f

    /** Dividers, inactive lines, disabled text. Never the only carrier of meaning. */
    const val MUTED = 0.24f

    /** Selected or raised surface tint. Large fills above this bloom on the waveguide. */
    const val TINT = 0.12f

    /** Atmospheric grouping tint. */
    const val TRACE = 0.06f
}

@Immutable
data class JsosHudColors(
    /** The one hue at full luminance. */
    val green: Color,
    /** Black: the transparent floor. Never a translucent grey. */
    val background: Color,
) {
    val ink: Color get() = green
    val inkPrimary: Color get() = green.copy(alpha = HudLuminance.PRIMARY)
    val inkSecondary: Color get() = green.copy(alpha = HudLuminance.SECONDARY)
    val inkDisabled: Color get() = green.copy(alpha = HudLuminance.MUTED)
    val lineStrong: Color get() = green.copy(alpha = HudLuminance.PRIMARY)
    val lineDefault: Color get() = green.copy(alpha = HudLuminance.SECONDARY)
    val lineMuted: Color get() = green.copy(alpha = HudLuminance.MUTED)
    val lineTrace: Color get() = green.copy(alpha = HudLuminance.TINT)
    val surfaceActive: Color get() = green.copy(alpha = HudLuminance.TINT)
    val surfaceSubtle: Color get() = green.copy(alpha = HudLuminance.TRACE)
}

val JsosHudMonoColors =
    JsosHudColors(
        green = Color(0xFF40FF5E),
        background = Color.Black,
    )

/** The Rokid HUD render surface is a fixed 480 x 640 portrait canvas. */
object HudCanvas {
    val width: Dp = 480.dp
    val height: Dp = 640.dp
}

/**
 * Device-proven safe-zone geometry from JSOS 2.x (HUD r239). Do not change without a new
 * device proof: the top band ghosts, and the mid position keeps 66 % of the height usable.
 */
object HudSafeZone {
    val topGhost: Dp = 82.dp
    const val MID_HEIGHT_FRACTION = 0.66f
    const val PANEL_WIDTH_FRACTION = 0.94f
}

/** Line weights: 1 dp is the default everywhere, 2 dp marks selection or strong focus only. */
object HudLine {
    val hairline: Dp = 1.dp
    val strong: Dp = 2.dp
}

/** Radii: small on purpose; the 2.x rounded conversation outline is the one large exception. */
object HudRadius {
    val frame: Dp = 2.dp
    val control: Dp = 4.dp
    val panel: Dp = 6.dp
}

/** Reading-size presets (sp) carried over from JSOS 2.x; monospace text throughout. */
enum class HudTextSize(
    val size: TextUnit,
    val label: String,
) {
    COMPACT(10.sp, "Compact"),
    NORMAL(12.sp, "Normal"),
    COMFORTABLE(14.sp, "Comfortable"),
    LARGE(16.sp, "Large"),
}
