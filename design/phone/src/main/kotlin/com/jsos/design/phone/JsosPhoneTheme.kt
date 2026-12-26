package com.jsos.design.phone

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.luminance

/** A self-contained theme for previews, embedded screens and existing custom-palette callers. */
@Composable
fun JsosPhoneTheme(
    colors: JsosPhoneColors? = null,
    typography: JsosTypography = JsosPhoneTypography,
    content: @Composable () -> Unit,
) {
    var world by remember { mutableStateOf(PhoneColorWorld.defaultWorld) }
    PhoneThemeContent(colors ?: world.colors, typography, world, { world = it }, content)
}

/** The app owns the persisted selection and passes it through the whole phone UI. */
@Composable
fun JsosPhoneTheme(
    world: PhoneColorWorld,
    onSelectWorld: (PhoneColorWorld) -> Unit,
    content: @Composable () -> Unit,
) {
    PhoneThemeContent(world.colors, JsosPhoneTypography, world, onSelectWorld, content)
}

@Composable
private fun PhoneThemeContent(
    colors: JsosPhoneColors,
    typography: JsosTypography,
    world: PhoneColorWorld,
    onSelectWorld: (PhoneColorWorld) -> Unit,
    content: @Composable () -> Unit,
) {
    val scheme =
        remember(colors) {
            val base = if (colors.card.luminance() < 0.18f) darkColorScheme() else lightColorScheme()
            base.copy(
                primary = colors.accent,
                onPrimary = colors.onAccent,
                primaryContainer = colors.accentSoft,
                onPrimaryContainer = colors.accentInk,
                secondary = colors.accentInk,
                onSecondary = colors.onAccent,
                secondaryContainer = colors.cardAlt,
                onSecondaryContainer = colors.text,
                tertiary = colors.cautionInk,
                onTertiary = colors.onAccent,
                background = colors.screenTop,
                onBackground = colors.text,
                surface = colors.card,
                onSurface = colors.text,
                surfaceVariant = colors.cardAlt,
                onSurfaceVariant = colors.muted,
                surfaceTint = colors.accent,
                surfaceContainerLowest = colors.screenBottom,
                surfaceContainerLow = colors.card,
                surfaceContainer = colors.card,
                surfaceContainerHigh = colors.cardAlt,
                surfaceContainerHighest = colors.cardAlt,
                surfaceBright = colors.cardAlt,
                surfaceDim = colors.cardDark,
                outline = colors.border,
                outlineVariant = colors.borderSubtle,
                scrim = colors.scrim,
                error = colors.error,
                onError = colors.onAccent,
                errorContainer = colors.errorSoft,
                onErrorContainer = colors.errorInk,
            )
        }
    CompositionLocalProvider(
        LocalJsosPhoneColors provides colors,
        LocalJsosPhoneTypography provides typography,
        LocalPhoneWorld provides world,
        LocalSelectPhoneWorld provides onSelectWorld,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography =
                Typography(
                    bodyLarge = typography.body,
                    bodyMedium = typography.body,
                    bodySmall = typography.bodySmall,
                    titleLarge = typography.brand,
                    titleMedium = typography.cardTitle,
                    labelLarge = typography.button,
                ),
        ) {
            CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides colors.text,
                content = content,
            )
        }
    }
}

object JsosPhoneTheme {
    val colors: JsosPhoneColors
        @Composable get() = LocalJsosPhoneColors.current
    val typography: JsosTypography
        @Composable get() = LocalJsosPhoneTypography.current
    val world: PhoneColorWorld
        @Composable get() = LocalPhoneWorld.current
}
