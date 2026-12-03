package com.jsos.design.watch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme

/** Theme for JSOS Watch on Wear Compose Material3; components read [JsosWatchTheme.colors] and [JsosWatchTheme.typography]. */
@Composable
fun JsosWatchTheme(
    colors: JsosWatchColors = JsosWatchDarkColors,
    typography: WatchTypography = JsosWatchTypography,
    content: @Composable () -> Unit,
) {
    val scheme =
        ColorScheme(
            primary = colors.accent,
            primaryDim = colors.accent,
            primaryContainer = colors.surfaceRaised,
            onPrimary = colors.background,
            onPrimaryContainer = colors.text,
            secondary = colors.ok,
            secondaryDim = colors.ok,
            secondaryContainer = colors.surfaceRaised,
            onSecondary = colors.background,
            onSecondaryContainer = colors.text,
            tertiary = colors.caution,
            tertiaryDim = colors.caution,
            tertiaryContainer = colors.surfaceRaised,
            onTertiary = colors.background,
            onTertiaryContainer = colors.text,
            surfaceContainerLow = colors.background,
            surfaceContainer = colors.surface,
            surfaceContainerHigh = colors.surfaceRaised,
            onSurface = colors.text,
            onSurfaceVariant = colors.muted,
            outline = colors.border,
            outlineVariant = colors.border,
            background = colors.background,
            onBackground = colors.text,
            error = colors.error,
            errorDim = colors.error,
            errorContainer = colors.surfaceRaised,
            onError = colors.background,
            onErrorContainer = colors.text,
        )
    CompositionLocalProvider(
        LocalJsosWatchColors provides colors,
        LocalJsosWatchTypography provides typography,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

object JsosWatchTheme {
    val colors: JsosWatchColors
        @Composable get() = LocalJsosWatchColors.current
    val typography: WatchTypography
        @Composable get() = LocalJsosWatchTypography.current
}
