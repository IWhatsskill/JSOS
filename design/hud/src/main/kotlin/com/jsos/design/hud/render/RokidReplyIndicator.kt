package com.jsos.design.hud.render

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.drawscope.rotate
import com.jsos.core.hud.document.HudWork
import com.jsos.core.hud.document.HudWorkMode
import kotlinx.coroutines.delay
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.core.hud.document.HudNode
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.MessageKind
import com.jsos.core.hud.document.Pulse
import com.jsos.design.hud.JsosHudTheme
import com.jsos.design.hud.R
import com.jsos.design.localization.toolString

internal data class RokidReplyPresentation(val entries: List<HudNode>, val thinking: Boolean)

/** Called on transmitted conversation rows, before adding the local dictation preview. */
internal fun rokidReplyPresentation(
    pulse: Pulse,
    entries: List<HudNode>,
    explicitThinking: Boolean = false,
    awaitingReply: Boolean? = null,
): RokidReplyPresentation {
    if (pulse != Pulse.THINK) return RokidReplyPresentation(entries, false)
    if (awaitingReply != null) {
        val filtered = if (!awaitingReply) entries else entries.filterNot {
            it is Message && !it.own && it.tier == MessageKind.STREAMING && it.thumbnails.isEmpty() &&
                (it.text == "…" || it.text.isBlank())
        }
        return RokidReplyPresentation(filtered, awaitingReply)
    }
    // HudProjection carries an active assistant as STREAMING, for both its wait marker and its first words.
    // Notices and handset dictation previews can follow that row in the same document.
    val streaming = entries.indexOfLast { it is Message && !it.own && it.tier == MessageKind.STREAMING }
    if (streaming >= 0) {
        val message = entries[streaming] as Message
        if (message.thumbnails.isNotEmpty()) return RokidReplyPresentation(entries, false)
        if (message.text == "…" || message.text.isBlank()) {
            return RokidReplyPresentation(entries.filterIndexed { index, _ -> index != streaming }, true)
        }
        // Preserve the actual task description while the gateway runs a tool.
        return RokidReplyPresentation(entries, message.text.startsWith("Working · "))
    }
    // A legacy busy flag still needs a recent unanswered question. An explicit phase identifies
    // the current turn even when its visible question was loaded from the conversation history.
    val lastTurn = entries.filterIsInstance<Message>().lastOrNull { it.label != "JSOS" }
    val unanswered = lastTurn?.own == true && (explicitThinking || lastTurn.tier == MessageKind.RECENT)
    return RokidReplyPresentation(entries, unanswered)
}

/** Keep the newest real answer and any current dictation or app notice out of the historical stack. */
internal fun newestHudReply(entries: List<HudNode>, waiting: Boolean): List<HudNode> {
    val latestAnswer = entries.indexOfLast { entry ->
        entry is Message && !entry.own && entry.label != "JSOS" &&
            (entry.text.isNotBlank() || entry.thumbnails.isNotEmpty()) &&
            !(waiting && entry.tier == MessageKind.STREAMING && entry.text.startsWith("Working · "))
    }
    val latestOwn = entries.indexOfLast { it is Message && it.own }
    val focus = if (latestAnswer < 0 || waiting && latestOwn > latestAnswer) latestOwn else latestAnswer
    val focusedReply = entries.getOrNull(focus) as? Message
    var start = focus
    if (focusedReply?.own == false && focusedReply.tier == MessageKind.RECENT) {
        while (start > 0) {
            val part = entries[start - 1] as? Message ?: break
            if (part.own || part.tier != MessageKind.RECENT || part.label != focusedReply.label) break
            start--
        }
    }
    return entries.filterIndexed { index, entry ->
        index in start..focus || index > focus && entry is Message &&
            (entry.label == "JSOS" || entry.own && entry.tier == MessageKind.STREAMING)
    }
}

/** Put the wait cue under the question, before any notices appended to the conversation. */
internal fun RokidReplyPresentation.indicatorAfter(show: Boolean): Int? {
    if (!show) return null
    return entries.indexOfLast { it is Message && it.own }
        .takeIf { it >= 0 } ?: entries.lastIndex
}

internal val LocalWorkMode = androidx.compose.runtime.compositionLocalOf { HudWorkMode.BRIEF }
internal val LocalWorkCount = androidx.compose.runtime.compositionLocalOf { 0 }
internal val LocalHudWork = androidx.compose.runtime.compositionLocalOf<HudWork?> { null }

internal data class IndicatorFrame(val stage: HudWork, val since: Long) {
    fun delayFor(next: HudWork, now: Long) =
        if (stage == next) 0L else (since + 1_000L - now).coerceIn(0L, 1_000L)

    fun elapsed(now: Long): String {
        val seconds = ((now - since) / 1_000L).coerceAtLeast(0)
        return if (seconds < 10) "" else " " + (seconds / 60) + ":" + (seconds % 60).toString().padStart(2, '0')
    }
}

@Composable
internal fun HudThinkingIndicator() {
    val mode = LocalWorkMode.current
    if (mode == HudWorkMode.OFF) return
    val target = LocalHudWork.current ?: HudWork.THINK
    var frame by remember { mutableStateOf(IndicatorFrame(target, android.os.SystemClock.elapsedRealtime())) }
    LaunchedEffect(target) {
        if (target != frame.stage) {
            delay(frame.delayFor(target, android.os.SystemClock.elapsedRealtime()))
            frame = IndicatorFrame(target, android.os.SystemClock.elapsedRealtime())
        }
    }
    var suffix by remember(frame) { mutableStateOf("") }
    LaunchedEffect(frame, mode) {
        if (mode == HudWorkMode.ICON) return@LaunchedEffect
        delay(10_000L)
        while (true) {
            suffix = frame.elapsed(android.os.SystemClock.elapsedRealtime())
            delay(1_000L)
        }
    }
    val count = LocalWorkCount.current
    val extra = if (mode == HudWorkMode.DETAIL && count > 0) " · ×$count" else ""
    WorkSymbol(frame.stage, extra + suffix, symbolOnly = mode == HudWorkMode.ICON)
}

