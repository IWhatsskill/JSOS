package com.jsos.design.phone.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.uiString
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.R
import com.jsos.design.phone.components.ContextMenuContent
import com.jsos.design.phone.components.DeckChoice
import com.jsos.design.phone.components.DeckChoiceSheet
import com.jsos.design.phone.components.JsosScaffold
import com.jsos.design.phone.components.JsosTab
import com.jsos.design.phone.components.OlderMessagesHint
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
internal fun quietSummary(until: Long): String =
    when (until) {
        0L -> uiString(R.string.jsos_phone_quiet_off)
        Long.MAX_VALUE -> uiString(R.string.jsos_phone_quiet_always)
        else -> uiString(R.string.jsos_phone_quiet_until, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(until)))
    }

@Composable
internal fun QuietSheet(visible: Boolean, until: Long, dismiss: () -> Unit, select: (Int) -> Unit) {
    if (!visible) return
    CoreSheet(true, uiString(R.string.jsos_phone_quiet), dismiss) {
        Text(
            quietSummary(until),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            color = JsosPhoneTheme.colors.mutedStrong,
        )
        val options = listOf(
            0 to R.string.jsos_phone_quiet_off,
            30 to R.string.jsos_phone_quiet_half,
            60 to R.string.jsos_phone_quiet_one,
            120 to R.string.jsos_phone_quiet_two,
            -1 to R.string.jsos_phone_quiet_always,
        )
        options.forEach { (minutes, label) ->
            com.jsos.design.phone.components.OptionRow(uiString(label), JsosIcons.Quiet) {
                select(minutes)
                dismiss()
            }
        }
    }
}

enum class ChatWorkPage { Diff, Browser }

private enum class ChatPicker(
    val titleRes: Int,
) {
    Agent(R.string.jsos_phone_agent),
    Session(R.string.jsos_phone_session),
    Model(R.string.jsos_phone_model),
    Think(R.string.jsos_phone_think),
    Fast(R.string.jsos_phone_fast),
}

