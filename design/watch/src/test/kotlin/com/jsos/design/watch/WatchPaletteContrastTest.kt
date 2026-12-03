package com.jsos.design.watch

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Guards the Watch half of docs/design/01_PALETTE.md: everything readable on surface and black. */
class WatchPaletteContrastTest {
    private val c = JsosWatchDarkColors

    @Test
    fun `text roles reach AA on surface and background`() {
        listOf("text" to c.text, "muted" to c.muted).forEach { (name, color) ->
            assertContrast("$name on surface", color, c.surface, 4.5)
            assertContrast("$name on background", color, c.background, 4.5)
        }
    }

    @Test
    fun `status and accent colours read as small text on surface`() {
        listOf(
            "accent" to c.accent,
            "ok" to c.ok,
            "caution" to c.caution,
            "warn" to c.warn,
            "error" to c.error,
        ).forEach { (name, color) -> assertContrast("$name on surface", color, c.surface, 4.5) }
    }

    @Test
    fun `background text on filled accent and status chips`() {
        listOf("accent" to c.accent, "ok" to c.ok, "caution" to c.caution).forEach { (name, color) ->
            assertContrast("background on $name", c.background, color, 4.5)
        }
    }

    private fun assertContrast(
        label: String,
        foreground: Color,
        background: Color,
        minimum: Double,
    ) {
        val ratio = contrastRatio(foreground, background)
        assertTrue("$label: %.2f:1 is below $minimum:1".format(ratio), ratio >= minimum)
    }
}

private fun contrastRatio(
    a: Color,
    b: Color,
): Double {
    fun channel(v: Float): Double = if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)

    fun luminance(color: Color): Double =
        0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    val la = luminance(a)
    val lb = luminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}
