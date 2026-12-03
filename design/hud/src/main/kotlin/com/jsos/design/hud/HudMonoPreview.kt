package com.jsos.design.hud

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas

/**
 * Approximates the waveguide on a colour screen: every pixel becomes the HUD green at its
 * luminance. Use it around previews and screenshot tests so that what we look at is what the
 * wearer gets; a red or cyan accent that sneaks in shows up as nothing but a green of some
 * brightness. The luma weights are the ones JSOS 2.x already uses for glasses photos
 * (0.30 / 0.59 / 0.11); the firmware's exact mapping is not published and is calibrated on the
 * device in the HUD phase.
 */
fun Modifier.hudMonoPreview(green: Color = JsosHudMonoColors.green): Modifier =
    drawWithContent {
        val paint = Paint().apply { colorFilter = ColorFilter.colorMatrix(monoGreenMatrix(green)) }
        drawIntoCanvas { canvas ->
            canvas.saveLayer(Rect(Offset.Zero, size), paint)
            drawContent()
            canvas.restore()
        }
    }

private fun monoGreenMatrix(green: Color): ColorMatrix {
    val r = 0.30f
    val g = 0.59f
    val b = 0.11f
    // Normalise so the base green maps onto itself; brighter inputs clip to full green.
    val gain = 1f / (r * green.red + g * green.green + b * green.blue)
    return ColorMatrix(
        floatArrayOf(
            r * green.red * gain,
            g * green.red * gain,
            b * green.red * gain,
            0f,
            0f,
            r * green.green * gain,
            g * green.green * gain,
            b * green.green * gain,
            0f,
            0f,
            r * green.blue * gain,
            g * green.blue * gain,
            b * green.blue * gain,
            0f,
            0f,
            0f,
            0f,
            0f,
            1f,
            0f,
        ),
    )
}
