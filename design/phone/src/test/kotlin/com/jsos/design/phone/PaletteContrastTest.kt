package com.jsos.design.phone

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * Guards docs/design/01_PALETTE.md: text roles reach WCAG AA (4.5:1) on the surfaces they are
 * used on, UI/status colours reach 3:1. Alpha roles are composited over their surface first.
 */
class PaletteContrastTest {
    private val c = JsosPhoneLightColors

    @Test
    fun `Absolutely uses warm charcoal and legible terracotta controls`() {
        val theme = PhoneColorWorld.Absolutely.colors
        org.junit.Assert.assertEquals(Color(0xFF30302E), theme.screenTop)
        org.junit.Assert.assertEquals(Color(0xFFD97757), theme.accent)
        assertContrast("accent text on selection", theme.accentInk, theme.accentSoft, 4.5)
        assertContrast("message on bubble", theme.text, theme.cardDark, 4.5)
        assertContrast("action on composer", theme.accent, theme.cardAlt, 3.0)
        assertContrast("action on screen", theme.accent, theme.screenTop, 3.0)
    }

    @Test
    fun `all phone worlds use readable text controls and status ink`() {
        PhoneColorWorld.entries.forEach { world ->
            val colors = world.colors
            listOf(colors.card, colors.cardAlt, colors.screenTop, colors.screenMid, colors.screenBottom).forEach { surface ->
                assertContrast("${world.label} text", colors.text, surface, 4.5)
                assertContrast("${world.label} subtitle", colors.muted, surface, 4.5)
                assertContrast("${world.label} accent label", colors.accentInk, surface, 4.5)
            }
            assertContrast("${world.label} primary control", colors.onAccent, colors.accent, 4.5)
            assertContrast("${world.label} success text", colors.okInk, colors.okSoft, 4.5)
            assertContrast("${world.label} warning text", colors.warnInk, colors.warnSoft, 4.5)
            assertContrast("${world.label} error text", colors.errorInk, colors.errorSoft, 4.5)
        }
    }

    @Test
    fun `saved worlds round trip and unset or unsupported ids start in Absolutely`() {
        PhoneColorWorld.entries.forEach { world ->
            org.junit.Assert.assertEquals(world, PhoneColorWorld.fromId(world.id))
        }
        org.junit.Assert.assertEquals(PhoneColorWorld.Absolutely, PhoneColorWorld.fromId(null))
        org.junit.Assert.assertEquals(PhoneColorWorld.Absolutely, PhoneColorWorld.fromId("retired"))
    }

    @Test
    fun `body text roles reach AA on their surfaces`() {
        assertContrast("text on card", c.text, c.card, 4.5)
        assertContrast("text on screenTop", c.text, c.screenTop, 4.5)
        assertContrast("text on cardDark", c.text, c.cardDark, 4.5)
        assertContrast("mutedStrong on screenTop", c.mutedStrong, c.screenTop, 4.5)
        assertContrast("muted on card", c.muted, c.card, 4.5)
    }

    @Test
    fun `ink variants are readable as small text on card and screen`() {
        listOf(
            "accentInk" to c.accentInk,
            "okInk" to c.okInk,
            "cautionInk" to c.cautionInk,
            "warnInk" to c.warnInk,
            "errorInk" to c.errorInk,
        ).forEach { (name, color) ->
            assertContrast("$name on card", color, c.card, 4.5)
            assertContrast("$name on screenTop", color, c.screenTop, 4.5)
        }
    }

    @Test
    fun `structure and status colours reach 3 to 1 as ui components on card`() {
        listOf(
            "accent" to c.accent,
            "ok" to c.ok,
            "caution" to c.caution,
            "warn" to c.warn,
            "error" to c.error,
        ).forEach { (name, color) -> assertContrast("$name on card", color, c.card, 3.0) }
        assertContrast("white on accent", Color.White, c.accent, 3.0)
        assertContrast("white on error", Color.White, c.error, 3.0)
    }

    @Test
    fun `ink stays readable on soft fills`() {
        assertContrast("accentInk on accentSoft", c.accentInk, c.accentSoft.over(c.card), 4.5)
        assertContrast("okInk on okSoft", c.okInk, c.okSoft.over(c.card), 4.5)
        assertContrast("warnInk on warnSoft", c.warnInk, c.warnSoft.over(c.card), 4.5)
        assertContrast("errorInk on errorSoft", c.errorInk, c.errorSoft.over(c.card), 4.5)
    }

    private fun assertContrast(
        label: String,
        foreground: Color,
        background: Color,
        minimum: Double,
    ) {
        val ratio = contrastRatio(foreground.over(background), background)
        assertTrue("$label: %.2f:1 is below $minimum:1".format(ratio), ratio >= minimum)
    }
}

/** Source-over compositing of a possibly translucent colour onto an opaque background. */
internal fun Color.over(background: Color): Color =
    Color(
        red = alpha * red + (1 - alpha) * background.red,
        green = alpha * green + (1 - alpha) * background.green,
        blue = alpha * blue + (1 - alpha) * background.blue,
        alpha = 1f,
    )

/** WCAG 2.x relative luminance and contrast ratio for opaque sRGB colours. */
internal fun contrastRatio(
    a: Color,
    b: Color,
): Double {
    fun channel(v: Float): Double = if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)

    fun luminance(color: Color): Double =
        0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    val la = luminance(a)
    val lb = luminance(b)
    val hi = maxOf(la, lb)
    val lo = minOf(la, lb)
    return (hi + 0.05) / (lo + 0.05)
}
