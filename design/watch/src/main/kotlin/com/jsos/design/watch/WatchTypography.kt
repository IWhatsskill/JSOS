package com.jsos.design.watch

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.jsos.design.fonts.PlexMono
import com.jsos.design.fonts.PlexSans

/**
 * Watch text roles for a 192 dp round face (Pixel-class; larger faces get more air, not
 * bigger type). Plex Mono for session, status and meta, Plex Sans for actions and captions.
 */
@Immutable
data class WatchTypography(
    val title: TextStyle,
    val status: TextStyle,
    val action: TextStyle,
    val meta: TextStyle,
    val caption: TextStyle,
    val listening: TextStyle,
)

val JsosWatchTypography =
    WatchTypography(
        title =
            TextStyle(
                fontFamily = PlexMono,
                fontSize = 11.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 1.sp,
                lineHeight = 14.sp,
            ),
        status =
            TextStyle(
                fontFamily = PlexMono,
                fontSize = 24.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 2.sp,
                lineHeight = 28.sp,
            ),
        action =
            TextStyle(
                fontFamily = PlexSans,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 13.sp,
            ),
        meta =
            TextStyle(
                fontFamily = PlexMono,
                fontSize = 10.sp,
                fontWeight = FontWeight.Normal,
                lineHeight = 13.sp,
            ),
        caption =
            TextStyle(
                fontFamily = PlexSans,
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                lineHeight = 16.sp,
            ),
        listening =
            TextStyle(
                fontFamily = PlexMono,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.2.sp,
                lineHeight = 16.sp,
            ),
    )

val LocalJsosWatchTypography = staticCompositionLocalOf { JsosWatchTypography }
