package com.jsos.design.hud.render

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.core.hud.document.HudNode
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.HudCompanionPhase
import com.jsos.design.hud.HudLine
import com.jsos.design.hud.JsosHudTheme
import com.jsos.design.hud.components.HudMessagePhotos
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.exp

enum class ChatPanelSize(val label: String) { SMALL("Klein"), STANDARD("Standard"), LARGE("Groß") }

enum class ChatHeightMode { CHAT, FOCUSED, EDITING }

/** One bounded conversation. Framed and open chat share the same reading area. */
@Composable
internal fun RokidChatConversation(
    modifier: Modifier,
    entries: List<HudNode>,
    scroll: HudConversationScroll,
    companion: HudCompanionPhase,
    panelSize: ChatPanelSize,
    showOutline: Boolean,
    indicatorAfter: Int?,
    companionBadge: @Composable (Modifier) -> Unit,
) {
    var viewport by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val ink = JsosHudTheme.colors.green
    val messages = entries.filterIsInstance<Message>()
    val firstSpeaker = messages.firstOrNull { !it.own && it.label.isNotBlank() }?.label
    val showNames = messages.any { !it.own && it.label.isNotBlank() && it.label != firstSpeaker }
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        // The display and its controls set the frame, never the number of messages or the length of a draft.
        val head = minOf(maxWidth * .063f, 30.dp, maxHeight * .18f)
        val badgeHeight = head * 1.16f
        val available = (maxHeight - badgeHeight / 2f).coerceAtLeast(0.dp)
        val standard = minOf(maxWidth * .50f, available)
        val maxCard = when (panelSize) {
            ChatPanelSize.SMALL -> standard * .72f
            ChatPanelSize.STANDARD -> standard
            ChatPanelSize.LARGE -> available
        }
        val shape = RoundedCornerShape(minOf(12.dp, maxWidth * .025f))
        val outline = if (showOutline) Modifier.border(HudLine.hairline, JsosHudTheme.colors.lineStrong, shape) else Modifier
        val topInset = minOf(18.dp, maxCard * .12f)
        // The listening hint has its own permanent space. Only the transcript scrolls.
        val bottomInset = minOf(badgeHeight / 2f + 22.dp, maxCard * .39f)
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier.fillMaxWidth().padding(bottom = badgeHeight / 2f)
                    .height(maxCard)
                    .testTag("rokid-chat-frame")
                    .clip(shape).background(Color.Black).then(outline)
            ) {
                FollowNewest(
                    Modifier.fillMaxWidth().padding(
                        start = 16.dp, end = 16.dp,
                        top = topInset, bottom = bottomInset,
                    ).testTag("rokid-chat-transcript").onPlaced { viewport = it },
                    scroll,
                    entries,
                    smoothStreaming = true,
                ) {
                    if (indicatorAfter == -1) HudThinkingIndicator()
                    entries.forEachIndexed { index, entry ->
                        if (entry is Message) {
                            RokidChatMessage(entry, showNames, index == entries.lastIndex, scroll.state) { viewport }
                        } else {
                            HudNodeView(entry)
                        }
                        if (index == indicatorAfter) HudThinkingIndicator()
                    }
                }
                if (!showOutline) {
                    ChatScrollThumb(
                        scroll,
                        Modifier.align(Alignment.TopEnd).padding(top = topInset, end = 4.dp, bottom = bottomInset),
                    )
                }
                val hint = Modifier.align(Alignment.BottomCenter).padding(bottom = badgeHeight / 2f + 2.dp)
                if (companion == HudCompanionPhase.LISTENING) {
                    Text(
                        text = "Hi, ich höre zu",
                        modifier = hint,
                        style = JsosHudTheme.typography.meta.copy(fontFamily = FontFamily.SansSerif, fontSize = 14.sp),
                        color = ink,
                        maxLines = 1,
                    )
                }
            }
            companionBadge(
                Modifier.align(Alignment.BottomCenter)
                    .size(width = head * 1.74f, height = badgeHeight)
                    .testTag("rokid-chat-badge"),
            )
        }
    }
}

@Composable
private fun ChatScrollThumb(scroll: HudConversationScroll, modifier: Modifier) {
    var visibleAfterScroll by remember(scroll) { mutableStateOf(false) }
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.ringMoving }.collectLatest { moving ->
            if (moving) {
                visibleAfterScroll = true
            } else if (visibleAfterScroll) {
                delay(650L)
                visibleAfterScroll = false
            }
        }
    }

    val state = scroll.state
    if ((!scroll.ringMoving && !visibleAfterScroll) || state.maxValue !in 1 until Int.MAX_VALUE || state.viewportSize <= 0) return
    val ink = JsosHudTheme.colors.lineStrong
    Canvas(modifier.fillMaxHeight().width(2.dp).testTag("rokid-chat-scrollbar")) {
        val overflow = state.maxValue.toFloat()
        if (overflow <= 0f || size.height <= 0f) return@Canvas
        val visible = state.viewportSize.toFloat()
        val length = (size.height * visible / (visible + overflow)).coerceAtLeast(minOf(18.dp.toPx(), size.height))
        val offset = (size.height - length) * (state.value / overflow).coerceIn(0f, 1f)
        drawRoundRect(ink, Offset(0f, offset), Size(size.width, length), CornerRadius(size.width / 2f))
    }
}

