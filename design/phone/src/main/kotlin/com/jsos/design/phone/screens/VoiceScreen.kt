package com.jsos.design.phone.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.uiString
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.R
import com.jsos.design.phone.components.JsosScaffold
import com.jsos.design.phone.components.JsosTab
import kotlin.math.sin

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
    muted: Boolean = false,
    onMute: (Boolean) -> Unit = {},
    stopPlayback: () -> Unit = {},
) {
    if (state.liveTalk.live) {
        val c = JsosPhoneTheme.colors
        val talk = state.liveTalk
        val micAction = uiString(if (muted) R.string.resume_input else R.string.pause_input)
        JsosScaffold(activeTab = JsosTab.Voice, onTab = onTab, subtitle = "Live Talk", scroll = false) {
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(talk.elapsed.orEmpty(), color = c.muted)
                TalkRibbon(talk.level, Modifier.height(176.dp))
                Text(
                    talk.transcript.orEmpty(),
                    style = JsosPhoneTheme.typography.cardTitle,
                    color = c.text,
                    textAlign = TextAlign.Center,
                )
            }
            Text(
                if (muted) micAction else readableVoice(talk.output),
                Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                color = c.mutedStrong,
            )
            Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                FilledIconButton(
                    onClick = { onMute(!muted) },
                    modifier = Modifier.size(56.dp),
                    colors =
                        IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (muted) c.accent else c.card,
                            contentColor = if (muted) c.onAccent else c.text,
                        ),
                ) {
                    Icon(JsosIcons.Mic, micAction)
                }
                OutlinedIconButton(border = BorderStroke(1.dp, c.muted), onClick = {
                    onTab(JsosTab.Chat)
                }, modifier = Modifier.size(56.dp)) {
                    Icon(JsosIcons.Chat, uiString(R.string.jsos_phone_go_chat), tint = c.text)
                }
                OutlinedIconButton(
                    border = BorderStroke(1.dp, c.muted),
                    onClick = stopPlayback,
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(JsosIcons.Speaker, uiString(R.string.jsos_phone_stop_reply), tint = c.text)
                }
                FilledIconButton(onClick = actions.onStopLive, modifier = Modifier.size(56.dp)) {
                    Icon(JsosIcons.HangUp, uiString(R.string.jsos_phone_end_talk))
                }
            }
        }
        return
    }
    var preferences by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    JsosScaffold(activeTab = JsosTab.Voice, onTab = onTab, subtitle = uiString(R.string.jsos_phone_voice)) {
        ConversationStage(
            "Live Talk",
            readableVoice(state.liveTalk.output),
            uiString(R.string.jsos_phone_start_talk),
            actions.onStartLive,
            level = 0,
        )
        state.liveTalk.transcript?.let { Text(it) }

        com.jsos.design.phone.components.OptionRow(uiString(R.string.jsos_phone_go_chat), JsosIcons.Chat) {
            onTab(JsosTab.Chat)
        }
        com.jsos.design.phone.components.OptionRow(
            uiString(R.string.jsos_phone_speak_once),
            JsosIcons.Mic,
            readableVoice(state.engineStatus),
            action = actions.onListenOnce,
        )
        com.jsos.design.phone.components.OptionRow(
            uiString(R.string.jsos_phone_settings),
            JsosIcons.Gear,
            checked = null,
        ) {
            preferences =
                !preferences
        }
        if (!preferences) return@JsosScaffold
        com.jsos.design.phone.components.OptionRow(
            "Agent Wake",
            JsosIcons.Voice,
            checked = state.wakeOn,
            action = if (state.wakeOn) actions.onStopWake else actions.onStartWake,
        )
        if (state.wakeHint.isNotBlank()) {
            Text(
                readableVoice(state.wakeHint),
                style = JsosPhoneTheme.typography.bodySmall,
                color = JsosPhoneTheme.colors.mutedStrong,
            )
        }
        com.jsos.design.phone.components.OptionRow(
            uiString(R.string.jsos_phone_read_replies),
            JsosIcons.Speaker,
            if (state.ttsOn) state.ttsProvider else null,
            checked = state.ttsOn,
            action = actions.onToggleTts,
        )
        actions.onOpenPlayback?.let {
            com.jsos.design.phone.components.OptionRow(
                uiString(R.string.jsos_phone_voice_output),
                JsosIcons.Tts,
                action = it,
            )
        }
        actions.onOpenRecognition?.let {
            com.jsos.design.phone.components.OptionRow(
                uiString(R.string.jsos_phone_recognition_short),
                JsosIcons.Wave,
                action = it,
            )
        }
        visualLabel?.let { label ->
            com.jsos.design.phone.components.OptionRow(label, JsosIcons.Eye, checked = visualEnabled) {
                onVisualChange(!visualEnabled)
            }
        }
        com.jsos.design.phone.components.DeckChoiceField(
            title = uiString(R.string.jsos_phone_glasses_button),
            icon = JsosIcons.Hud,
            choices =
                GlassesMode.entries.map {
                    com.jsos.design.phone.components.DeckChoice(
                        it.name,
                        readableVoice(it.name),
                        selected =
                            it == state.glassesMode,
                    )
                },
        ) { actions.onGlassesMode(GlassesMode.valueOf(it)) }
        Text(state.glassesState, style = JsosPhoneTheme.typography.bodySmall, color = JsosPhoneTheme.colors.mutedStrong)
        state.note.forEach {
            Text(
                readableVoice(it),
                style = JsosPhoneTheme.typography.bodySmall,
                color = JsosPhoneTheme.colors.mutedStrong,
            )
        }
    }
}

