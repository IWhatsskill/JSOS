package com.jsos.design.phone.screens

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
    JsosScaffold(activeTab = JsosTab.Voice, onTab = onTab, subtitle = "Voice") {
        LiveTalkPanel(state.liveTalk, actions)
        visualLabel?.let { label ->
            ToggleCard(
                title = label,
                state = if (visualEnabled) "AN" else "AUS",
                stateTone = if (visualEnabled) StatusTone.Ok else StatusTone.Off,
                hint = "Gesicht auf der Brille bei Live Talk und vorgelesenen Chatantworten",
                actions = {
                    PillButton(if (visualEnabled) "Ausblenden" else "Einblenden", onClick = { onVisualChange(!visualEnabled) })
                },
            )
        }
        PillButton("Zum Chat", onClick = { onTab(JsosTab.Chat) })
        EngineCard(
            title = "Einmal sprechen",
            icon = JsosIcons.Voice,
            facts =
                listOf(
                    Fact("Status", state.engineStatus, tone = state.engineTone),
                    Fact("Model", state.engineModel, accent = true),
                    Fact("Aktion", "Aufnehmen und senden", accent = true),
                ),
            onClick = actions.onListenOnce,
        )
        ToggleCard(
            title = "Agent Wake",
            state = if (state.wakeOn) "ON" else "OFF",
            stateTone = if (state.wakeOn) StatusTone.Ok else StatusTone.Off,
            hint = state.wakeHint,
            actions = {
                PillButton(
                    if (state.wakeOn) "STOP WAKE" else "START WAKE",
                    destructive = state.wakeOn,
                    onClick = if (state.wakeOn) actions.onStopWake else actions.onStartWake,
                )
            },
        )
        ToggleCard(
            title = "Brillentaste",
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
            title = "Antworten vorlesen",
            icon = JsosIcons.Tts,
            facts =
                listOf(
                    Fact(
                        "Replies",
                        if (state.ttsOn) "SPEAK" else "TEXT",
                        tone = if (state.ttsOn) StatusTone.Ok else StatusTone.Off,
                    ),
                    Fact("Provider", state.ttsProvider, accent = true),
                    Fact("Aktion", if (state.ttsOn) "Ausschalten" else "Einschalten", accent = true),
                ),
            onClick = actions.onToggleTts,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            actions.onOpenPlayback?.let { PillButton("Stimme & Ausgabe", modifier = Modifier.weight(1f), onClick = it) }
            actions.onOpenRecognition?.let { PillButton("Erkennung", modifier = Modifier.weight(1f), onClick = it) }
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
                if (talk.live) "Gespräch beenden" else "Gespräch starten",
                modifier = Modifier.fillMaxWidth(),
                selected = !talk.live,
                destructive = talk.live,
                onClick = if (talk.live) actions.onStopLive else actions.onStartLive,
            )
        }
    }
}
