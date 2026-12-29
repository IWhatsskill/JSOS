package com.jsos.design.hud.render

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.jsos.core.hud.document.Emphasis
import com.jsos.core.hud.document.HudCompanionPhase
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudNode
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.MessageKind
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.hud.document.StatusItem
import com.jsos.core.hud.document.StatusStrip
import com.jsos.core.hud.document.TextBlock
import com.jsos.core.hud.document.Tone
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.hud.document.ViewPosition
import com.jsos.core.hud.document.card
import com.jsos.core.hud.document.handoffPanel
import com.jsos.core.hud.document.isPinnableChat
import com.jsos.core.hud.document.ViewSize
import com.jsos.design.hud.HudFit
import com.jsos.design.hud.HudLine
import com.jsos.design.hud.HudRadius
import com.jsos.design.hud.HudTextSize
import com.jsos.design.hud.JsosHudTheme
import com.jsos.design.hud.JsosHudTypography
import com.jsos.design.hud.R
import com.jsos.design.hud.components.HudListPanel
import com.jsos.design.hud.components.HudMenuBar
import com.jsos.design.hud.components.HudMessage
import com.jsos.design.hud.components.HudPanel
import com.jsos.design.hud.components.HudPosition
import com.jsos.design.hud.components.HudQuestionPanel
import com.jsos.design.hud.components.HudScaffold
import com.jsos.design.hud.components.HudStagingBox
import com.jsos.design.hud.components.HudTopStrip
import com.jsos.design.hud.scaledTo
import com.jsos.design.hud.screens.HudListRow
import com.jsos.design.hud.screens.HudMenuItem
import com.jsos.design.hud.screens.HudMessageKind
import com.jsos.design.hud.screens.HudMessageState
import com.jsos.design.hud.screens.PulseState
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.uiString

/** On a free Rokid chat card, tapping the latest reply can pin the display. */
fun HudDocument.offersChatPin(): Boolean = isPinnableChat()

/**
 * Renders a Core-authored [HudDocument] with the HUD components. This is the seam that makes
 * the glasses a renderer: Core describes panels, text and status, the HUD draws them in one
 * green. Tones never become hue - they become luminance, line style and a mark.
 */
@Composable
fun HudDocumentView(
    document: HudDocument,
    scroll: HudConversationScroll = remember { HudConversationScroll() },
    chatPinned: Boolean? = false,
    chatPanelSize: ChatPanelSize = ChatPanelSize.STANDARD,
    chatHeightMode: ChatHeightMode? = null,
    microphoneLevel: State<Float>? = null,
    speakerLevel: State<Float>? = null,
    appNotice: (@Composable () -> Unit)? = null,
) {
    CompositionLocalProvider(
        LocalHudWork provides document.view.work,
        LocalWorkMode provides document.view.workMode,
        LocalWorkCount provides document.view.workCount,
    ) {
        HudDocumentContents(document, scroll, chatPinned, chatPanelSize, chatHeightMode, microphoneLevel, speakerLevel, appNotice)
    }
}