@Composable
fun ChatScreen(
    state: ChatUiState,
    onTab: (JsosTab) -> Unit = {},
    actions: ChatActions = ChatActions(),
    activityRow: @Composable (String?) -> Unit = {},
    workPanel: @Composable (ChatWorkPage, () -> Unit, (String) -> Unit) -> Unit = { _, _, _ -> },
    attachments: @Composable (dismiss: () -> Unit) -> Unit = {},
    onTalk: () -> Unit = { onTab(JsosTab.Voice) },
    onRefresh: () -> Unit = {},
    onContext: () -> Unit = {},
    hudOnline: Boolean = false,
    openHud: (() -> Unit)? = null,
    quietUntil: Long = 0L,
    onQuiet: ((Int) -> Unit)? = null,
    replyImages: @Composable (String) -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    val sessionDescription = uiString(R.string.jsos_phone_session)
    val timeline = remember(state.gatewayFingerprint, state.sessionKey) { LazyListState() }
    val scope = rememberCoroutineScope()
    val requestOlder by rememberUpdatedState(actions.onLoadOlder)
    val oldest = state.messages.firstOrNull()?.id
    if (state.hasOlder) {
        // React only when the older edge is visible, not during lazy precomposition.
        // On a failed read keep the tap target as a manual retry instead of spinning.
        val messages by rememberUpdatedState(state.messages)
        LaunchedEffect(timeline, oldest) {
            snapshotFlow {
                val layout = timeline.layoutInfo
                layout.totalItemsCount == messages.size + 2 && layout.visibleItemsInfo.any { it.key == "older" }
            }
                .collect { visible -> if (visible) requestOlder() }
        }
    }
    var picker by remember(state.gatewayFingerprint, state.sessionKey) { mutableStateOf<ChatPicker?>(null) }

    fun open(value: ChatPicker) {
        picker = value
        when (value) {
            ChatPicker.Agent -> actions.onOpenAgents()
            ChatPicker.Model, ChatPicker.Think, ChatPicker.Fast -> actions.onOpenModels()
            ChatPicker.Session -> Unit
        }
    }

    var work by remember(state.gatewayFingerprint, state.sessionKey) { mutableStateOf<ChatWorkPage?>(null) }
    var more by remember(state.gatewayFingerprint, state.sessionKey) { mutableStateOf(false) }
    var contextOpen by remember(more) { mutableStateOf(false) }
    var field by remember(state.gatewayFingerprint, state.sessionKey) {
        mutableStateOf(TextFieldValue(state.composerText, TextRange(state.composerText.length)))
    }
    LaunchedEffect(state.gatewayFingerprint, state.sessionKey, state.composerText, state.sendPending) {
        val latest = actions.latestComposerText?.invoke() ?: state.composerText
        if (latest != field.text) field = TextFieldValue(latest, TextRange(latest.length))
    }
    val edit: (TextFieldValue) -> Unit = {
        val changed = field.text != it.text
        field = it
        if (changed) actions.onComposerChange(it.text)
    }
    val insert: (String) -> Unit = { edit(insertDraftText(field, it)) }
    val dates = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    JsosScaffold(
        activeTab = JsosTab.Chat,
        onTab = onTab,
        subtitle = uiString(R.string.jsos_phone_chat),
        scroll = false,
        showTabs = false,
        readingBackground = chatCanvas,
        headerTitle = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .semantics { contentDescription = sessionDescription }
                    .clickable { open(ChatPicker.Session) },
                horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    state.sessionName,
                    Modifier.weight(1f, fill = false),
                    color = c.text,
                    fontFamily = ChatFont,
                    style = JsosPhoneTheme.typography.cardTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(JsosIcons.ChevronDown, null, Modifier.size(16.dp), tint = c.mutedStrong)
                val statusColor =
                    if (state.offline) {
                        c.warn
                    } else if (state.sessionReady) {
                        c.ok
                    } else {
                        c.cautionInk
                    }
                Box(Modifier.size(7.dp).background(statusColor, CircleShape))
            }
        },
        headerTrailing = {
            if (onQuiet != null) {
                var quietMenu by remember { mutableStateOf(false) }
                val active = quietUntil > 0L
                val label = uiString(R.string.jsos_phone_quiet)
                IconButton(onClick = { quietMenu = true }) {
                    Icon(
                        JsosIcons.Quiet,
                        "$label · ${quietSummary(quietUntil)}",
                        tint = if (active) c.ok else c.mutedStrong,
                    )
                }
                QuietSheet(quietMenu, quietUntil, { quietMenu = false }, onQuiet)
            }
            if (openHud != null) {
                IconButton(onClick = openHud) {
                    Box {
                        Icon(
                            JsosIcons.Hud,
                            uiString(
                                if (hudOnline) R.string.jsos_phone_hud_online else R.string.jsos_phone_hud_offline,
                            ),
                            tint = c.text,
                        )
                        Box(
                            Modifier
                                .align(
                                    Alignment.TopEnd,
                                ).size(7.dp)
                                .background(if (hudOnline) c.ok else c.warn, CircleShape),
                        )
                    }
                }
            }
            Box {
                IconButton(onClick = {
                    more = true
                }) { Icon(JsosIcons.More, uiString(R.string.jsos_phone_chat_actions), tint = c.mutedStrong) }
                CoreSheet(more, uiString(R.string.jsos_phone_chat_actions), { more = false }) {
                    com.jsos.design.phone.components.OptionRow(
                        uiString(R.string.jsos_phone_switch_agent),
                        JsosIcons.Brain,
                        state.agentName,
                    ) {
                        more = false
                        open(ChatPicker.Agent)
                    }
                    com.jsos.design.phone.components.OptionRow(
                        uiString(R.string.jsos_phone_switch_session),
                        JsosIcons.Chat,
                        state.sessionName,
                    ) {
                        more = false
                        open(ChatPicker.Session)
                    }
                    com.jsos.design.phone.components.OptionRow(
                        uiString(R.string.jsos_phone_refresh_chat),
                        JsosIcons.Wave,
                    ) {
                        more = false
                        onRefresh()
                    }
                    com.jsos.design.phone.components.OptionRow(
                        uiString(R.string.jsos_phone_read_aloud),
                        JsosIcons.Speaker,
                        checked = state.speakReplies,
                    ) {
                        actions.onToggleSpeak()
                    }
                    androidx.compose.material3.HorizontalDivider(color = c.borderSubtle)
                    com.jsos.design.phone.components.OptionRow(
                        uiString(R.string.jsos_phone_context),
                        JsosIcons.Layers,
                    ) {
                        contextOpen = !contextOpen
                        if (contextOpen) onContext()
                    }
                    if (contextOpen) ContextMenuContent(state)
                    com.jsos.design.phone.components.OptionRow(
                        uiString(R.string.jsos_phone_review_diff),
                        JsosIcons.Code,
                    ) {
                        more = false
                        work = ChatWorkPage.Diff
                    }
                    com.jsos.design.phone.components.OptionRow(
                        uiString(R.string.jsos_phone_shared_browser),
                        JsosIcons.Link,
                    ) {
                        more = false
                        work = ChatWorkPage.Browser
                    }
                    com.jsos.design.phone.components.OptionRow(
                        uiString(R.string.jsos_phone_control_room),
                        JsosIcons.Gear,
                    ) {
                        more = false
                        onTab(JsosTab.Home)
                    }
                }
            }
        },
        footer = {
            ConversationComposer(state, actions, field, edit, insert, onTalk, {
                work = ChatWorkPage.Browser
            }, attachments) {}
        },
    ) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = timeline,
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Top),
            ) {
                // A fixed last item keeps the newest message in view even with late history.
                item(key = "end") {
                    androidx.compose.foundation.layout.Column {
                        activityRow(null)
                        Spacer(Modifier.height(1.dp))
                    }
                }
                itemsIndexed(
                    items = state.messages.asReversed(),
                    key = { index, message -> message.id?.let { "message:$it" } ?: "display:$index" },
                ) { reverseIndex, message ->
                    val before = state.messages.getOrNull(state.messages.lastIndex - reverseIndex - 1)?.sentAtMillis
                    val date = message.sentAtMillis?.let { dates.format(Date(it)) }
                    val dateLine = date?.takeUnless { before != null && dates.format(Date(before)) == it }
                    ConversationMessage(message, dateLine, insert) { id ->
                        activityRow(id)
                        if (message.hasReplyImages) replyImages(id)
                    }
                }
                if (state.hasOlder) {
                    item(key = "older") {
                        OlderMessagesHint(count = state.olderCount.takeIf { it > 0 }, onClick = actions.onLoadOlder)
                    }
                }
            }
            val awayFromEnd by remember(timeline) { derivedStateOf { timeline.firstVisibleItemIndex > 0 } }
            if (awayFromEnd) {
                val newest = state.messages.lastOrNull { it.id != null }?.id
                val reply = state.messages.lastOrNull { it.author == Author.Assistant && it.id != null }?.id
                val anchor = remember(timeline) { newest to reply }
                val arrived = (newest != null && newest != anchor.first) || (reply != null && reply != anchor.second)
                val shape = RoundedCornerShape(24.dp)
                val jump = uiString(R.string.jsos_phone_latest_message)
                Row(
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .background(c.cardAlt, shape).border(1.dp, c.border, shape)
                        .clickable(onClickLabel = jump, role = androidx.compose.ui.semantics.Role.Button) {
                            scope.launch { timeline.scrollToItem(0) }
                        }.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (arrived) {
                        Text(uiString(R.string.jsos_phone_new_messages), color = c.text, style = JsosPhoneTheme.typography.bodySmall)
                    }
                    Icon(JsosIcons.ChevronDown, jump, tint = c.accentInk)
                }
            }
        }
    }
    picker?.let { open -> ConversationSheet(open, state, actions, onDismiss = { picker = null }) }
    work?.let { page ->
        key(state.gatewayFingerprint, state.sessionKey, page) { workPanel(page, { work = null }, insert) }
    }
}

