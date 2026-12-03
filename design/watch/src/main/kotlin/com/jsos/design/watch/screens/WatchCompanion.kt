package com.jsos.design.watch.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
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
) {
    var path by rememberSaveable { mutableStateOf(arrayListOf(WatchPage.Deck.name)) }
    val page = WatchPage.valueOf(path.last())
    fun back() { if (path.size > 1) path = ArrayList(path.dropLast(1)) }
    fun open(to: WatchPage) { if (to != page) path = ArrayList(path + to.name) }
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
                                item { WatchPill(if (state.draft.isBlank()) "Diktieren" else "Diktat prüfen",
                                    JsosIcons.Mic, state.can(WatchWire.SEND), ::dictation) }
                                if (s != null && s.currentChannel != "core") {
                                    if (state.can(WatchWire.CHANNEL_STOP)) item { WatchRow("Antwort stoppen", icon = JsosIcons.Stop,
                                        onClick = { send(WatchWire.CHANNEL_STOP) }) }
                                    item { WatchRow("Kanal wechseln", icon = JsosIcons.Code, onClick = { open(WatchPage.Channels) }) }
                                }
                                if (state.previousSend) item { WatchRow("Verlauf geprüft",
                                    "Voriger Versand unbestätigt. Diktat anschließend wieder freigeben.", onClick = reviewed) }
                                if (state.notice.isNotBlank()) item { WatchNote(state.notice) }
                                if (state.current && s?.busy == true) item { WatchNote("Antwortet …", c.accent) }
                                if (lastAnswer != null || reading) item {
                                    WatchRow(if (reading) "Vorlesen stoppen" else "Auf der Uhr vorlesen", "Android-Stimme",
                                        if (reading) JsosIcons.Stop else JsosIcons.Tts, enabled = reading || readAvailable,
                                        onClick = { if (reading) stopReading() else lastAnswer?.let(read) })
                                }
                                if (state.messages.isEmpty()) item { WatchNote("Noch keine Nachricht empfangen.") }
                                items(count = retained.size, key = if (hasMessageIds) {
                                    { i -> "message:" + retained[retained.lastIndex - i].id }
                                } else null) { i ->
                                    val m = retained[retained.lastIndex - i]
                                    val own = m.role == "user"
                                    WatchBubble(if (own) "Du" else if (m.role == "assistant") s?.agentName?.ifBlank { "Assistent" } ?: "Assistent" else m.role, m.text, own)
                                }
                            }
                        }
                        WatchPage.Draft -> WatchScroll(Modifier.weight(1f)) {
                            item { WatchNote(state.draft.ifBlank { state.notice.ifBlank { "Bereit zum Diktieren." } }) }
                            if (state.notice.isNotBlank() && state.draft.isNotBlank()) item { WatchNote(state.notice) }
                            if (state.draft.isNotBlank()) {
                                item { WatchPill("Senden", JsosIcons.Send, state.can(WatchWire.SEND)) { send(WatchWire.SEND, state.draft) } }
                                item { WatchRow("Verwerfen", enabled = !state.pending, onClick = { discard(); back() }) }
                            } else {
                                item { WatchPill("Diktieren", JsosIcons.Mic, state.can(WatchWire.SEND), ::dictation) }
                                item { WatchRow("Zum Gespräch", onClick = { if (path.dropLast(1).lastOrNull() == WatchPage.Chat.name) back() else open(WatchPage.Chat) }) }
                            }
                        }
                        WatchPage.Voice -> VoicePane(state, ::dictation, ::open) { send(it) }
                        WatchPage.VoiceDetail -> WatchScroll(Modifier.weight(1f)) {
                            if (!s?.transcript.isNullOrBlank()) item { WatchBubble(s.agentName.ifBlank { "Assistent" }, s.transcript, false) }
                            if (state.notice.isNotBlank()) item { WatchNote(state.notice) }
                            item { WatchRow("Audio am Core", s?.output?.ifBlank { "Noch nicht gemeldet" } ?: "Noch nicht gemeldet",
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
                            item { WatchRow("Core-Chat", selected = inCore, choice = true, enabled = state.can(WatchWire.CHANNEL_CLOSE),
                                onClick = { send(WatchWire.CHANNEL_CLOSE) }) }
                            val channels = s?.channels.orEmpty()
                            items(channels.size) { i ->
                                val channel = channels[i]
                                WatchRow(channel.label, channel.group, JsosIcons.Code, selected = channel.id == s?.currentChannel, choice = true,
                                    enabled = state.can(WatchWire.CHANNEL_OPEN), onClick = { send(WatchWire.CHANNEL_OPEN,channel.id) })
                            }
                            if (s?.moreChannels == true) item { WatchNote("Weitere Kanäle im Core") }
                            item { WatchRow("Gespräch öffnen", icon = JsosIcons.Chat, onClick = { open(WatchPage.Chat) }) }
                            item { WatchNote(state.notice) }
                        }
                        WatchPage.Output -> WatchScroll(Modifier.weight(1f)) {
                            item { WatchNote("Vorlesen durch den Core") }
                            val outputs = s?.outputs.orEmpty()
                            if (outputs.isEmpty()) item { WatchNote("Keine Audioziele empfangen.") }
                            items(outputs.size) { i -> val o = outputs[i]
                                WatchRow(o.label, selected = o.id == s?.selectedOutput, choice = true, enabled = state.can(WatchWire.OUTPUT),
                                    onClick = { send(WatchWire.OUTPUT,o.id) })
                            }
                            item { WatchNote(state.notice) }
                            if (reading || lastAnswer != null) item { WatchRow(if (reading) "Vorlesen stoppen" else "Auf der Uhr vorlesen",
                                "Android-Stimme der Uhr", JsosIcons.Watch, enabled = readAvailable || reading,
                                onClick = { if (reading) stopReading() else lastAnswer?.let(read) }) }
                        }
                        WatchPage.Glasses -> WatchScroll(Modifier.weight(1f)) {
                            item { WatchNote(if (!state.current) "Verbindung prüfen" else if (s?.hudConnected == true) "Rokid verbunden" else "Rokid offline") }
                            if (s?.hudDarkKnown == true) item { WatchNote(if (s.hudDark) "HUD dunkel" else "HUD sichtbar") }
                            if (s?.capabilities?.contains(WatchWire.HUD_DARK) == true)
                                item { WatchPill("Abdunkeln", JsosIcons.EyeOff, state.can(WatchWire.HUD_DARK)) { send(WatchWire.HUD_DARK) } }
                            if (s?.capabilities?.contains(WatchWire.HUD_WAKE) == true)
                                item { WatchPill("Aufwecken", JsosIcons.Eye, state.can(WatchWire.HUD_WAKE)) { send(WatchWire.HUD_WAKE) } }
                            item { WatchNote(state.notice) }
                        }
                        WatchPage.Tools -> WatchScroll(Modifier.weight(1f)) {
                            if (s != null && (s.channels.isNotEmpty() || s.currentChannel != "core")) item {
                                val channelLabel = s.channels.firstOrNull { it.id == s.currentChannel }?.label ?: "Core-Chat"
                                WatchRow("Kanäle", channelLabel, JsosIcons.Code, onClick = { open(WatchPage.Channels) })
                            }
                            item { WatchRow("Sitzungen", s?.agentName.orEmpty(), JsosIcons.Chat, onClick = { open(WatchPage.Sessions) }) }
                            item { WatchRow("Modelle", s?.modelName.orEmpty(), JsosIcons.List, onClick = { open(WatchPage.Models) }) }
                            item { WatchRow("Sprache & Ausgabe", s?.output.orEmpty(), JsosIcons.Tts, onClick = { open(WatchPage.Output) }) }
                            item { WatchRow("Brillenanzeige", icon = JsosIcons.Hud, onClick = { open(WatchPage.Glasses) }) }
                            item { WatchRow("Verbindung", state.linkLabel, JsosIcons.Watch, onClick = { open(WatchPage.Status) }) }
                        }
                        WatchPage.Status -> WatchScroll(Modifier.weight(1f)) {
                            item { WatchRow("Uhr ↔ Core", state.linkLabel) }
                            if (state.current && s != null) {
                                item { WatchRow("Gateway", if (s.connected) "Online" else "Offline") }
                                item { WatchRow("Brille", if (s.hudConnected) "Verbunden" else "Offline") }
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
    val groups = options.groupBy { it.group.ifBlank { if (sessions) "Gespräche" else "Modelle" } }
    val activeGroup = group?.takeIf(groups::containsKey)
    key(activeGroup) {
      WatchScroll {
        if (groups.isEmpty()) item { WatchNote(if (sessions) "Keine Sitzungen empfangen." else "Keine Modelle empfangen.") }
        if (groups.size > 1 && activeGroup == null) {
            for ((name, entries) in groups) item { WatchRow(name, "${entries.size} Einträge", JsosIcons.List,
                selected = entries.any { it.id == selected }, onClick = { group = name }) }
        } else {
            if (activeGroup != null && groups.size > 1) item { WatchRow("‹ Gruppen", activeGroup, onClick = { group = null }) }
            val shown = groups[activeGroup] ?: options
            items(shown.size) { i ->
                val o = shown[i]
                WatchRow(o.label, o.channel, selected = o.id == selected, choice = true, enabled = enabled, onClick = { choose(o.id) })
            }
        }
        if (more) item { WatchNote(if (sessions) "Weitere Sitzungen im Core" else "Weitere Modelle im Core") }
        if (notice.isNotBlank()) item { WatchNote(notice) }
      }
    }
}