@Composable
private fun RokidChatMessage(
    message: Message,
    showNames: Boolean,
    last: Boolean,
    scroll: ScrollState,
    viewport: () -> LayoutCoordinates?,
) {
    val colors = JsosHudTheme.colors
    val typography = JsosHudTheme.typography
    val body = typography.body
    val size = body.fontSize * (if (message.own) 14f / 12f else 16f / 12f)
    val below = if (last) 0.dp else if (message.own) 6.dp else 15.dp
    Column(Modifier.fillMaxWidth().padding(bottom = below)) {
        HudMessagePhotos(rememberThumbnails(message.thumbnails), incoming = !message.own)
        if (showNames && !message.own && message.label.isNotBlank()) {
            RokidTranscriptText(
                text = message.label,
                style = body.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium),
                color = colors.inkPrimary,
                scroll = scroll,
                viewport = viewport,
            )
        }
        val paragraphs = remember(message.text) { ParagraphBreak.split(message.text).filter(String::isNotBlank) }
        val textStyle = body.copy(
            fontFamily = FontFamily.SansSerif,
            fontSize = size * typography.transcriptScale,
            lineHeight = size * 1.4f,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Left,
        )
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            paragraphs.forEach { paragraph ->
                RokidTranscriptText(
                    text = paragraph, modifier = Modifier.fillMaxWidth(), style = textStyle,
                    color = if (message.own) colors.inkPrimary else colors.ink, scroll = scroll, viewport = viewport,
                )
            }
        }
    }
}

private val ParagraphBreak = Regex("""\n(?:[ \t]*\n)+""")

/** Only complete text rows survive either viewport edge as the wearer scrolls or resizes. */
@Composable
private fun RokidTranscriptText(
    text: String,
    style: TextStyle,
    color: Color,
    scroll: ScrollState,
    viewport: () -> LayoutCoordinates?,
    modifier: Modifier = Modifier,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Text(
        text = text,
        style = style,
        color = color,
        onTextLayout = { layout = it },
        modifier = modifier.onPlaced { coordinates = it }.drawWithContent {
            val lines = layout
            val frame = viewport()
            val here = coordinates
            if (lines == null || frame?.isAttached != true || here?.isAttached != true) {
                drawContent()
                return@drawWithContent
            }
            // Read the offset in the draw phase; scrolling can move a row without remeasuring its text.
            scroll.value
            val top = here.localPositionOf(frame, Offset.Zero).y
            val bottom = top + frame.size.height
            val first = lines.getLineForVerticalPosition(top)
            val last = lines.getLineForVerticalPosition(bottom)
            val keepTop = if (top > lines.getLineTop(first) && top < lines.getLineBottom(first)) lines.getLineBottom(first) else 0f
            val keepBottom = if (bottom > lines.getLineTop(last) && bottom < lines.getLineBottom(last)) lines.getLineTop(last) else size.height
            if (keepTop < keepBottom) clipRect(top = keepTop, bottom = keepBottom) { this@drawWithContent.drawContent() }
        },
    )
}

/** Only growth of the same streaming answer glides. A new document still opens at once. */
internal suspend fun followRokidTail(scroll: HudConversationScroll, isGrowth: () -> Boolean): Unit = coroutineScope {
    var lastMax: Int? = null
    var lastViewport = 0
    var anchoredShift = 0
    var glide: Job? = null
    snapshotFlow { scroll.state.maxValue to scroll.ringMoving }.collectLatest { (max, ringMoving) ->
        if (max == Int.MAX_VALUE) return@collectLatest // Not measured yet.
        val before = lastMax
        val resized = lastViewport != scroll.viewport
        lastMax = max
        lastViewport = scroll.viewport
        if (scroll.prepended) {
            if (!scroll.following && before != null) anchoredShift += max - before
            scroll.prepended = false
        }
        if (ringMoving || !scroll.following) {
            glide?.cancel()
            if (!ringMoving && anchoredShift != 0) {
                val shift = anchoredShift
                anchoredShift = 0
                scroll.state.scrollTo(scroll.state.value + shift)
            }
            return@collectLatest
        }
        anchoredShift = 0
        val distance = max - scroll.state.value
        val smallAppend = before != null && !resized && max > before && isGrowth() && distance in 1..(scroll.viewport / 2)
        if (!smallAppend) {
            glide?.cancel()
            if (distance != 0) scroll.state.scrollTo(max)
        } else if (glide?.isActive != true) {
            // Keep one frame loop; faster deltas update its target without restarting its clock.
            glide = launch { scroll.glideToTail() }
        }
    }
}

private suspend fun HudConversationScroll.glideToTail() {
    var previous = withFrameNanos { it }
    while (following && !ringMoving) {
        val now = withFrameNanos { it }
        if (!following || ringMoving) return
        val max = state.maxValue
        val remaining = max - state.value
        if (remaining <= 0 || max == Int.MAX_VALUE) return
        if (remaining > viewport / 2) {
            state.scrollTo(max)
            return
        }
        // JSOS tuning: frame-rate independent short easing, not a measured vendor constant.
        val fraction = (1.0 - exp(-(now - previous) / 46_000_000.0)).toFloat()
        previous = now
        val pixels = (remaining * fraction).coerceIn(1f, remaining.toFloat())
        state.scrollBy(pixels)
    }
}