@Composable
private fun ConversationSheet(
    open: ChatPicker,
    state: ChatUiState,
    actions: ChatActions,
    onDismiss: () -> Unit,
) {
    val activeAgent = state.agents.firstOrNull { it.selected }?.id
    val options =
        when (open) {
            ChatPicker.Agent ->
                state.agents.map {
                    DeckChoice(
                        it.id,
                        it.name,
                        selected = it.selected,
                        enabled = it.enabled,
                    )
                }
            ChatPicker.Session ->
                state.sessions.filter { activeAgent == null || it.agentId == activeAgent || it.selected }.map {
                    DeckChoice(it.key, it.name, detail = it.detail, selected = it.selected, hidden = it.hidden)
                }
            ChatPicker.Model ->
                state.models.map {
                    DeckChoice(
                        it.ref,
                        it.label,
                        it.detail,
                        it.provider.ifBlank {
                            it.ref.substringBefore('/', "Gateway")
                        },
                        it.selected,
                        it.hidden,
                        enabled = it.selectable,
                    )
                }
            ChatPicker.Think ->
                state.thinkingLevels.map {
                    DeckChoice(
                        it,
                        it.uppercase(),
                        selected =
                            it == (state.thinkingLevel ?: "default"),
                    )
                }
            ChatPicker.Fast ->
                (
                    if (state.supportsFastMode ==
                        false
                    ) {
                        emptyList()
                    } else {
                        ChatUiState.FAST_MODES
                    }
                ).map {
                    DeckChoice(
                        it,
                        it.uppercase(),
                        selected =
                            it == (state.fastMode ?: "default"),
                    )
                }
        }
    val visibility: ((String, Boolean) -> Unit)? =
        when (open) {
            ChatPicker.Session -> { key, hide -> if (hide) actions.onHideSession(key) else actions.onShowSession(key) }
            ChatPicker.Model -> { ref, hide -> if (hide) actions.onHideModel(ref) else actions.onShowModel(ref) }
            else -> null
        }
    DeckChoiceSheet(
        title = uiString(R.string.jsos_phone_choose_value, uiString(open.titleRes)),
        choices = options,
        searchable = open == ChatPicker.Session || open == ChatPicker.Model,
        onDismiss = onDismiss,
        onSelect =
            when (open) {
                ChatPicker.Agent -> actions.onSelectAgent
                ChatPicker.Session -> actions.onSelectSession
                ChatPicker.Model -> actions.onSelectModel
                ChatPicker.Think -> actions.onSelectThinking
                ChatPicker.Fast -> actions.onSelectFastMode
            },
        onVisibility = visibility,
    )
}