@Composable
private fun HudDocumentContents(
    document: HudDocument,
    scroll: HudConversationScroll,
    chatPinned: Boolean?,
    chatPanelSize: ChatPanelSize,
    chatHeightMode: ChatHeightMode?,
    microphoneLevel: State<Float>?,
    speakerLevel: State<Float>?,
    appNotice: (@Composable () -> Unit)?,
) {
    val root = document.root
    if (root !is Panel || root.outlined) {
        Column(Modifier.fillMaxSize()) {
            HudHeader(document.view.navigation, appNotice, Modifier.padding(bottom = HudChatGap), routeActive = document.view.hasActiveNavigation)
            HudNodeView(root)
        }
        return
    }
    val rokidMenu = document.view.menuStyle == HudMenuStyles.ROKID
    val launcher = root.children.singleOrNull() as? MenuBar
    if (rokidMenu && launcher?.launcher == true) {
        RokidLauncher(launcher, document.view, appNotice)
        return
    }
    // A list stands alone in the middle of the display, like the 2.x overlays.
    root.children.filterIsInstance<ListPanel>().singleOrNull()?.let { list ->
        if (list.usesRokidListStyle(document.view)) {
            val alignment = when (document.view.position) {
                ViewPosition.FULL -> Alignment.TopCenter
                ViewPosition.MID -> Alignment.Center
                ViewPosition.BOTTOM -> Alignment.BottomCenter
            }
            Column(Modifier.fillMaxSize().padding(bottom = hudStatusLift(ViewPosition.FULL))) {
                HudHeader(document.view.navigation, appNotice, routeActive = document.view.hasActiveNavigation)
                Box(
                    Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = alignment,
                ) {
                    RokidListPanel(list)
                }
                RokidStatusBar(document.view)
            }
            return
        }
        Column(Modifier.fillMaxSize()) {
            if (document.card == null) HudHeader(document.view.navigation, appNotice, routeActive = document.view.hasActiveNavigation)
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                key(if (list.question) document.view.windowId else 0L) { HudNodeView(list) }
            }
            if (document.view.weatherEnabled || document.view.weather != null || document.view.measurement != null) RokidStatusBar(document.view)
        }
        return
    }
    // As in 2.x: strip at the top, the input row and the menu at the bottom, the conversation in
    // between, showing its end when it is taller than the room.
    val top = root.children.takeWhile { it is TopStrip }
    val bottom = root.children.drop(top.size).takeLastWhile { it is StagedInput || it is MenuBar }
    val middle = root.children.subList(top.size, root.children.size - bottom.size)
    val layout = HudLayouts.normalize(document.view.layout)
    val status = top.firstOrNull() as? TopStrip
    val phase = document.view.companion
    val explicitThinking = phase == HudCompanionPhase.THINKING
    val reply = rokidReplyPresentation(
        if (explicitThinking) Pulse.THINK else status?.pulse ?: Pulse.READY,
        middle,
        explicitThinking,
        awaitingReply = document.view.awaitingReply,
    )
    val showThinking = reply.thinking && document.view.workMode != com.jsos.core.hud.document.HudWorkMode.OFF &&
        phase != HudCompanionPhase.LISTENING && phase != HudCompanionPhase.SPEAKING
    val indicatorAfter = reply.indicatorAfter(showThinking)
    if (HudLayouts.isRokidConversation(layout) && status != null) {
        val heightEnabled = document.view.chatHeightControl
        val frameSize = if (heightEnabled) chatPanelSize else ChatPanelSize.STANDARD
        val input = bottom.filterIsInstance<StagedInput>().firstOrNull()
        val menus = bottom.filterIsInstance<MenuBar>()
        val chatTools = document.view.chatTools
        val activeChatTools = chatTools?.let { template -> menus.singleOrNull { it.items == template.items } }
        // The draft is a visual row for this document, never a stored chat message.
        val phoneSpeech = middle.lastOrNull() as? Message
        val companion = when {
            explicitThinking && !reply.thinking -> HudCompanionPhase.IDLE
            phase != null -> phase
            status.pulse == Pulse.HEAR || status.pulse == Pulse.LISTEN || input?.listening == true ||
                (status.pulse == Pulse.READY && phoneSpeech?.own == true && phoneSpeech.tier == MessageKind.STREAMING) ||
                (document.view.microphoneTurn > 0L && microphoneLevel != null) -> HudCompanionPhase.LISTENING
            reply.thinking -> HudCompanionPhase.THINKING
            else -> HudCompanionPhase.IDLE
        }
        val inputLevel = rememberUpdatedState(microphoneLevel.takeIf {
            document.view.microphoneTurn > 0L && document.view.speakerTurn == 0L
        })
        val outputLevel = rememberUpdatedState(speakerLevel.takeIf {
            document.view.speakerTurn > 0L && document.view.microphoneTurn == 0L
        })
        // Reparent the existing face rather than restarting its turn or blink on a view switch.
        val companionBadge = remember {
            movableContentOf<Modifier, HudCompanionPhase, Boolean> { badge, mood, expanded ->
                RokidCompanion(mood, badge, inputLevel.value, speakerLevel = outputLevel.value, expanded = expanded)
            }
        }
        if (document.view.voiceOnly) {
            RokidVoiceView(
                companion = { badge -> companionBadge(badge, companion, true) },
                controls = {
                    input?.takeIf { it.selected >= 0 || (it.canSend && !it.listening) }?.let {
                        HudNodeView(it, showStagedTranscript = true, rokidMenu = rokidMenu)
                    }
                    activeChatTools?.let {
                        HudNodeView(it, rokidMenu = rokidMenu, segmented = document.view.segmentedLauncher)
                    }
                },
            )
            return
        }
        val focused = document.view.focusLatestReply && !scroll.historyOpen
        val visibleReply = if (focused) reply.copy(entries = newestHudReply(reply.entries, reply.thinking)) else reply
        val entries = if (input != null && (input.text.isNotEmpty() || input.listening)) {
            val text = if (input.listening) input.text + "\u2588" else input.text
            visibleReply.entries + Message(label = "", text = text, own = true)
        } else visibleReply.entries
        Layout(
            modifier = Modifier.fillMaxSize().clipToBounds(),
            content = {
                HudHeader(document.view.navigation, appNotice, chat = document.view.chatHeader, routeActive = document.view.hasActiveNavigation)
                // Keep the transcript inside the area between the route and the controls.
                Box(Modifier.fillMaxWidth().clipToBounds(), contentAlignment = Alignment.TopCenter) {
                    RokidChatConversation(
                        modifier = Modifier.fillMaxWidth(),
                        entries = entries,
                        scroll = scroll,
                        companion = companion,
                        panelSize = frameSize,
                        showOutline = layout == HudLayouts.ROKID_CHAT,
                        indicatorAfter = visibleReply.indicatorAfter(showThinking),
                        companionBadge = { badge -> companionBadge(badge, companion, false) },
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (bottom.isEmpty() || input != null || activeChatTools != null) {
                        // Idle and focused controls share their slot, so the card and status stay put.
                        val slotHeight = if (chatTools == null) 47.dp else 48.dp
                        Box(Modifier.fillMaxWidth().height(slotHeight).testTag("rokid-chat-control-slot"), contentAlignment = Alignment.Center) {
                            when {
                                input != null -> HudNodeView(input, showStagedTranscript = false, rokidMenu = rokidMenu)
                                activeChatTools != null -> Box(Modifier.offset(y = -10.dp).testTag("rokid-chat-tools")) {
                                    HudNodeView(activeChatTools, rokidMenu = rokidMenu, segmented = document.view.segmentedLauncher)
                                }
                                heightEnabled && chatHeightMode != null && chatHeightMode != ChatHeightMode.CHAT -> {
                                    val pinHint = chatPinned?.takeIf { document.offersChatPin() && scroll.atEnd }
                                        ?.let { if (it) uiString(R.string.hud_render_unpin) else uiString(R.string.hud_render_pin) }
                                    RokidGestureHints(pinHint, Modifier.align(Alignment.TopCenter).padding(top = 3.dp),
                                        frameSize, chatHeightMode)
                                }
                                else -> Unit
                            }
                        }
                    }
                    menus.filter { it !== activeChatTools || input != null }.forEach { menu ->
                        // Lift the menu without changing the measured footer or its status row.
                        Box(Modifier.offset(y = -10.dp)) {
                            HudNodeView(menu, rokidMenu = rokidMenu, segmented = document.view.segmentedLauncher)
                        }
                    }
                    RokidStatusBar(document.view) {
                        val notice = if (LocalHudWoke.current) LocalHudWakeLabel.current else null
                        val label = notice ?: if (status.pulse == Pulse.ERROR) uiString(R.string.hud_render_offline) else null
                        if (!label.isNullOrBlank()) {
                            Text(label, Modifier.widthIn(max = 160.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = JsosHudTheme.colors.green, style = JsosHudTheme.typography.meta)
                        }
                    }
                }
            },
        ) { children, viewport ->
            val loose = viewport.copy(minWidth = 0, minHeight = 0)
            val header = children[0].measure(loose)
            val controls = children[2].measure(loose)
            val gap = HudChatGap.roundToPx()
            // Reserve the status and photo/action row even before dictation starts. A full
            // two-row menu may need extra room; measure it instead of covering its controls.
            val expanded = frameSize == ChatPanelSize.LARGE
            val footerSpace = if (expanded) controls.height else maxOf(80.dp.roundToPx(), controls.height)
            val lowerGap = if (expanded) gap / 2 else gap
            val statusLift = hudStatusLift(ViewPosition.FULL).roundToPx()
            // Reserve the space used by the raised controls before measuring the chat.
            val chatSpace = (viewport.maxHeight - header.height - footerSpace - statusLift).coerceAtLeast(0)
            val card = children[1].measure(loose.copy(maxHeight = (chatSpace - gap - lowerGap).coerceAtLeast(0)))
            layout(viewport.maxWidth, viewport.maxHeight) {
                val free = (chatSpace - card.height).coerceAtLeast(0)
                val headerInset = minOf(gap, if (expanded) free else free / 2)
                val controlInset = minOf(7.dp.roundToPx(), footerSpace - controls.height, headerInset)
                val first = headerInset + controlInset
                val last = (free - lowerGap).coerceAtLeast(first)
                val inset = when (document.view.position) {
                    ViewPosition.FULL -> first
                    ViewPosition.MID -> first + (last - first) / 2
                    ViewPosition.BOTTOM -> last
                }
                card.placeRelative(0, header.height + inset)
                header.placeRelative(0, 0)
                controls.placeRelative(0, viewport.maxHeight - controls.height - statusLift)
            }
        }
        return
    }
    val hasStatusFooter = document.view.weatherEnabled || document.view.weather != null || document.view.measurement != null
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.5.dp)) {
        HudHeader(document.view.navigation, appNotice, Modifier.padding(bottom = HudChatGap - 4.5.dp), routeActive = document.view.hasActiveNavigation)
        top.forEach { HudNodeView(it, headerCharge = !hasStatusFooter) }
        val transcript = Modifier.weight(1f).clipToBounds()
        if (layout == HudLayouts.CLASSIC || top.isEmpty() || reply.entries.none { it is Message }) {
            FollowNewest(transcript, scroll, reply.entries) {
                if (indicatorAfter == -1) HudThinkingIndicator()
                reply.entries.forEachIndexed { index, entry ->
                    HudNodeView(entry)
                    if (index == indicatorAfter) HudThinkingIndicator()
                }
            }
        } else {
            StyledConversation(transcript, layout, reply.entries, scroll, indicatorAfter)
        }
        bottom.forEach { HudNodeView(it, rokidMenu = rokidMenu, segmented = document.view.segmentedLauncher) }
        if (hasStatusFooter) RokidStatusBar(document.view)
    }
}

