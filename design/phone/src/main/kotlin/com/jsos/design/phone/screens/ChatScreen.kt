package com.jsos.design.phone.screens

import com.jsos.design.localization.uiString
import com.jsos.design.phone.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.components.ContextMenuContent
import com.jsos.design.phone.components.JsosScaffold
import com.jsos.design.phone.components.JsosTab
import com.jsos.design.phone.components.DeckChoice
import com.jsos.design.phone.components.DeckChoiceSheet
import com.jsos.design.phone.components.OlderMessagesHint
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

enum class ChatWorkPage { Diff, Browser }

private enum class ChatPicker(val titleRes: Int) {
    Agent(R.string.jsos_phone_agent), Session(R.string.jsos_phone_session), Model(R.string.jsos_phone_model), Think(R.string.jsos_phone_think), Fast(R.string.jsos_phone_fast),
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
) {
    val c = JsosPhoneTheme.colors
    val sessionDescription = uiString(R.string.jsos_phone_session)
    val timeline = remember(state.gatewayFingerprint, state.sessionKey) { LazyListState() }
    val scope = rememberCoroutineScope()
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
                Modifier.fillMaxWidth().heightIn(min = 44.dp).semantics { contentDescription = sessionDescription }
                    .clickable { open(ChatPicker.Session) },
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(state.sessionName, Modifier.weight(1f, fill = false), color = c.text, fontFamily = ChatFont, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val statusColor = if (state.offline) c.warn else if (state.sessionReady) c.ok else c.cautionInk
                Box(Modifier.size(7.dp).background(statusColor, CircleShape))
            }
        },
        headerTrailing = {
            Box {
                IconButton(onClick = { more = true }) { Icon(JsosIcons.More,uiString(R.string.jsos_phone_chat_actions),tint = c.mutedStrong) }
                DropdownMenu(expanded = more, onDismissRequest = { more = false }, modifier = Modifier.widthIn(min = 235.dp, max = 330.dp), containerColor = composerSurface) {
                    DropdownMenuItem(text = { Text(uiString(R.string.jsos_phone_refresh_chat)) }, onClick = { more = false; onRefresh() })
                    DropdownMenuItem(text = { Text(uiString(R.string.jsos_phone_context)) }, trailingIcon = { Icon(JsosIcons.ChevronDown, null) }, onClick = { contextOpen = !contextOpen; if (contextOpen) onContext() })
                    if (contextOpen) ContextMenuContent(state)
                    DropdownMenuItem(text = { Text(uiString(R.string.jsos_phone_review_diff)) }, onClick = { more = false; work = ChatWorkPage.Diff })
                    DropdownMenuItem(text = { Text(uiString(R.string.jsos_phone_shared_browser)) }, onClick = { more = false; work = ChatWorkPage.Browser })
                    DropdownMenuItem(text = { Text(uiString(R.string.jsos_phone_switch_agent)) }, onClick = { more = false; open(ChatPicker.Agent) })
                    DropdownMenuItem(text = { Text(uiString(R.string.jsos_phone_switch_session)) }, onClick = { more = false; open(ChatPicker.Session) })
                    DropdownMenuItem(text = { Text(if (state.speakReplies) uiString(R.string.jsos_phone_disable_read_aloud) else uiString(R.string.jsos_phone_enable_read_aloud)) }, onClick = { more = false; actions.onToggleSpeak() })
                    DropdownMenuItem(text = { Text(uiString(R.string.jsos_phone_control_room)) }, onClick = { more = false; onTab(JsosTab.Home) })
                }
            }
        },
        footer = {
            ConversationComposer(state, actions, field, edit, insert, onTalk, { work = ChatWorkPage.Browser }, attachments) { activityRow(null) }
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
                item(key = "end") { Spacer(Modifier.height(1.dp)) }
                itemsIndexed(
                    items = state.messages.asReversed(),
                    key = { index, message -> message.id?.let { "message:$it" } ?: "display:$index" },
                ) { reverseIndex, message ->
                    val before = state.messages.getOrNull(state.messages.lastIndex - reverseIndex - 1)?.sentAtMillis
                    val date = message.sentAtMillis?.let { dates.format(Date(it)) }
                    val dateLine = date?.takeUnless { before != null && dates.format(Date(before)) == it }
                    ConversationMessage(message, dateLine, insert) { id -> activityRow(id) }
                }
                if (state.hasOlder) {
                    item(key = "older") {
                        OlderMessagesHint(count = state.olderCount.takeIf { it > 0 }, onClick = actions.onLoadOlder)
                    }
                }
            }
            val awayFromEnd by remember(timeline) { derivedStateOf { timeline.firstVisibleItemIndex > 0 } }
            if (awayFromEnd) {
                val shape = RoundedCornerShape(24.dp)
                IconButton(
                    onClick = { scope.launch { timeline.scrollToItem(0) } },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).background(c.cardAlt, shape).border(1.dp, c.border, shape),
                ) {
                    Icon(JsosIcons.ChevronDown, uiString(R.string.jsos_phone_latest_message), tint = c.accentInk)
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
private fun ConversationSheet(open: ChatPicker, state: ChatUiState, actions: ChatActions, onDismiss: () -> Unit) {
    val activeAgent = state.agents.firstOrNull { it.selected }?.id
    val options = when (open) {
        ChatPicker.Agent -> state.agents.map { DeckChoice(it.id, it.name, selected = it.selected, enabled = it.enabled) }
        ChatPicker.Session -> state.sessions.filter { activeAgent == null || it.agentId == activeAgent || it.selected }.map {
            DeckChoice(it.key, it.name, detail = it.detail, selected = it.selected, hidden = it.hidden)
        }
        ChatPicker.Model -> state.models.map {
            DeckChoice(it.ref, it.label, it.detail, it.provider.ifBlank { it.ref.substringBefore('/', "Gateway") }, it.selected, it.hidden, enabled = it.selectable)
        }
        ChatPicker.Think -> state.thinkingLevels.map { DeckChoice(it, it.uppercase(), selected = it == (state.thinkingLevel ?: "default")) }
        ChatPicker.Fast -> (if (state.supportsFastMode == false) emptyList() else ChatUiState.FAST_MODES).map { DeckChoice(it, it.uppercase(), selected = it == (state.fastMode ?: "default")) }
    }
    val visibility: ((String, Boolean) -> Unit)? = when (open) {
        ChatPicker.Session -> { key, hide -> if (hide) actions.onHideSession(key) else actions.onShowSession(key) }
        ChatPicker.Model -> { ref, hide -> if (hide) actions.onHideModel(ref) else actions.onShowModel(ref) }
        else -> null
    }
    DeckChoiceSheet(
        title = uiString(R.string.jsos_phone_choose_value, uiString(open.titleRes)),
        choices = options,
        searchable = open == ChatPicker.Session || open == ChatPicker.Model,
        onDismiss = onDismiss,
        onSelect = when (open) {
            ChatPicker.Agent -> actions.onSelectAgent
            ChatPicker.Session -> actions.onSelectSession
            ChatPicker.Model -> actions.onSelectModel
            ChatPicker.Think -> actions.onSelectThinking
            ChatPicker.Fast -> actions.onSelectFastMode
        },
        onVisibility = visibility,
    )
}
