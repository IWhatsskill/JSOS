package com.jsos.design.phone

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.jsos.design.fonts.PlexMono
import com.jsos.design.fonts.PlexSans

/**
 * Text roles of JSOS Core, one per job. Values are the ones drawn on the step-B canvas so the
 * screenshot tests reproduce it; every screen picks from here instead of sizing text inline.
 */
@Immutable
data class JsosTypography(
    val brand: TextStyle,
    val subtitle: TextStyle,
    val cardTitle: TextStyle,
    val body: TextStyle,
    val bodySmall: TextStyle,
    val sectionLabel: TextStyle,
    val chip: TextStyle,
    val tab: TextStyle,
    val tile: TextStyle,
    val button: TextStyle,
    val primaryButton: TextStyle,
    val monoValue: TextStyle,
    val monoMeta: TextStyle,
    val monoLabel: TextStyle,
    val monoBody: TextStyle,
    val monoTitle: TextStyle,
    val monoChip: TextStyle,
    val monoHint: TextStyle,
)

val JsosPhoneTypography =
    JsosTypography(
        brand =
            TextStyle(
                fontFamily = PlexSans,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
            ),
        subtitle = TextStyle(fontFamily = PlexSans, fontSize = 13.sp, fontWeight = FontWeight.Normal),
        cardTitle = TextStyle(fontFamily = PlexSans, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        body = TextStyle(fontFamily = PlexSans, fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
        bodySmall =
            TextStyle(
                fontFamily = PlexSans,
                fontSize = 13.sp,
                fontWeight = FontWeight.Normal,
                lineHeight = 18.sp,
            ),
        sectionLabel =
            TextStyle(
                fontFamily = PlexSans,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.9.sp,
            ),
        chip =
            TextStyle(
                fontFamily = PlexSans,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
            ),
        tab = TextStyle(fontFamily = PlexSans, fontSize = 11.sp, fontWeight = FontWeight.Medium),
        tile = TextStyle(fontFamily = PlexSans, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
        button =
            TextStyle(
                fontFamily = PlexSans,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.7.sp,
            ),
        primaryButton =
            TextStyle(
                fontFamily = PlexSans,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
            ),
        monoValue = TextStyle(fontFamily = PlexMono, fontSize = 14.sp, fontWeight = FontWeight.Medium),
        monoMeta = TextStyle(fontFamily = PlexMono, fontSize = 11.sp, fontWeight = FontWeight.Normal),
        monoLabel =
            TextStyle(
                fontFamily = PlexMono,
                fontSize = 10.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.8.sp,
            ),
        monoBody =
            TextStyle(
                fontFamily = PlexMono,
                fontSize = 13.sp,
                fontWeight = FontWeight.Normal,
                lineHeight = 18.sp,
            ),
        monoTitle = TextStyle(fontFamily = PlexMono, fontSize = 16.sp, fontWeight = FontWeight.Medium),
        monoChip = TextStyle(fontFamily = PlexMono, fontSize = 12.sp, fontWeight = FontWeight.Medium),
        monoHint =
            TextStyle(
                fontFamily = PlexMono,
                fontSize = 9.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.5.sp,
            ),
    )

val LocalJsosPhoneTypography = staticCompositionLocalOf { JsosPhoneTypography }
