package com.jsos.design.hud

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.jsos.design.fonts.JetBrainsMono

/**
 * HUD text roles at the NORMAL reading preset (12 sp). The reading-size presets from
 * [HudTextSize] scale [body], [label] and [strip] together in the HUD phase.
 */
@Immutable
data class HudTypography(
    val strip: TextStyle,
    val meta: TextStyle,
    val body: TextStyle,
    val label: TextStyle,
    val title: TextStyle,
    val menu: TextStyle,
    val hint: TextStyle,
    /** Compact refinements shrink chat glyphs separately from line heights and UI labels. */
    val transcriptScale: Float = 1f,
)

val JsosHudTypography =
    HudTypography(
        // 2.x draws the strip four points under the body (min 7 sp), times 1.5: 10.5.
        strip =
            TextStyle(
                fontFamily = JetBrainsMono,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.7.sp,
                lineHeight = 16.sp,
            ),
        meta =
            TextStyle(
                fontFamily = JetBrainsMono,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.5.sp,
                lineHeight = 16.sp,
            ),
        body =
            TextStyle(
                fontFamily = JetBrainsMono,
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                lineHeight = 16.sp,
            ),
        label =
            TextStyle(
                fontFamily = JetBrainsMono,
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                lineHeight = 16.sp,
            ),
        title =
            TextStyle(
                fontFamily = JetBrainsMono,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.7.sp,
                lineHeight = 18.sp,
            ),
        menu =
            TextStyle(
                fontFamily = JetBrainsMono,
                fontSize = 10.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 1.sp,
                lineHeight = 12.sp,
            ),
        hint =
            TextStyle(
                fontFamily = JetBrainsMono,
                fontSize = 10.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 1.sp,
                lineHeight = 12.sp,
            ),
    )

val LocalJsosHudTypography = staticCompositionLocalOf { JsosHudTypography }

/**
 * The reading text at one of the 2.x presets ([HudTextSize]); menu boxes and hint lines keep
 * their size, because their frames are fixed.
 */
fun HudTypography.scaledTo(size: HudTextSize): HudTypography {
    val factor = size.size.value / HudTextSize.NORMAL.size.value
    if (factor == 1f) return this

    fun TextUnit.scaled(): TextUnit = if (isSpecified) this * factor else this

    fun TextStyle.scaled(): TextStyle =
        copy(fontSize = fontSize.scaled(), lineHeight = lineHeight.scaled(), letterSpacing = letterSpacing.scaled())
    return copy(
        strip = strip.scaled(),
        meta = meta.scaled(),
        body = body.scaled(),
        label = label.scaled(),
        title = title.scaled(),
    )
}