/**
 * The conversation between strip and bottom rows, scrolled by the wearer ([HudConversationScroll]).
 * While it follows, it shows its end, so the newest entry stays in view (2.x scrolls the HUD to
 * the end the same way); older entries put in front keep the text being read where it is.
 */
@Composable
internal fun FollowNewest(
    modifier: Modifier,
    scroll: HudConversationScroll,
    entries: List<HudNode>,
    smoothStreaming: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val ends = entries.firstOrNull() to entries.lastOrNull()
    val previous = remember(scroll, scroll.pageChange) { mutableStateOf(ends) }
    val lastCount = remember(scroll, scroll.pageChange) { mutableStateOf(entries.size) }
    val growth = if (smoothStreaming) remember(scroll) { mutableStateOf(false) } else null
    SideEffect {
        val (first, last) = previous.value
        if (first != null && ends.second == last && (ends.first != first || entries.size > lastCount.value)) {
            scroll.prepended = true
        }
        lastCount.value = entries.size
        if (growth != null && ends.second != last) {
            val next = ends.second
            growth.value = last is Message && next is Message && !next.own && !last.own &&
                last.label == next.label &&
                (last.tier == MessageKind.STREAMING || next.tier == MessageKind.STREAMING) &&
                next.text.startsWith(last.text)
        }
        previous.value = ends
    }
    LaunchedEffect(scroll, smoothStreaming, scroll.pageChange) {
        if (scroll.startAtTop) scroll.state.scrollTo(0)
        if (growth != null) {
            followRokidTail(scroll) { growth.value }
            return@LaunchedEffect
        }
        var lastMax = scroll.state.maxValue
        snapshotFlow { scroll.state.maxValue }.collect { max ->
            when {
                scroll.following -> scroll.state.scrollTo(max)
                scroll.prepended -> scroll.state.scrollTo(scroll.state.value + max - lastMax)
            }
            scroll.prepended = false
            lastMax = max
        }
    }
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clipToBounds()
                .onSizeChanged { scroll.viewport = it.height }
                .verticalScroll(scroll.state, enabled = false),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        content = content,
    )
}

