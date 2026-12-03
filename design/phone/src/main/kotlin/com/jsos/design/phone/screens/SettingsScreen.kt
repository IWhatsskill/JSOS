package com.jsos.design.phone.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.LocalSelectPhoneWorld
import com.jsos.design.phone.PhoneColorWorld
import com.jsos.design.phone.components.ChoiceField
import com.jsos.design.phone.components.GatewayLinkCard
import com.jsos.design.phone.components.HudLinkCard
import com.jsos.design.phone.components.JsosCard
import com.jsos.design.phone.components.JsosScaffold
import com.jsos.design.phone.components.JsosTab
import com.jsos.design.phone.components.PillButton
import com.jsos.design.phone.components.RecognitionCard
import com.jsos.design.phone.components.ReplyModeCard
import com.jsos.design.phone.components.SectionLabel
import com.jsos.design.phone.components.SettingsRow
import com.jsos.design.phone.components.VoiceCard

enum class PhoneSettingsPage(val title: String) {
    Overview("Einstellungen"),
    Gateway("Gateway"),
    Hud("HUD Link"),
    HudNotifications("Benachrichtigungen"),
    Reply("Antwortmodus"),
    Tts("Vorlesen"),
    Recognition("Spracherkennung"),
    Appearance("Darstellung"),
    Status("Gerätestatus"),
}

private val hudMenuOptions = listOf(
    VoiceOption("classic", "Klassisch", "Menüleiste unter dem Chat"),
    VoiceOption("rokid", "Rokid", "Freies Home. Nach rechts zum App-Karussell wischen."),
    VoiceOption("jarvis", "Bogen", "Freie App-Symbole mit einem Bogen unter der Auswahl."),
)

