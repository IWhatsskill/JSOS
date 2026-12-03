package com.jsos.design.hud.render

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.jsos.core.hud.document.HudCompanionPhase
import com.jsos.design.hud.JsosHudTheme
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive

/** Hearing rings follow input. The mouth follows the separate, validated playback meter. */
@Composable
internal fun RokidCompanion(
    phase: HudCompanionPhase,
    modifier: Modifier = Modifier,
    microphoneLevel: State<Float>? = null,
    blinkRandom: Random = Random.Default,
    speakerLevel: State<Float>? = null,
) {
    val ink = JsosHudTheme.colors.green
    val listening = phase == HudCompanionPhase.LISTENING
    val speaking = phase == HudCompanionPhase.SPEAKING
    val thinking = phase == HudCompanionPhase.THINKING
    val motion = (rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) > 0f
    val openness = remember { Animatable(1f) }
    LaunchedEffect(motion, blinkRandom) {
        openness.snapTo(1f)
        if (motion) while (isActive) {
            delay(blinkRandom.nextLong(4_500L, 9_501L))
            openness.animateTo(.20f, tween(65, easing = FastOutLinearInEasing))
            delay(35)
            openness.animateTo(1f, tween(110, easing = LinearOutSlowInEasing))
        }
    }

    val amplitude = if (listening && microphoneLevel != null) {
        val smoothed = remember(microphoneLevel) { Animatable(0f) }
        LaunchedEffect(microphoneLevel, motion) {
            snapshotFlow { microphoneLevel.value.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f }
                .collectLatest { target ->
                    if (motion) {
                        val duration = if (target > smoothed.value) 65 else 145
                        smoothed.animateTo(target, tween(duration, easing = LinearOutSlowInEasing))
                    } else smoothed.snapTo(target)
                }
        }
        smoothed
    } else null

    val cycle = if (listening && motion) {
        rememberInfiniteTransition(label = "Companion activity").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(3_200, easing = LinearEasing), RepeatMode.Restart),
            label = "Listening tilt",
        )
    } else null
    val thought = if (thinking && motion) {
        rememberInfiniteTransition(label = "Companion thought").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(740, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "Head tilt",
        )
    } else null

    Box(modifier.drawWithCache {
        // Draw in one coordinate system so fine details, gradients and pen widths scale together.
        val unit = minOf(size.width / 72f, size.height / 48f)
        val left = (size.width - 72f * unit) * .5f
        val top = (size.height - 48f * unit) * .5f
        val shell = Path().apply {
            moveTo(18f, 16f)
            cubicTo(18f, 11f, 17.5f, 4f, 20.4f, 3.1f)
            cubicTo(23.8f, 2.2f, 26.4f, 6.1f, 31.7f, 5.2f)
            cubicTo(44.2f, 2.6f, 53.8f, 9.5f, 54.3f, 21.3f)
            cubicTo(54.9f, 32.8f, 47.1f, 39.9f, 36.1f, 40.1f)
            cubicTo(24.2f, 40.5f, 17.1f, 32.3f, 17.4f, 23f)
            close()
        }
        val shellRim = Brush.linearGradient(
            listOf(ink, ink.copy(alpha = .77f), ink.copy(alpha = .52f)),
            start = Offset(20f, 5f), end = Offset(50f, 39f),
        )
        val shellFill = Brush.linearGradient(
            listOf(ink.copy(alpha = .53f), ink.copy(alpha = .17f), ink.copy(alpha = .43f)),
            start = Offset(28f, 6f), end = Offset(37f, 38f),
        )
        val face = Path().apply {
            moveTo(20.8f, 22.2f)
            cubicTo(20.8f, 17.0f, 24.9f, 15.1f, 30.8f, 15.5f)
            cubicTo(36.8f, 16.3f, 42.8f, 13.5f, 47.8f, 15.5f)
            cubicTo(52f, 17.2f, 52.3f, 23.8f, 49.8f, 28.1f)
            cubicTo(46.1f, 34.0f, 27.1f, 35.1f, 22.6f, 29.2f)
            cubicTo(21.3f, 27.5f, 20.8f, 24.9f, 20.8f, 22.2f)
            close()
        }
        val rim = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val waveStroke = Stroke(width = 1.45f, cap = StrokeCap.Round)
        val cushion = Brush.radialGradient(
            0f to ink.copy(alpha = .72f), .45f to ink.copy(alpha = .35f), 1f to ink.copy(alpha = 0f),
            center = Offset.Zero, radius = 8.5f,
        )
        onDrawBehind {
            if (unit <= 0f) return@onDrawBehind
            val playback = if (speaking) speakerLevel?.value.audibleLevel() else 0f
            val audio = if (listening) amplitude?.value.audibleLevel() else playback
            val waveLevel = sqrt(audio)
            val thoughtPose = thought?.value ?: 0f
            val listenPose = sin((cycle?.value ?: 0f) * 2.0 * PI).toFloat()
            val speakPose = if (motion) sqrt(playback) else 0f
            val lift = -1.45f * listenPose - 3.2f * thoughtPose - 1.65f * speakPose
            val tilt = 2.4f * listenPose - 5f * thoughtPose + 2.5f * speakPose
            withTransform({
                translate(left, top)
                scale(unit, unit, Offset.Zero)
            }) {
                // In the reading card the frame meets the companion here. Preserve black gaps.
                drawRect(Color.Black, Offset(7f, 14f), Size(58f, 17f))
                withTransform({
                    translate(36f, 45f)
                    scale(1f + lift * .045f, .27f, Offset.Zero)
                }) { drawCircle(cushion, 8.5f, Offset.Zero) }
                if (waveLevel > 0f) {
                    for (band in 0..1) {
                        val strength = if (band == 0) waveLevel else ((waveLevel - .28f) / .72f).coerceIn(0f, 1f)
                        if (strength <= 0f) continue
                        val reach = if (motion) strength else .45f
                        val radius = 25.5f + 4.5f * band + 2.5f * reach
                        val halfSweep = 12f + 18f * reach
                        val waveInk = ink.copy(alpha = strength * if (band == 0) 1f else .88f)
                        val origin = Offset(36f - radius, 22f + lift - radius - 4.5f * reach)
                        val bounds = Size(radius * 2f, radius * 2f)
                        drawArc(waveInk, -halfSweep, 2 * halfSweep, false, origin, bounds, style = waveStroke)
                        drawArc(waveInk, 180f - halfSweep, 2 * halfSweep, false, origin, bounds, style = waveStroke)
                    }
                }
                withTransform({
                    translate(0f, lift)
                    if (tilt != 0f) rotate(tilt, Offset(36f, 27f))
                }) {
                    val ear = ink.copy(alpha = .78f)
                    drawRoundRect(ear, Offset(13.4f, 17.6f), Size(5.5f, 10.4f), CornerRadius(2.6f))
                    drawRoundRect(ear, Offset(53f, 17.3f), Size(5.4f, 10.3f), CornerRadius(2.6f))
                    drawPath(shell, Color.Black)
                    drawPath(shell, shellFill)
                    drawPath(shell, shellRim, style = rim)
                    drawPath(face, Color.Black.copy(alpha = .93f))
                    val height = 5.1f * openness.value
                    val inset = (5.1f - height) * .5f
                    val eyes = Size(4f, height)
                    val corner = CornerRadius(1.9f, minOf(1.9f, height * .5f))
                    drawRoundRect(ink, Offset(28.1f, 20.2f + inset), eyes, corner)
                    drawRoundRect(ink, Offset(39.2f, 20.1f + inset), eyes, corner)
                    if (playback > 0f) {
                        val opening = if (motion) playback else .45f
                        val mouthHeight = .85f + 3.8f * opening
                        drawOval(ink, Offset(32.4f, 29.1f - mouthHeight / 2f), Size(7.2f, mouthHeight))
                    }
                }
            }
        }
    })
}

private fun Float?.audibleLevel(): Float = this?.takeIf { it.isFinite() && it > .025f }?.coerceAtMost(1f) ?: 0f
