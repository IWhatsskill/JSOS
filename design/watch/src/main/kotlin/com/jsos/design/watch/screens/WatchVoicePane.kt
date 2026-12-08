package com.jsos.design.watch.screens

import com.jsos.design.watch.R
import com.jsos.design.localization.uiString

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
            item { WatchNote(uiString(R.string.watch_channel_dictation)) }
            item { WatchPill(uiString(R.string.watch_dictate), JsosIcons.Mic, state.can(WatchWire.SEND), dictate) }
            item { WatchRow(uiString(R.string.watch_channels), icon = JsosIcons.Code, onClick = { open(WatchPage.Channels) }) }
        }
        return
    }
    val c = JsosWatchTheme.colors
    val phase = s?.talkState
    val active = phase == "starting" || phase == "listening" || phase == "thinking" || phase == "speaking" || phase == "stopping"
    val kind = if (active) WatchWire.LIVE_STOP else WatchWire.LIVE_START
    val label = when {
        !state.current -> state.linkLabel
        phase == "starting" -> uiString(R.string.watch_starting)
        phase == "listening" -> uiString(R.string.watch_listening)
        phase == "thinking" -> uiString(R.string.watch_thinking)
        phase == "speaking" -> uiString(R.string.watch_speaking)
        phase == "stopping" -> uiString(R.string.watch_stopping)
        phase == "failed" -> uiString(R.string.watch_interrupted)
        phase == "idle" -> uiString(R.string.watch_ready)
        else -> uiString(R.string.watch_unavailable)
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
                val detail = if (!s?.transcript.isNullOrBlank()) uiString(R.string.watch_read_reply) else if (state.notice.isNotBlank()) uiString(R.string.watch_read_notice) else uiString(R.string.watch_audio_details)
                Box(Modifier.widthIn(max = width * .65f).clip(CircleShape)
                    .clickable(role = Role.Button, onClick = { open(WatchPage.VoiceDetail) })
                    .heightIn(min = 33.dp).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                    Text(detail, color = c.accent, fontSize = 12.sp, lineHeight = 14.sp,
                        textAlign = TextAlign.Center, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            WatchPill(if (active) uiString(R.string.watch_stop) else uiString(R.string.watch_start), if (active) JsosIcons.Stop else JsosIcons.Mic, state.can(kind)) {
                command(kind)
            }
        }
    }
}
