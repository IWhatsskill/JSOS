package com.jsos.design.hud.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform

/** Rounded robot mittens share the shell's green shading and short, articulated wrists. */
internal class RokidCompanionHands(ink: Color) {
    private val openPalm = Path().apply {
        moveTo(-4.4f, 4.1f)
        cubicTo(-6.1f, 2.4f, -6.5f, .4f, -5.7f, -.7f)
        cubicTo(-5.1f, -1.6f, -4.1f, -1.6f, -3.2f, -.6f)
        cubicTo(-4.2f, -2.7f, -3.5f, -4.8f, -2.1f, -4.7f)
        cubicTo(-1.3f, -4.7f, -.6f, -4.1f, -.3f, -3.2f)
        cubicTo(-.5f, -4.8f, .4f, -5.7f, 1.5f, -5.6f)
        cubicTo(2.5f, -5.5f, 3f, -4.6f, 3f, -3.6f)
        cubicTo(3.4f, -4.6f, 4.9f, -4.8f, 5.6f, -3.7f)
        cubicTo(7.2f, -.8f, 6.4f, 2.7f, 4.4f, 4.5f)
        cubicTo(2.1f, 6.6f, -1.8f, 6.4f, -4.4f, 4.1f)
        close()
    }
    private val palmSeam = Path().apply {
        moveTo(-1.8f, 1.2f)
        quadraticTo(.6f, -.3f, 3.1f, 0f)
        moveTo(-.2f, -2.7f)
        quadraticTo(.2f, -1.9f, .1f, -1.4f)
        moveTo(2.8f, -2.5f)
        quadraticTo(3f, -1.7f, 2.7f, -1f)
    }
    private val rim = Stroke(1.15f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val seam = Stroke(.67f, cap = StrokeCap.Round)
    private val fill = Brush.linearGradient(
        listOf(ink.copy(alpha = .58f), ink.copy(alpha = .24f), ink.copy(alpha = .45f)),
        start = Offset(-4f, -5f),
        end = Offset(4f, 5f),
    )

    fun draw(scope: DrawScope, ink: Color, listening: Float, speaking: Float) = with(scope) {
        glove(openPalm, palmSeam, ink, listening, Offset(60f, 36f), Offset(52f, 31f), 12f)
        glove(openPalm, palmSeam, ink, speaking, Offset(12f, 36f), Offset(20f, 31f), -18f, mirror = true)
    }

    private fun DrawScope.glove(
        shape: Path,
        crease: Path,
        ink: Color,
        amount: Float,
        anchor: Offset,
        wrist: Offset,
        angle: Float,
        mirror: Boolean = false,
    ) {
        if (amount <= .01f) return
        val center = anchor + Offset(0f, 3f * (1f - amount))
        val cuff = center + Offset(if (mirror) 3.2f else -3.2f, 2.6f)
        drawLine(ink.copy(alpha = .46f * amount), wrist, cuff, strokeWidth = 2.5f, cap = StrokeCap.Round)
        withTransform({
            translate(center.x, center.y)
            rotate(angle * amount, Offset.Zero)
            if (mirror) scale(-1f, 1f, Offset.Zero)
        }) {
            drawPath(shape, Color.Black.copy(alpha = .90f * amount))
            drawPath(shape, fill, alpha = amount)
            drawPath(shape, ink.copy(alpha = .88f * amount), style = rim)
            drawPath(crease, ink.copy(alpha = .45f * amount), style = seam)
        }
    }
}
