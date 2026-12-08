package com.jsos.design.watch.screens

import com.jsos.design.watch.R
import com.jsos.design.localization.uiString

import com.jsos.design.localization.UiLanguages

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import com.jsos.core.protocol.WatchOption
import com.jsos.core.protocol.WatchWire
import com.jsos.design.icons.JsosIcons
import com.jsos.design.watch.JsosWatchTheme

private val watchPathSaver = listSaver<List<String>, String>(save = { it }, restore = { it.toList() })

@Composable
fun WatchCompanion(
    state: CompanionState,
    time: String,
    readAvailable: Boolean,
    reading: Boolean,
    read: (String) -> Unit,
    stopReading: () -> Unit,
    command: (context: String, kind: String, value: String) -> Unit,
    dictate: (String) -> Unit,
    discard: () -> Unit,
    reviewed: () -> Unit,
    uiLanguage: String = "",
    selectUiLanguage: (String) -> Unit = {},
) {
    var path by rememberSaveable(stateSaver = watchPathSaver) { mutableStateOf(listOf(WatchPage.Deck.name)) }
    val page = WatchPage.valueOf(path.last())
    fun back() { if (path.size > 1) path = path.dropLast(1) }
    fun open(to: WatchPage) { if (to != page) path = path + to.name }
    BackHandler(path.size > 1) { back() }
    val s = state.snapshot
    fun send(kind: String, value: String = "") {
        if (s != null && state.can(kind)) {
            if (kind in setOf(WatchWire.LIVE_START, WatchWire.SESSION, WatchWire.CHANNEL_OPEN, WatchWire.CHANNEL_CLOSE)) stopReading()
            command(s.context, kind, value)
        }
    }
    fun dictation() {
        if (s != null && state.can(WatchWire.SEND)) {
            stopReading()
            open(WatchPage.Draft)
            if (state.draft.isBlank()) dictate(s.context)
        }
    }
    val retained = state.messages
    val hasMessageIds = remember(retained) {
        retained.all { it.id.isNotBlank() } && retained.distinctBy { it.id }.size == retained.size
    }
    val lastAnswer = retained.lastOrNull { it.role == "assistant" && it.text.isNotBlank() }?.text
    val c = JsosWatchTheme.colors
    Box(Modifier.fillMaxSize().clip(CircleShape).background(c.background)) {
        key(page) {
            when (page) {
                WatchPage.Deck -> WatchDeck(state,time,::open,::dictation)
                WatchPage.Regie -> WatchRegie(onBack = ::back, onOpen = ::open)
                else -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    WatchPageHeader(if (page == WatchPage.Chat) s?.sessionName?.ifBlank { page.title } ?: page.title else page.title, ::back)
                    when (page) {
                        WatchPage.Chat -> key(s?.context) {
                            WatchScroll(Modifier.weight(1f), reverse = true) {
                                item { WatchPill(if (state.draft.isBlank()) uiString(R.string.watch_dictate) else uiString(R.string.watch_review_dictation),
                                    JsosIcons.Mic, state.can(WatchWire.SEND), ::dictation) }
                                if (s != null && s.currentChannel != "core") {
                                    if (state.can(WatchWire.CHANNEL_STOP)) item { WatchRow(uiString(R.string.watch_stop_reply), icon = JsosIcons.Stop,
                                        onClick = { send(WatchWire.CHANNEL_STOP) }) }
                                    item { WatchRow(uiString(R.string.watch_switch_channel), icon = JsosIcons.Code, onClick = { open(WatchPage.Channels) }) }
                                }
                                if (state.previousSend) item { WatchRow(uiString(R.string.watch_history_reviewed),
                                    uiString(R.string.watch_previous_unconfirmed), onClick = reviewed) }
                                if (state.notice.isNotBlank()) item { WatchNote(state.notice) }
                                if (state.current && s?.busy == true) item { WatchNote(uiString(R.string.watch_replying), c.accent) }
                                if (lastAnswer != null || reading) item {
                                    WatchRow(if (reading) uiString(R.string.watch_stop_reading) else uiString(R.string.watch_read_watch), uiString(R.string.watch_android_voice),
                                        if (reading) JsosIcons.Stop else JsosIcons.Tts, enabled = reading || readAvailable,
                                        onClick = { if (reading) stopReading() else lastAnswer?.let(read) })
                                }
                                if (state.messages.isEmpty()) item { WatchNote(uiString(R.string.watch_no_message)) }
                                items(count = retained.size, key = if (hasMessageIds) {
                                    { i -> "message:" + retained[retained.lastIndex - i].id }
                                } else null) { i ->
                                    val m = retained[retained.lastIndex - i]
                                    val own = m.role == "user"
                                    WatchBubble(if (own) uiString(R.string.watch_you) else if (m.role == "assistant") s?.agentName?.ifBlank { uiString(R.string.watch_assistant) } ?: uiString(R.string.watch_assistant) else m.role, m.text, own)
                                }
                            }
                        }
                        WatchPage.Draft -> WatchScroll(Modifier.weight(1f)) {
                            item { WatchNote(state.draft.ifBlank { state.notice.ifBlank { uiString(R.string.watch_ready_dictate) } }) }
                            if (state.notice.isNotBlank() && state.draft.isNotBlank()) item { WatchNote(state.notice) }
                            if (state.draft.isNotBlank()) {
                                item { WatchPill(uiString(R.string.watch_send), JsosIcons.Send, state.can(WatchWire.SEND)) { send(WatchWire.SEND, state.draft) } }
                                item { WatchRow(uiString(R.string.watch_discard), enabled = !state.pending, onClick = { discard(); back() }) }
                            } else {
                                item { WatchPill(uiString(R.string.watch_dictate), JsosIcons.Mic, state.can(WatchWire.SEND), ::dictation) }
                                item { WatchRow(uiString(R.string.watch_to_chat), onClick = { if (path.dropLast(1).lastOrNull() == WatchPage.Chat.name) back() else open(WatchPage.Chat) }) }
                            }
                        }
                        WatchPage.Voice -> VoicePane(state, ::dictation, ::open) { send(it) }
                        WatchPage.VoiceDetail -> WatchScroll(Modifier.weight(1f)) {
                            if (!s?.transcript.isNullOrBlank()) item { WatchBubble(s.agentName.ifBlank { uiString(R.string.watch_assistant) }, if (s.talkState == "failed") uiString(R.string.watch_live_failed) else s.transcript, false) }
                            if (state.notice.isNotBlank()) item { WatchNote(state.notice) }
                            item { WatchRow(uiString(R.string.watch_core_audio), s?.output?.ifBlank { uiString(R.string.watch_not_reported) } ?: uiString(R.string.watch_not_reported),
                                JsosIcons.Tts, onClick = { open(WatchPage.Output) }) }
                        }
                        WatchPage.Sessions, WatchPage.Models -> {
                            val sessions = page == WatchPage.Sessions
                            val kind = if (sessions) WatchWire.SESSION else WatchWire.MODEL
                            val options = if (sessions) s?.sessions.orEmpty() else s?.models.orEmpty()
                            WatchOptions(options, if (sessions) s?.currentSession else s?.currentModel,
                                state.can(kind), state.notice, sessions, if (sessions) s?.moreSessions == true else s?.moreModels == true) { send(kind,it) }
                        }
                        WatchPage.Channels -> WatchScroll(Modifier.weight(1f)) {
                            val inCore = s?.currentChannel == "core"
                            item { WatchRow(uiString(R.string.watch_core_chat), selected = inCore, choice = true, enabled = state.can(WatchWire.CHANNEL_CLOSE),
                                onClick = { send(WatchWire.CHANNEL_CLOSE) }) }
                            val channels = s?.channels.orEmpty()
                            items(channels.size) { i ->
                                val channel = channels[i]
                                WatchRow(channel.label, channel.group, JsosIcons.Code, selected = channel.id == s?.currentChannel, choice = true,
                                    enabled = state.can(WatchWire.CHANNEL_OPEN), onClick = { send(WatchWire.CHANNEL_OPEN,channel.id) })
                            }
                            if (s?.moreChannels == true) item { WatchNote(uiString(R.string.watch_more_channels)) }
                            item { WatchRow(uiString(R.string.watch_open_chat), icon = JsosIcons.Chat, onClick = { open(WatchPage.Chat) }) }
                            item { WatchNote(state.notice) }
                        }
                        WatchPage.Output -> WatchScroll(Modifier.weight(1f)) {
                            item { WatchNote(uiString(R.string.watch_read_core)) }
                            val outputs = s?.outputs.orEmpty()
                            if (outputs.isEmpty()) item { WatchNote(uiString(R.string.watch_no_outputs)) }
                            items(outputs.size) { i -> val o = outputs[i]
                                WatchRow(when (o.id) {
                                    "GLASSES" -> uiString(R.string.watch_glasses)
                                    "PHONE" -> uiString(R.string.watch_phone)
                                    "OFF" -> uiString(R.string.watch_off)
                                    else -> o.label
                                }, selected = o.id == s?.selectedOutput, choice = true, enabled = state.can(WatchWire.OUTPUT),
                                    onClick = { send(WatchWire.OUTPUT,o.id) })
                            }
                            item { WatchNote(state.notice) }
                            if (reading || lastAnswer != null) item { WatchRow(if (reading) uiString(R.string.watch_stop_reading) else uiString(R.string.watch_read_watch),
                                uiString(R.string.watch_watch_voice), JsosIcons.Watch, enabled = readAvailable || reading,
                                onClick = { if (reading) stopReading() else lastAnswer?.let(read) }) }
                        }
                        WatchPage.Glasses -> WatchScroll(Modifier.weight(1f)) {
                            item { WatchNote(if (!state.current) uiString(R.string.watch_check_connection) else if (s?.hudConnected == true) uiString(R.string.watch_rokid_connected) else uiString(R.string.watch_rokid_offline)) }
                            if (s?.hudDarkKnown == true) item { WatchNote(if (s.hudDark) uiString(R.string.watch_hud_dark) else uiString(R.string.watch_hud_visible)) }
                            if (s?.capabilities?.contains(WatchWire.HUD_DARK) == true)
                                item { WatchPill(uiString(R.string.watch_darken), JsosIcons.EyeOff, state.can(WatchWire.HUD_DARK)) { send(WatchWire.HUD_DARK) } }
                            if (s?.capabilities?.contains(WatchWire.HUD_WAKE) == true)
                                item { WatchPill(uiString(R.string.watch_wake), JsosIcons.Eye, state.can(WatchWire.HUD_WAKE)) { send(WatchWire.HUD_WAKE) } }
                            item { WatchNote(state.notice) }
                        }
                        WatchPage.Tools -> WatchScroll(Modifier.weight(1f)) {
                            item { WatchRow(uiString(R.string.watch_language), onClick = { open(WatchPage.Language) }) }
                            if (s != null && (s.channels.isNotEmpty() || s.currentChannel != "core")) item {
                                val channelLabel = s.channels.firstOrNull { it.id == s.currentChannel }?.label ?: uiString(R.string.watch_core_chat)
                                WatchRow(uiString(R.string.watch_channels), channelLabel, JsosIcons.Code, onClick = { open(WatchPage.Channels) })
                            }
                            item { WatchRow(uiString(R.string.watch_sessions), s?.agentName.orEmpty(), JsosIcons.Chat, onClick = { open(WatchPage.Sessions) }) }
                            item { WatchRow(uiString(R.string.watch_models), s?.modelName.orEmpty(), JsosIcons.List, onClick = { open(WatchPage.Models) }) }
                            item { WatchRow(uiString(R.string.watch_speech_output), s?.output.orEmpty(), JsosIcons.Tts, onClick = { open(WatchPage.Output) }) }
                            item { WatchRow(uiString(R.string.watch_glasses_display), icon = JsosIcons.Hud, onClick = { open(WatchPage.Glasses) }) }
                            item { WatchRow(uiString(R.string.watch_connection), state.linkLabel, JsosIcons.Watch, onClick = { open(WatchPage.Status) }) }
                        }
                        WatchPage.Language -> WatchScroll(Modifier.weight(1f)) {
                            items(UiLanguages.options.size) { i ->
                                val option = UiLanguages.options[i]
                                WatchRow(if (option.tag.isEmpty()) uiString(R.string.watch_system) else option.nativeName,
                                    selected = option.tag == uiLanguage, choice = true, onClick = { selectUiLanguage(option.tag) })
                            }
                        }
                        WatchPage.Status -> WatchScroll(Modifier.weight(1f)) {
                            item { WatchRow(uiString(R.string.watch_watch_link), state.linkLabel) }
                            if (state.current && s != null) {
                                item { WatchRow(uiString(R.string.watch_gateway), if (s.connected) uiString(R.string.watch_online) else uiString(R.string.watch_offline)) }
                                item { WatchRow(uiString(R.string.watch_glasses), if (s.hudConnected) uiString(R.string.watch_connected) else uiString(R.string.watch_offline)) }
                            }
                            item { WatchNote(state.notice) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchOptions(options: List<WatchOption>, selected: String?, enabled: Boolean, notice: String, sessions: Boolean, more: Boolean, choose: (String) -> Unit) {
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    val groups = options.groupBy { it.group.ifBlank { if (sessions) uiString(R.string.watch_chats) else uiString(R.string.watch_models) } }
    val activeGroup = group?.takeIf(groups::containsKey)
    key(activeGroup) {
      WatchScroll {
        if (groups.isEmpty()) item { WatchNote(if (sessions) uiString(R.string.watch_no_sessions) else uiString(R.string.watch_no_models)) }
        if (groups.size > 1 && activeGroup == null) {
            for ((name, entries) in groups) item { WatchRow(name, uiString(R.string.watch_entries, entries.size), JsosIcons.List,
                selected = entries.any { it.id == selected }, onClick = { group = name }) }
        } else {
            if (activeGroup != null && groups.size > 1) item { WatchRow(uiString(R.string.watch_groups), activeGroup, onClick = { group = null }) }
            val shown = groups[activeGroup] ?: options
            items(shown.size) { i ->
                val o = shown[i]
                WatchRow(o.label, o.channel, selected = o.id == selected, choice = true, enabled = enabled, onClick = { choose(o.id) })
            }
        }
        if (more) item { WatchNote(if (sessions) uiString(R.string.watch_more_sessions) else uiString(R.string.watch_more_models)) }
        if (notice.isNotBlank()) item { WatchNote(notice) }
      }
    }
}