@Composable
internal fun WorkSymbol(stage: HudWork, suffix: String = "", still: Boolean = false, symbolOnly: Boolean = false) {
    val ink = JsosHudTheme.colors.green
    val reduced = (rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
    val moving = stage in setOf(HudWork.THINK, HudWork.SEARCH, HudWork.WORK)
    val motion = if (!moving || still || reduced) null else rememberInfiniteTransition(label = "Work").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(if (stage == HudWork.WORK) 6500 else 900, easing = androidx.compose.animation.core.LinearEasing),
            if (stage == HudWork.WORK) RepeatMode.Restart else RepeatMode.Reverse,
        ),
        label = "Activity",
    )
    val label = when (stage) {
        HudWork.THINK -> R.string.hud_work_think
        HudWork.SEARCH -> R.string.hud_work_search
        HudWork.READ -> R.string.hud_work_read
        HudWork.WORK -> R.string.hud_work_work
        HudWork.WRITE -> R.string.hud_work_write
        HudWork.WAIT -> R.string.hud_work_wait
    }
    val outline = remember {
        Path().apply {
            moveTo(8.5f, 16.5f)
            lineTo(8.5f, 14.3f)
            cubicTo(8.5f, 13.3f, 5f, 11.6f, 5f, 8.2f)
            cubicTo(5f, 4.4f, 8.1f, 2f, 12f, 2f)
            cubicTo(15.9f, 2f, 19f, 4.4f, 19f, 8.2f)
            cubicTo(19f, 11.6f, 15.5f, 13.3f, 15.5f, 14.3f)
            lineTo(15.5f, 16.5f)
            close()
            moveTo(9f, 19.2f)
            lineTo(15f, 19.2f)
            moveTo(10.5f, 22f)
            lineTo(13.5f, 22f)
        }
    }
    Row(
        Modifier.testTag("rokid-chat-thinking"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Canvas(Modifier.size(18.dp).testTag(if (stage == HudWork.THINK) "hud-thinking-bulb" else "hud-work-" + stage.name)) {
            val m = motion?.value ?: .5f
            val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(x: Float, y: Float, u: Float, v: Float, width: Float = 1.8f) =
                drawLine(ink, Offset(x, y), Offset(u, v), width, StrokeCap.Round)
            scale(size.width / 24f, size.height / 24f, Offset.Zero) {
                when (stage) {
                    HudWork.THINK -> drawPath(outline, ink.copy(alpha = if (motion == null) 1f else .70f + .30f * m), style = stroke)
                    HudWork.SEARCH -> {
                        val x = 9f + 2f * m
                        drawCircle(ink, 6.7f, Offset(x, 9.5f), style = stroke)
                        line(x + 5f, 14.5f, x + 11f, 20.5f, 2.7f)
                    }
                    HudWork.READ -> {
                        drawPath(Path().apply {
                            moveTo(12f, 7f)
                            quadraticTo(7f, 3f, 2f, 5f)
                            lineTo(2f, 18f)
                            quadraticTo(7f, 16f, 12f, 20f)
                            quadraticTo(17f, 16f, 22f, 18f)
                            lineTo(22f, 5f)
                            quadraticTo(17f, 3f, 12f, 7f)
                            close()
                        }, ink, style = stroke)
                        line(12f, 7f, 12f, 20f)
                    }
                    HudWork.WORK -> rotate(m * 360f, Offset(12f, 12f)) {
                        drawCircle(ink, 7.6f, Offset(12f, 12f), style = stroke)
                        drawCircle(ink, 3f, Offset(12f, 12f), style = stroke)
                        repeat(8) { i -> rotate(i * 45f, Offset(12f, 12f)) { line(12f, 2f, 12f, 4f, 3f) } }
                    }
                    HudWork.WRITE -> {
                        drawPath(Path().apply {
                            moveTo(3f, 21f)
                            lineTo(4.5f, 15f)
                            lineTo(17f, 2.5f)
                            lineTo(21.5f, 7f)
                            lineTo(9f, 19.5f)
                            close()
                        }, ink, style = stroke)
                        line(14f, 6f, 18f, 10f)
                        line(13f, 21f, 21f, 21f)
                    }
                    HudWork.WAIT -> {
                        drawPath(Path().apply {
                            moveTo(8f, 20f)
                            lineTo(2.5f, 13f)
                            cubicTo(1f, 10f, 4f, 9f, 7f, 13f)
                            lineTo(7f, 5.5f)
                            cubicTo(7f, 3f, 10f, 3f, 10f, 5.5f)
                            lineTo(10f, 11f)
                            lineTo(10.5f, 3.5f)
                            cubicTo(10.5f, 1f, 14f, 1f, 14f, 4f)
                            lineTo(14f, 11f)
                            lineTo(14.5f, 5f)
                            cubicTo(14.5f, 2.7f, 17.5f, 3f, 17.5f, 5.5f)
                            lineTo(17.5f, 12f)
                            lineTo(18f, 8f)
                            cubicTo(18f, 6f, 21f, 6f, 21f, 8.5f)
                            lineTo(21f, 14f)
                            cubicTo(21f, 21f, 13f, 24f, 8f, 20f)
                        }, ink, style = stroke)
                    }
                }
            }
        }
        if (!symbolOnly) Text(toolString(label) + suffix, color = ink.copy(alpha = .80f), maxLines = 1,
            style = JsosHudTheme.typography.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium))
    }
}
