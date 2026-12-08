package com.jsos.design.phone.screens

import com.jsos.design.localization.uiString
import com.jsos.design.phone.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.components.EngineCard
import com.jsos.design.phone.components.Fact
import com.jsos.design.phone.components.JsosCard
import com.jsos.design.phone.components.JsosScaffold
import com.jsos.design.phone.components.JsosTab
import com.jsos.design.phone.components.NoteBox
import com.jsos.design.phone.components.PillButton
import com.jsos.design.phone.components.Segmented
import com.jsos.design.phone.components.StatusTone
import com.jsos.design.phone.components.ToggleCard
import com.jsos.design.phone.components.Waveform

/** A silent live microphone shows a flat baseline. */
internal fun levelBars(level: Int): List<Int> {
    val base = listOf(10, 18, 26, 14, 22, 8, 16, 24, 12, 20, 9)
    if (level <= 0) return List(base.size) { 2 }
    val scale = 0.25 + 0.75 * (level.coerceAtMost(100) / 100.0)
    return base.map { (it * scale).toInt().coerceAtLeast(3) }
}

@Composable
fun VoiceScreen(
    state: VoiceUiState,
    onTab: (JsosTab) -> Unit = {},
    actions: VoiceActions = VoiceActions(),
    visualLabel: String? = null,
    visualEnabled: Boolean = false,
    onVisualChange: (Boolean) -> Unit = {},
) {
    JsosScaffold(activeTab = JsosTab.Voice, onTab = onTab, subtitle = uiString(R.string.jsos_phone_voice)) {
        LiveTalkPanel(state.liveTalk, actions)
        visualLabel?.let { label ->
            ToggleCard(
                title = label,
                state = if (visualEnabled) uiString(R.string.jsos_phone_on) else uiString(R.string.jsos_phone_off),
                stateTone = if (visualEnabled) StatusTone.Ok else StatusTone.Off,
                hint = uiString(R.string.jsos_phone_face_hint),
                actions = {
                    PillButton(if (visualEnabled) uiString(R.string.jsos_phone_hide_face) else uiString(R.string.jsos_phone_show_face), onClick = { onVisualChange(!visualEnabled) })
                },
            )
        }
        PillButton(uiString(R.string.jsos_phone_go_chat), onClick = { onTab(JsosTab.Chat) })
        EngineCard(
            title = uiString(R.string.jsos_phone_speak_once),
            icon = JsosIcons.Voice,
            facts =
                listOf(
                    Fact("Status", state.engineStatus, tone = state.engineTone),
                    Fact(uiString(R.string.jsos_phone_model), state.engineModel, accent = true),
                    Fact(uiString(R.string.jsos_phone_action), uiString(R.string.jsos_phone_record_send), accent = true),
                ),
            onClick = actions.onListenOnce,
        )
        ToggleCard(
            title = "Agent Wake",
            state = if (state.wakeOn) uiString(R.string.jsos_phone_on) else uiString(R.string.jsos_phone_off),
            stateTone = if (state.wakeOn) StatusTone.Ok else StatusTone.Off,
            hint = state.wakeHint,
            actions = {
                PillButton(
                    if (state.wakeOn) uiString(R.string.jsos_phone_stop_wake) else uiString(R.string.jsos_phone_start_wake),
                    destructive = state.wakeOn,
                    onClick = if (state.wakeOn) actions.onStopWake else actions.onStartWake,
                )
            },
        )
        ToggleCard(
            title = uiString(R.string.jsos_phone_glasses_button),
            state = state.glassesState,
            stateTone = StatusTone.Off,
            actions = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Segmented(
                        options = listOf("COMMAND", "LIVE"),
                        selectedIndex = state.glassesMode.ordinal,
                        onSelect = { actions.onGlassesMode(GlassesMode.entries[it]) },
                    )
                }
            },
        )
        EngineCard(
            title = uiString(R.string.jsos_phone_read_replies),
            icon = JsosIcons.Tts,
            facts =
                listOf(
                    Fact(
                        uiString(R.string.jsos_phone_replies),
                        if (state.ttsOn) uiString(R.string.jsos_phone_text_voice) else uiString(R.string.jsos_phone_text_only),
                        tone = if (state.ttsOn) StatusTone.Ok else StatusTone.Off,
                    ),
                    Fact(uiString(R.string.jsos_phone_provider), state.ttsProvider, accent = true),
                    Fact(uiString(R.string.jsos_phone_action), if (state.ttsOn) uiString(R.string.jsos_phone_turn_off) else uiString(R.string.jsos_phone_turn_on), accent = true),
                ),
            onClick = actions.onToggleTts,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            actions.onOpenPlayback?.let { PillButton(uiString(R.string.jsos_phone_voice_output), modifier = Modifier.weight(1f), onClick = it) }
            actions.onOpenRecognition?.let { PillButton(uiString(R.string.jsos_phone_recognition_short), modifier = Modifier.weight(1f), onClick = it) }
        }
        NoteBox(state.note)
    }
}


@Composable
private fun LiveTalkPanel(talk: LiveTalkState, actions: VoiceActions) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    JsosCard(modifier = Modifier.fillMaxWidth(), emphasized = talk.live) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Live Talk", style = t.brand, color = c.text, modifier = Modifier.weight(1f))
                if (talk.live) Text("LIVE", style = t.monoChip, color = c.okInk)
            }
            Text(listOfNotNull(talk.output, talk.elapsed).joinToString(" · "), style = t.bodySmall, color = c.muted)
            if (talk.live) Waveform(bars = levelBars(talk.level))
            talk.transcript?.takeIf { it.isNotBlank() }?.let { Text(it, style = t.body, color = c.text) }
            PillButton(
                if (talk.live) uiString(R.string.jsos_phone_end_talk) else uiString(R.string.jsos_phone_start_talk),
                modifier = Modifier.fillMaxWidth(),
                selected = !talk.live,
                destructive = talk.live,
                onClick = if (talk.live) actions.onStopLive else actions.onStartLive,
            )
        }
    }
}