/** Base64 JPEG previews to bitmaps, once per preview. */
@Composable
internal fun rememberThumbnails(encoded: List<String>): List<ImageBitmap> =
    remember(encoded) {
        encoded.mapNotNull { text ->
            runCatching {
                val bytes = Base64.decode(text, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }

/**
 * The whole glasses screen for a document: theme at the wearer's reading size, the part of the
 * display they chose, the document inside. What the HUD app sets as its content.
 */
@Composable
fun HudDocumentScreen(
    document: HudDocument,
    guide: Boolean = false,
    scroll: HudConversationScroll = remember { HudConversationScroll() },
    battery: Int? = null,
    woke: Boolean = false,
    wakeLabel: String? = null,
    chatPinned: Boolean? = false,
    batteryMark: HudBatteryMark = HudBatteryMark.NONE,
    chatPanelSize: ChatPanelSize = ChatPanelSize.STANDARD,
    chatHeightMode: ChatHeightMode? = null,
    microphoneLevel: State<Float>? = null,
    speakerLevel: State<Float>? = null,
    appNotice: (@Composable () -> Unit)? = null,
    navigationOnly: Boolean = false,
    quiet: Boolean = false,
    contentOverride: (@Composable () -> Unit)? = null,
) {
    val panel = document.root as? Panel
    val hasChatStrip = contentOverride == null && panel?.children?.firstOrNull() is TopStrip
    // Measure both Rokid chat styles in the full safe area; the position only places the measured card.
    val useFullChatArea = hasChatStrip && !panel.outlined &&
        panel.children.none { it is ListPanel } && HudLayouts.isRokidConversation(document.view.layout)
    val rokidList = (panel?.children?.singleOrNull() as? ListPanel)?.usesRokidListStyle(document.view) == true
    val useFullSafeArea = useFullChatArea || (contentOverride == null && (rokidList || document.handoffPanel != null))
    CompositionLocalProvider(
        LocalHudBattery provides battery,
        LocalHudQuiet provides quiet,
        LocalHudBatteryMark provides batteryMark,
        LocalHudWoke provides woke,
        LocalHudWakeLabel provides wakeLabel,
    ) {
        HudFit {
            val view = document.view
            val transcriptScale = view.compactTextSize?.scale?.takeIf { view.size == ViewSize.COMPACT } ?: 1f
            val typography = JsosHudTypography.scaledTo(view.size.toTextSize()).copy(transcriptScale = transcriptScale)
            JsosHudTheme(typography = typography) {
                HudScaffold(
                    guide = guide,
                    position = if (useFullSafeArea) HudPosition.FULL else document.view.position.toPosition(),
                    extendBottomHeader = hasChatStrip && !useFullChatArea,
                ) {
                    HudWindowEntrance(document.windowKey, covered = contentOverride != null || navigationOnly) {
                        when {
                            navigationOnly -> HudHeader(view.navigation, appNotice = null, routeActive = view.hasActiveNavigation)
                            contentOverride != null -> contentOverride()
                            else -> HudDocumentView(document, scroll, chatPinned, chatPanelSize, chatHeightMode, microphoneLevel, speakerLevel, appNotice)
                        }
                    }
                }
            }
        }
    }
}

/** The glasses' own battery in percent, shown at the end of the status strip (2.x); null: unknown. */
val LocalHudBattery = compositionLocalOf<Int?> { null }
internal val LocalHudQuiet = compositionLocalOf { false }
internal val LocalHudBatteryMark = compositionLocalOf { HudBatteryMark.NONE }

/** True for a moment after the glasses woke their display for new content: the strip says WAKE (2.x). */
val LocalHudWoke = compositionLocalOf { false }

internal val LocalHudWakeLabel = compositionLocalOf<String?> { null }

private fun ViewSize.toTextSize(): HudTextSize =
    when (this) {
        ViewSize.COMPACT -> HudTextSize.COMPACT
        ViewSize.NORMAL -> HudTextSize.NORMAL
        ViewSize.COMFORTABLE -> HudTextSize.COMFORTABLE
        ViewSize.LARGE -> HudTextSize.LARGE
    }

private fun ViewPosition.toPosition(): HudPosition =
    when (this) {
        ViewPosition.FULL -> HudPosition.FULL
        ViewPosition.MID -> HudPosition.MID
        ViewPosition.BOTTOM -> HudPosition.BOTTOM
    }

@Composable
internal fun HudNodeView(node: HudNode, showStagedTranscript: Boolean = true, rokidMenu: Boolean = false, headerCharge: Boolean = true, segmented: Boolean = false) {
    when (node) {
        is Panel ->
            if (node.outlined) {
                HudPanel { node.children.forEach { HudNodeView(it) } }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { node.children.forEach { HudNodeView(it) } }
            }
        is TextBlock -> {
            val c = JsosHudTheme.colors
            val color =
                when (node.emphasis) {
                    Emphasis.STRONG -> c.ink
                    Emphasis.NORMAL -> c.inkPrimary
                    Emphasis.MUTED -> c.inkSecondary
                }
            Text(node.text, style = JsosHudTheme.typography.body, color = color)
        }
        is StatusStrip ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                node.items.forEach { HudStatusItemView(it) }
            }
        is TopStrip ->
            HudTopStrip(
                pulse = if (LocalHudWoke.current) PulseState.WAKE else node.pulse.toState(),
                meta =
                    (LocalHudWakeLabel.current ?: node.meta) + (LocalHudBattery.current?.let { " $it%" } ?: ""),
                trailing = {
                    val mark = LocalHudBatteryMark.current
                    if (headerCharge && mark != HudBatteryMark.NONE) HudBatteryIcon(LocalHudBattery.current, mark)
                },
            )
        is MenuBar -> {
            if (rokidMenu && node.selected in node.items.indices) {
                FloatingRail(node, compact = true, arc = segmented)
            } else {
                val (items, selected) = node.page()
                HudMenuBar(
                    items = items.map { HudMenuItem(it.label, iconFor(it.icon)) },
                    selectedIndex = selected,
                )
            }
        }
        is StagedInput ->
            HudStagingBox(
                photos = node.photos,
                transcript = node.text,
                thumbnails = rememberThumbnails(node.thumbnails),
                selected = node.selected,
                listening = node.listening,
                showTranscript = showStagedTranscript,
                showSend = node.canSend,
            )
        is ListPanel -> if (node.question) HudQuestionPanel(node) else
            HudListPanel(
                title = node.title,
                rows =
                    node.rows.map {
                        HudListRow(
                            it.primary,
                            it.secondary,
                            selected = it.selected,
                            muted = it.muted,
                            mark = it.mark,
                        )
                    },
                hint = node.hint,
                lines = node.lines,
            )
        is Message ->
            HudMessage(
                HudMessageState(
                    label = node.label,
                    lines =
                        node.text
                            .lines()
                            .filter { it.isNotBlank() }
                            .ifEmpty { listOf(node.text) },
                    kind = node.tier.toState(),
                    own = node.own,
                ),
                thumbnails = rememberThumbnails(node.thumbnails),
            )
    }
}

/** Glyph names Core may use in a menu; anything else renders as a label without a glyph. */
private fun iconFor(name: String): ImageVector? =
    when (name) {
        "camera", "photo-analysis" -> JsosIcons.Camera
        "chat" -> JsosIcons.Chat
        "code" -> JsosIcons.Code
        "home" -> JsosIcons.Home
        "hud" -> JsosIcons.Hud
        "list" -> JsosIcons.List
        "mic" -> JsosIcons.Mic
        "more" -> JsosIcons.More
        "photo" -> JsosIcons.Photo
        "settings" -> JsosIcons.Settings
        "size" -> JsosIcons.Size
        "stop" -> JsosIcons.Stop
        "tts" -> JsosIcons.Tts
        "voice" -> JsosIcons.Voice
        "wave", "metrics" -> JsosIcons.Wave
        else -> null
    }

private fun Pulse.toState(): PulseState =
    when (this) {
        Pulse.READY -> PulseState.READY
        Pulse.THINK -> PulseState.THINK
        Pulse.LIVE -> PulseState.LIVE
        Pulse.LISTEN -> PulseState.LISTEN
        Pulse.DONE -> PulseState.DONE
        Pulse.ERROR -> PulseState.ERROR
        Pulse.LOAD -> PulseState.LOAD
        Pulse.WAKE -> PulseState.WAKE
        Pulse.HEAR -> PulseState.HEAR
    }

private fun MessageKind.toState(): HudMessageKind =
    when (this) {
        MessageKind.OLDER -> HudMessageKind.Older
        MessageKind.RECENT -> HudMessageKind.Recent
        MessageKind.STREAMING -> HudMessageKind.Streaming
    }

@Composable
private fun HudStatusItemView(item: StatusItem) {
    val c = JsosHudTheme.colors
    val t = JsosHudTheme.typography
    when (item.tone) {
        Tone.NEUTRAL -> Text(item.label, style = t.strip, color = c.inkSecondary)
        Tone.OK ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(modifier = Modifier.size(7.dp).background(c.inkPrimary, CircleShape))
                Text(item.label, style = t.strip, color = c.inkPrimary)
            }
        Tone.LIVE ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(modifier = Modifier.size(9.dp).border(HudLine.hairline, c.ink, CircleShape))
                Text(item.label, style = t.strip, color = c.ink)
            }
        Tone.WARN ->
            Box(
                modifier =
                    Modifier
                        .drawBehind {
                            drawRoundRect(
                                color = c.lineDefault,
                                cornerRadius = CornerRadius(HudRadius.control.toPx()),
                                style =
                                    Stroke(
                                        HudLine.hairline.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)),
                                    ),
                            )
                        }.padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(item.label, style = t.strip, color = c.inkPrimary)
            }
        Tone.ERROR ->
            Row(
                modifier =
                    Modifier
                        .drawBehind {
                            drawRoundRect(
                                color = c.lineStrong,
                                cornerRadius = CornerRadius(HudRadius.control.toPx()),
                                style =
                                    Stroke(
                                        HudLine.hairline.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)),
                                    ),
                            )
                        }.padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("!", style = t.strip, color = c.ink)
                Text(item.label, style = t.strip, color = c.ink)
            }
    }
}
