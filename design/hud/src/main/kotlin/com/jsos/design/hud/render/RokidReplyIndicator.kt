package com.jsos.design.hud.render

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
import com.jsos.design.localization.uiString

internal data class RokidReplyPresentation(val entries: List<HudNode>, val thinking: Boolean)

/** Called on transmitted conversation rows, before adding the local dictation preview. */
internal fun rokidReplyPresentation(
    pulse: Pulse,
    entries: List<HudNode>,
    explicitThinking: Boolean = false,
    awaitingReply: Boolean? = null,
): RokidReplyPresentation {
    if (pulse != Pulse.THINK) return RokidReplyPresentation(entries, false)
    if (awaitingReply != null) return RokidReplyPresentation(entries, awaitingReply)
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
    return entries.filterIndexed { index, entry ->
        index == focus || index > focus && entry is Message &&
            (entry.label == "JSOS" || entry.own && entry.tier == MessageKind.STREAMING)
    }
}

/** Put the wait cue under the question, before any notices appended to the conversation. */
internal fun RokidReplyPresentation.indicatorAfter(show: Boolean): Int? {
    if (!show) return null
    return entries.indexOfLast { it is Message && it.own }
        .takeIf { it >= 0 } ?: entries.lastIndex
}

@Composable
internal fun HudThinkingIndicator() {
    val ink = JsosHudTheme.colors.green
    val reducedMotion = (rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
    val pulse = if (reducedMotion) null else rememberInfiniteTransition(label = "Thinking lamp").animateFloat(
        initialValue = .70f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(740), RepeatMode.Reverse),
        label = "Light",
    )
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
        Canvas(Modifier.size(18.dp).testTag("hud-thinking-bulb")) {
            val scale = size.width / 24f
            scale(scale, scale, Offset.Zero) {
                drawPath(outline, ink.copy(alpha = pulse?.value ?: 1f),
                    style = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        Text(uiString(R.string.hud_render_thinking), color = ink.copy(alpha = .80f), maxLines = 1,
            style = JsosHudTheme.typography.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium))
    }
}
