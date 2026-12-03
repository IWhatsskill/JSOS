package com.jsos.design.hud

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

val LocalJsosHudColors = staticCompositionLocalOf { JsosHudMonoColors }

/**
 * HUD theme: black floor, one green, JetBrains Mono. Material3 is only a substrate; every slot
 * maps onto the luminance ladder, including `error`, because the display cannot show red.
 */
@Composable
fun JsosHudTheme(
    colors: JsosHudColors = JsosHudMonoColors,
    typography: HudTypography = JsosHudTypography,
    content: @Composable () -> Unit,
) {
    val scheme =
        darkColorScheme(
            primary = colors.ink,
            onPrimary = colors.background,
            secondary = colors.inkPrimary,
            onSecondary = colors.background,
            tertiary = colors.inkSecondary,
            onTertiary = colors.background,
            background = colors.background,
            onBackground = colors.inkPrimary,
            surface = colors.background,
            onSurface = colors.inkPrimary,
            surfaceVariant = colors.background,
            onSurfaceVariant = colors.inkSecondary,
            outline = colors.lineDefault,
            outlineVariant = colors.lineMuted,
            error = colors.ink,
            onError = colors.background,
        )
    CompositionLocalProvider(
        LocalJsosHudColors provides colors,
        LocalJsosHudTypography provides typography,
    ) {
        MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
    }
}

object JsosHudTheme {
    val colors: JsosHudColors
        @Composable get() = LocalJsosHudColors.current
    val typography: HudTypography
        @Composable get() = LocalJsosHudTypography.current
}
