package com.jsos.design.watch.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import com.jsos.core.protocol.WatchWire
import com.jsos.design.icons.JsosIcons
import com.jsos.design.watch.JsosWatchTheme

/** Keep the live transport's stop control stationary while a long transcript is read. */
@Composable
internal fun VoicePane(
    state: CompanionState,
    dictate: () -> Unit,
    open: (WatchPage) -> Unit,
    command: (String) -> Unit,
) {
    val s = state.snapshot
    if (s != null && s.currentChannel != "core") {
        WatchScroll {
            item { WatchNote("Diktat für den geöffneten Kanal") }
            item { WatchPill("Diktieren", JsosIcons.Mic, state.can(WatchWire.SEND), dictate) }
            item { WatchRow("Kanäle", icon = JsosIcons.Code, onClick = { open(WatchPage.Channels) }) }
        }
        return
    }
    val c = JsosWatchTheme.colors
    val phase = s?.talkState
    val active = phase == "starting" || phase == "listening" || phase == "thinking" || phase == "speaking" || phase == "stopping"
    val kind = if (active) WatchWire.LIVE_STOP else WatchWire.LIVE_START
    val label = when {
        !state.current -> state.linkLabel
        phase == "starting" -> "Startet"
        phase == "listening" -> "Hört zu"
        phase == "thinking" -> "Denkt nach"
        phase == "speaking" -> "Spricht"
        phase == "stopping" -> "Beendet …"
        phase == "failed" -> "Unterbrochen"
        phase == "idle" -> "Bereit"
        else -> "Nicht verfügbar"
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        Column(
            Modifier.fillMaxSize().padding(bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.weight(1f).fillMaxWidth(.77f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                if (!s?.agentName.isNullOrBlank()) Text(s.agentName, color = c.muted, fontSize = 10.sp, lineHeight = 12.sp,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(JsosIcons.Voice, null, Modifier.size(19.dp), tint = if (active && state.current) c.accent else c.muted)
                    Text(label, color = if (active && state.current) c.ok else c.text, fontSize = 16.sp,
                        lineHeight = 18.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                val detail = if (!s?.transcript.isNullOrBlank()) "Antwort lesen" else if (state.notice.isNotBlank()) "Meldung lesen" else "Audio & Details"
                Box(Modifier.widthIn(max = width * .65f).clip(CircleShape)
                    .clickable(role = Role.Button, onClick = { open(WatchPage.VoiceDetail) })
                    .heightIn(min = 33.dp).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                    Text(detail, color = c.accent, fontSize = 12.sp, lineHeight = 14.sp,
                        textAlign = TextAlign.Center, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            WatchPill(if (active) "Beenden" else "Starten", if (active) JsosIcons.Stop else JsosIcons.Mic, state.can(kind)) {
                command(kind)
            }
        }
    }
}
