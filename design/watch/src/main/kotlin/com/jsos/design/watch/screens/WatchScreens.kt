package com.jsos.design.watch.screens

import com.jsos.design.watch.R
import com.jsos.design.localization.uiString

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Text
import com.jsos.design.icons.JsosIcons
import com.jsos.design.watch.JsosWatchTheme
import com.jsos.design.watch.components.ActionButton
import com.jsos.design.watch.components.StatusLine
import com.jsos.design.watch.components.StopPill
import com.jsos.design.watch.components.TalkRing
import com.jsos.design.watch.components.WatchCaption
import com.jsos.design.watch.components.WatchScaffold
import com.jsos.design.watch.components.WatchStatus
import com.jsos.design.watch.components.WatchTitle

/** Home: session and model, the big status, Talk / HUD, one status line. */
@Composable
fun WatchHomeScreen(state: WatchHomeState) {
    WatchScaffold {
        WatchTitle("${state.session} · ${state.model}")
        WatchStatus(label = state.status, tone = state.statusTone)
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            ActionButton(label = uiString(R.string.watch_talk), icon = JsosIcons.Voice, selected = state.talkSelected)
            ActionButton(label = "HUD", icon = JsosIcons.Hud, selected = !state.talkSelected)
        }
        StatusLine(state.chips.map { it.label to it.tone })
    }
}

/** Live Talk: the listening ring, the state word, the running transcript, Stop. */
@Composable
fun WatchTalkScreen(state: WatchTalkState) {
    WatchScaffold(verticalPadding = 14.dp) {
        WatchTitle(state.title)
        TalkRing()
        Text(state.stateLabel, style = JsosWatchTheme.typography.listening, color = JsosWatchTheme.colors.accent)
        WatchCaption(state.transcript)
        StopPill()
    }
}