private val hudLayoutOptions = listOf(
    VoiceOption("classic", "Ist-Stand", "Die gewohnte Ansicht auf der Brille"),
    VoiceOption("focus", "Fokus", "Die aktuelle Antwort in großer Schrift"),
    VoiceOption("dialog", "Dialog", "Fragen und Antworten im Zusammenhang"),
    VoiceOption("glance", "Freisicht", "Rahmenloser Gesprächsverlauf mit Frage und Antwort"),
    VoiceOption("rokid_chat", "Rokid Chat", "Frage und Antwort in einer gemeinsamen grünen Karte"),
)

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onTab: (JsosTab) -> Unit = {},
    actions: SettingsActions = SettingsActions(),
    voice: VoiceFormState? = null,
    voiceActions: VoiceCardActions = VoiceCardActions(),
    recognition: RecognitionFormState? = null,
    recognitionActions: RecognitionCardActions = RecognitionCardActions(),
    page: PhoneSettingsPage = PhoneSettingsPage.Overview,
    onPage: ((PhoneSettingsPage) -> Unit)? = null,
    weatherEnabled: Boolean? = null,
    onWeatherChange: (Boolean) -> Unit = {},
    hudLayout: String? = null,
    onHudLayoutChange: (String) -> Unit = {},
    hudMenuStyle: String? = null,
    onHudMenuStyleChange: (String) -> Unit = {},
    mapsAccess: (@Composable () -> Unit)? = null,
    hudNotifications: (@Composable () -> Unit)? = null,
    measurementAccess: (@Composable () -> Unit)? = null,
) {
    var localPage by rememberSaveable(page) { mutableStateOf(page) }
    val active = if (onPage == null) localPage else page
    val open = onPage ?: { target: PhoneSettingsPage -> localPage = target }
    JsosScaffold(
        activeTab = JsosTab.Settings,
        onTab = onTab,
        subtitle = active.title,
        scroll = active != PhoneSettingsPage.HudNotifications,
        headerTrailing = {
            if (active == PhoneSettingsPage.Overview) {
                Text(state.version, style = JsosPhoneTheme.typography.monoMeta, color = JsosPhoneTheme.colors.muted)
            } else {
                PillButton("Zurück", onClick = { open(if (active == PhoneSettingsPage.HudNotifications) PhoneSettingsPage.Hud else PhoneSettingsPage.Overview) })
            }
        },
    ) {
        when (active) {
            PhoneSettingsPage.Overview -> {
                val links =
                    listOfNotNull(
                        state.gateway?.let { PhoneSettingsPage.Gateway to it.status },
                        state.hud?.let { PhoneSettingsPage.Hud to it.status },
                    )
                SettingsGroup("Verbindungen", links, open)
                val audio =
                    listOfNotNull(
                        PhoneSettingsPage.Reply to if (state.replyMode == ReplyMode.Speak) "Text und Sprache" else "Nur Text",
                        voice?.let { PhoneSettingsPage.Tts to it.provider.title },
                        recognition?.let { form ->
                            PhoneSettingsPage.Recognition to (form.options.firstOrNull { it.id == form.choice }?.name ?: form.choice)
                        } ?: state.rows.firstOrNull { it.section == LANGUAGE_SECTION }?.let { PhoneSettingsPage.Recognition to it.title },
                    )
                SettingsGroup("Sprache", audio, open)
                SettingsGroup(
                    "System",
                    listOf(
                        PhoneSettingsPage.Appearance to JsosPhoneTheme.world.label,
                        PhoneSettingsPage.Status to "Watch und Diagnose",
                    ),
                    open,
                )
            }
            PhoneSettingsPage.Gateway -> state.gateway?.let { GatewayLinkCard(form = it, actions = actions) }
            PhoneSettingsPage.Hud -> {
                if (hudNotifications != null) {
                    SettingsRow(SettingsRowState(section = "HUD", title = "Benachrichtigungen", detail = "Apps für die Brille auswählen")) {
                        open(PhoneSettingsPage.HudNotifications)
                    }
                }
                measurementAccess?.invoke()
                state.hud?.let { HudLinkCard(form = it, actions = actions) }
            }
            PhoneSettingsPage.HudNotifications -> hudNotifications?.invoke()
            PhoneSettingsPage.Reply -> ReplyModeCard(mode = state.replyMode, onSelect = actions.onReplyMode)
            PhoneSettingsPage.Tts -> voice?.let { VoiceCard(form = it, actions = voiceActions) }
            PhoneSettingsPage.Recognition -> {
                recognition?.let { RecognitionCard(form = it, actions = recognitionActions) }
                if (state.languages.isNotEmpty()) {
                    JsosCard { ChoiceField("Sprache", state.language, state.languages, actions.onLanguage) }
                } else {
                    state.rows.filter { it.section == LANGUAGE_SECTION }.forEach { row ->
                        SettingsRow(row) { actions.onRow(row.section) }
                    }
                }
            }
            PhoneSettingsPage.Appearance -> {
                val select = LocalSelectPhoneWorld.current
                if (select != null) {
                    JsosCard {
                        ChoiceField(
                            label = "Farbstimmung",
                            value = JsosPhoneTheme.world.id,
                            options = PhoneColorWorld.entries.map { VoiceOption(it.id, it.label) },
                            onSelect = { select(PhoneColorWorld.fromId(it)) },
                        )
                    }
                }
                if (hudLayout != null) {
                    JsosCard {
                        ChoiceField(
                            label = "HUD-Ansicht",
                            value = hudLayout,
                            options = hudLayoutOptions,
                            onSelect = onHudLayoutChange,
                        )
                    }
                }
                if (weatherEnabled != null) {
                    JsosCard {
                        ChoiceField(
                            label = "Standortwetter",
                            value = if (weatherEnabled) "on" else "off",
                            options = listOf(
                                VoiceOption("off", "Aus"),
                                VoiceOption("on", "Ein", "Bei verbundener Brille auch mit gesperrtem Pixel: gerundeter Standort für Wetterdaten von Open-Meteo."),
                            ),
                            onSelect = { onWeatherChange(it == "on") },
                        )
                    }
                }
                if (hudMenuStyle != null) {
                    JsosCard {
                        ChoiceField(
                            label = "Menüstil",
                            value = hudMenuStyle,
                            options = hudMenuOptions,
                            onSelect = onHudMenuStyleChange,
                        )
                    }
                }
                mapsAccess?.invoke()
            }
            PhoneSettingsPage.Status -> state.rows.filterNot { it.section == LANGUAGE_SECTION }.forEach { row ->
                SettingsRow(row, onClick = if (row.section in STATUS_SECTIONS) null else ({ actions.onRow(row.section) }))
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    entries: List<Pair<PhoneSettingsPage, String>>,
    open: (PhoneSettingsPage) -> Unit,
) {
    if (entries.isEmpty()) return
    SectionLabel(title)
    entries.chunked(2).forEach { pair ->
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { (page, detail) ->
                JsosCard(
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 76.dp).clickable { open(page) },
                    emphasized = false,
                    padding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                page.title,
                                modifier = Modifier.weight(1f),
                                style = JsosPhoneTheme.typography.button,
                                color = JsosPhoneTheme.colors.text,
                            )
                            Icon(JsosIcons.ChevronRight, null, tint = JsosPhoneTheme.colors.accent, modifier = Modifier.padding(2.dp))
                        }
                        Text(detail, style = JsosPhoneTheme.typography.bodySmall, color = JsosPhoneTheme.colors.muted)
                    }
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

private const val LANGUAGE_SECTION = "VOICE MATRIX"
private val STATUS_SECTIONS = setOf("WATCH", "DEV ACCESS")