@Composable
private fun readableVoice(value: String): String {
    if (com.jsos.design.localization
            .uiLocale()
            .language != "de"
    ) {
        return value
    }
    return when (value) {
        "phone speaker" -> "Telefonlautsprecher"
        "Command" -> "Befehl"
        "READY" -> "Bereit"
        "MIC PERMISSION" -> "Mikrofon freigeben"
        "NO RECOGNISER" -> "Erkennung fehlt"
        "ERROR" -> "Fehler"
        "SENT" -> "Gesendet"
        "NO SPEECH" -> "Keine Sprache erkannt"
        "COMMAND" -> "Befehl"
        "ARMED · say an agent name first" -> "Sag den Namen eines Agenten."
        "NAME? · start with an agent name" -> "Sag zuerst den Namen eines Agenten."
        "LISTENING", "listening" -> "Ich höre zu"
        "connecting…" -> "Verbindung wird aufgebaut …"
        "assistant speaking" -> "Antwort läuft"
        "Say an agent name first. Continue speaking without repeating it." ->
            "Sag einmal den Namen des Agenten und sprich dann weiter."
        "Live Talk on the speaker: let the assistant finish, the microphone pauses meanwhile." ->
            "Beim Vorlesen über den Lautsprecher pausiert das Mikrofon."
        "Live Talk on a headset: speak while the assistant talks to interrupt." ->
            "Mit einem Headset kannst du die Antwort unterbrechen."
        else -> value
    }
}

/** The amplitude follows the current channel. Silence never simulates speech. */
@Composable
fun TalkRibbon(
    level: Int,
    modifier: Modifier = Modifier,
) {
    val ink = JsosPhoneTheme.colors.accentInk
    val gain = level.coerceIn(0, 100) / 100f
    Canvas(modifier.fillMaxWidth()) {
        repeat(13) { band ->
            val path = Path()
            for (i in 0..160) {
                val x = i / 160f
                val wave = sin(15f * x + band * .15f + gain) * sin(3.141593f * x)
                val y = .5f + wave * (.06f + .36f * gain) * (1f - band * .035f)
                if (i == 0) path.moveTo(0f, size.height * y) else path.lineTo(x * size.width, size.height * y)
            }
            drawPath(path, ink.copy(alpha = .85f - band * .05f), style = Stroke(width = .8.dp.toPx()))
        }
    }
}

/** Primary surface for a tool. Configuration and diagnostics live outside this panel. */
@Composable
fun ConversationStage(
    title: String,
    detail: String,
    action: String,
    onAction: () -> Unit,
    level: Int? = null,
    active: Boolean = false,
    icon: androidx.compose.ui.graphics.vector.ImageVector = JsosIcons.Voice,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    Column(
        Modifier.fillMaxWidth().padding(vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (level != null) {
            TalkRibbon(level, Modifier.height(122.dp))
        } else {
            Icon(icon, null, modifier = Modifier.size(52.dp), tint = c.accentInk)
        }
        Text(title, style = t.brand, color = c.text, textAlign = TextAlign.Center)
        if (detail.isNotBlank()) Text(detail, style = t.body, color = c.mutedStrong, textAlign = TextAlign.Center)
        androidx.compose.material3.Button(
            onClick = onAction,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            colors =
                androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = if (active) c.errorSoft else c.accent,
                ),
        ) {
            Icon(if (active) JsosIcons.HangUp else icon, null, tint = if (active) c.errorInk else c.onAccent)
            Text(
                action,
                Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                style = t.primaryButton,
                color = if (active) c.errorInk else c.onAccent,
            )
        }
    }
}
