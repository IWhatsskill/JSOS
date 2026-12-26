package com.jsos.design.phone.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import com.jsos.design.localization.UiLanguagePicker
import com.jsos.design.localization.uiString
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.LocalSelectPhoneWorld
import com.jsos.design.phone.PhoneColorWorld
import com.jsos.design.phone.R
import com.jsos.design.phone.components.ChoiceField
import com.jsos.design.phone.components.GatewayLinkCard
import com.jsos.design.phone.components.HudLinkCard
import com.jsos.design.phone.components.JsosCard
import com.jsos.design.phone.components.JsosScaffold
import com.jsos.design.phone.components.JsosTab
import com.jsos.design.phone.components.PillButton
import com.jsos.design.phone.components.RecognitionCard
import com.jsos.design.phone.components.ReplyModeCard
import com.jsos.design.phone.components.SettingsRow
import com.jsos.design.phone.components.VoiceCard

enum class PhoneSettingsPage(
    val titleRes: Int,
) {
    Overview(R.string.jsos_phone_settings),
    Gateway(R.string.jsos_phone_gateway),
    Hud(R.string.jsos_phone_hud_link),
    HudNotifications(R.string.jsos_phone_notifications),
    Reply(R.string.jsos_phone_reply_mode),
    Tts(R.string.jsos_phone_read_aloud),
    Recognition(R.string.jsos_phone_recognition),
    Appearance(R.string.jsos_phone_appearance),
    Status(R.string.jsos_phone_device_status),
}

data class PhoneSettingsLink(
    val title: String,
    val detail: String? = null,
    val icon: androidx.compose.ui.graphics.vector.ImageVector = JsosIcons.Gear,
    val checked: Boolean? = null,
    val onOpen: () -> Unit,
)

@Composable
private fun hudMenuOptions() =
    listOf(
        VoiceOption(
            "classic",
            uiString(R.string.jsos_phone_classic),
            uiString(R.string.jsos_phone_classic_description),
        ),
        VoiceOption("rokid", "Rokid", uiString(R.string.jsos_phone_rokid_description)),
        VoiceOption("jarvis", uiString(R.string.jsos_phone_arc), uiString(R.string.jsos_phone_arc_description)),
    )

@Composable
private fun hudLayoutOptions() =
    listOf(
        VoiceOption(
            "classic",
            uiString(R.string.jsos_phone_current_layout),
            uiString(R.string.jsos_phone_current_layout_description),
        ),
        VoiceOption("focus", uiString(R.string.jsos_phone_focus), uiString(R.string.jsos_phone_focus_description)),
        VoiceOption("dialog", uiString(R.string.jsos_phone_dialog), uiString(R.string.jsos_phone_dialog_description)),
        VoiceOption("glance", uiString(R.string.jsos_phone_glance), uiString(R.string.jsos_phone_glance_description)),
        VoiceOption("rokid_chat", "Rokid Chat", uiString(R.string.jsos_phone_rokid_chat_description)),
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
    uiLanguageTag: String = "",
    onUiLanguageChange: (String) -> Unit = {},
    diagnostics: (@Composable () -> Unit)? = null,
    toolSettings: List<PhoneSettingsLink> = emptyList(),
    readingOptions: List<PhoneSettingsLink> = emptyList(),
    audioOptions: @Composable (String) -> Unit = {},
) {
    var localPage by rememberSaveable(page) { mutableStateOf(page) }
    val active = if (onPage == null) localPage else page
    val open = onPage ?: { target: PhoneSettingsPage -> localPage = target }
    JsosScaffold(
        activeTab = JsosTab.Settings,
        onTab = onTab,
        subtitle = uiString(active.titleRes),
        scroll = active != PhoneSettingsPage.HudNotifications,
        headerTrailing = {
            if (active == PhoneSettingsPage.Overview) {
                androidx.compose.material3.IconButton(onClick = { onTab(JsosTab.Chat) }) {
                    Icon(JsosIcons.Chat, uiString(R.string.jsos_phone_go_chat), tint = JsosPhoneTheme.colors.text)
                }
            } else {
                PillButton(uiString(R.string.jsos_phone_back), onClick = {
                    open(
                        if (active ==
                            PhoneSettingsPage.HudNotifications
                        ) {
                            PhoneSettingsPage.Hud
                        } else {
                            PhoneSettingsPage.Overview
                        },
                    )
                })
            }
        },
    ) {
        when (active) {
            PhoneSettingsPage.Overview -> {
                var query by rememberSaveable { mutableStateOf("") }
                com.jsos.design.phone.components
                    .CoreSearch(query, uiString(R.string.jsos_phone_search)) { query = it }
                val links =
                    listOfNotNull(
                        state.gateway?.let { settingsLink(PhoneSettingsPage.Gateway, it.status, open) },
                        state.hud?.let {
                            settingsLink(PhoneSettingsPage.Hud, it.status, open)
                        },
                    )
                SettingsGroup(uiString(R.string.jsos_phone_connections), query, links)
                val recognitionLabel =
                    recognition?.let { form ->
                        form.options.firstOrNull { it.id == form.choice }?.name ?: form.choice
                    } ?: state.rows.firstOrNull { it.section == LANGUAGE_SECTION }?.title
                val audio =
                    listOfNotNull(
                        PhoneSettingsLink(
                            uiString(R.string.jsos_phone_read_replies),
                            icon = JsosIcons.Speaker,
                            checked =
                                state.replyMode == ReplyMode.Speak,
                        ) {
                            actions.onReplyMode(
                                if (state.replyMode ==
                                    ReplyMode.Speak
                                ) {
                                    ReplyMode.Text
                                } else {
                                    ReplyMode.Speak
                                },
                            )
                        },
                        voice?.let { settingsLink(PhoneSettingsPage.Tts, it.provider.title, open) },
                    ) + readingOptions +
                        listOfNotNull(
                            recognitionLabel?.let { settingsLink(PhoneSettingsPage.Recognition, it, open) },
                        )
                SettingsGroup(uiString(R.string.jsos_phone_speech), query, audio)
                audioOptions(query)
                SettingsGroup(uiString(R.string.jsos_phone_tools), query, toolSettings)
                SettingsGroup(
                    uiString(R.string.jsos_phone_system),
                    query,
                    listOf(
                        settingsLink(
                            PhoneSettingsPage.Appearance,
                            uiString(R.string.jsos_phone_appearance_settings_summary),
                            open,
                        ),
                        settingsLink(
                            PhoneSettingsPage.Status,
                            uiString(R.string.jsos_phone_permissions_and_diagnostics),
                            open,
                        ),
                    ),
                )
                Text(state.version, style = JsosPhoneTheme.typography.bodySmall, color = JsosPhoneTheme.colors.muted)
            }
            PhoneSettingsPage.Gateway -> state.gateway?.let { GatewayLinkCard(form = it, actions = actions) }
            PhoneSettingsPage.Hud -> {
                state.hud?.let { HudLinkCard(form = it, actions = actions) }
                if (hudNotifications != null) {
                    SettingsRow(
                        SettingsRowState(
                            section = "HUD",
                            title = uiString(R.string.jsos_phone_notifications),
                            detail = uiString(R.string.jsos_phone_choose_glasses_apps),
                        ),
                    ) {
                        open(PhoneSettingsPage.HudNotifications)
                    }
                }
                measurementAccess?.invoke()
            }
            PhoneSettingsPage.HudNotifications -> hudNotifications?.invoke()
            PhoneSettingsPage.Reply -> ReplyModeCard(mode = state.replyMode, onSelect = actions.onReplyMode)
            PhoneSettingsPage.Tts -> voice?.let { VoiceCard(form = it, actions = voiceActions) }
            PhoneSettingsPage.Recognition -> {
                recognition?.let { RecognitionCard(form = it, actions = recognitionActions) }
                if (state.languages.isNotEmpty()) {
                    JsosCard {
                        ChoiceField(
                            uiString(R.string.jsos_phone_speech_language),
                            state.language,
                            state.languages,
                            actions.onLanguage,
                        )
                    }
                } else {
                    state.rows.filter { it.section == LANGUAGE_SECTION }.forEach { row ->
                        SettingsRow(row) { actions.onRow(row.section) }
                    }
                }
            }
            PhoneSettingsPage.Appearance -> {
                JsosCard { UiLanguagePicker(selectedTag = uiLanguageTag, onSelected = onUiLanguageChange) }
                val select = LocalSelectPhoneWorld.current
                if (select != null) {
                    JsosCard {
                        ChoiceField(
                            label = uiString(R.string.jsos_phone_theme),
                            value = JsosPhoneTheme.world.id,
                            options = PhoneColorWorld.entries.map { VoiceOption(it.id, it.label) },
                            onSelect = { select(PhoneColorWorld.fromId(it)) },
                        )
                    }
                }
                if (hudLayout != null) {
                    JsosCard {
                        ChoiceField(
                            label = uiString(R.string.jsos_phone_hud_layout),
                            value = hudLayout,
                            options = hudLayoutOptions(),
                            onSelect = onHudLayoutChange,
                        )
                    }
                }
                if (weatherEnabled != null) {
                    JsosCard {
                        ChoiceField(
                            label = uiString(R.string.jsos_phone_local_weather),
                            value = if (weatherEnabled) "on" else "off",
                            options =
                                listOf(
                                    VoiceOption("off", uiString(R.string.jsos_phone_off)),
                                    VoiceOption(
                                        "on",
                                        uiString(R.string.jsos_phone_on),
                                        uiString(R.string.jsos_phone_weather_description),
                                    ),
                                ),
                            onSelect = { onWeatherChange(it == "on") },
                        )
                    }
                }
                if (hudMenuStyle != null) {
                    JsosCard {
                        ChoiceField(
                            label = uiString(R.string.jsos_phone_menu_style),
                            value = hudMenuStyle,
                            options = hudMenuOptions(),
                            onSelect = onHudMenuStyleChange,
                        )
                    }
                }
                mapsAccess?.invoke()
            }
            PhoneSettingsPage.Status -> {
                if (diagnostics != null) {
                    diagnostics()
                } else {
                    state.rows.filterNot { it.section == LANGUAGE_SECTION }.forEach { row ->
                        SettingsRow(
                            row,
                            onClick =
                                if (row.section in
                                    STATUS_SECTIONS
                                ) {
                                    null
                                } else {
                                    ({ actions.onRow(row.section) })
                                },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun settingsLink(
    page: PhoneSettingsPage,
    detail: String,
    onOpen: (PhoneSettingsPage) -> Unit,
) = PhoneSettingsLink(
    uiString(page.titleRes),
    detail,
    when (page) {
        PhoneSettingsPage.Gateway -> JsosIcons.Link
        PhoneSettingsPage.Hud, PhoneSettingsPage.HudNotifications -> JsosIcons.Hud
        PhoneSettingsPage.Reply -> JsosIcons.Chat
        PhoneSettingsPage.Tts -> JsosIcons.Tts
        PhoneSettingsPage.Recognition -> JsosIcons.Mic
        PhoneSettingsPage.Appearance -> JsosIcons.Settings
        PhoneSettingsPage.Status -> JsosIcons.Wave
        PhoneSettingsPage.Overview -> JsosIcons.Gear
    },
) { onOpen(page) }

@Composable
private fun SettingsGroup(
    title: String,
    query: String,
    entries: List<PhoneSettingsLink>,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    val visible =
        entries.filter {
            listOfNotNull(title, it.title, it.detail).any { value ->
                value.contains(query.trim(), true)
            }
        }
    if (visible.isEmpty()) return
    androidx.compose.material3.HorizontalDivider(color = c.borderSubtle)
    Text(title, style = t.sectionLabel, color = c.mutedStrong, modifier = Modifier.padding(top = 8.dp))
    visible.forEach { entry ->
        if (entry.checked != null) {
            com.jsos.design.phone.components.OptionRow(
                entry.title,
                entry.icon,
                checked = entry.checked,
                action = entry.onOpen,
            )
            return@forEach
        }
        Row(
            Modifier
                .fillMaxWidth()
                .defaultMinSize(
                    minHeight = 44.dp,
                ).clickable(onClick = entry.onOpen)
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(entry.icon, null, tint = c.text, modifier = Modifier.size(22.dp))
            val long = (entry.detail?.length ?: 0) > 20
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Text(entry.title, style = t.body, color = c.text)
                if (long) Text(entry.detail.orEmpty(), style = t.bodySmall, color = c.muted)
            }
            if (entry.detail?.lowercase() in setOf("online", "verbunden", "connected", "offline")) {
                val online = entry.detail?.lowercase() in setOf("online", "verbunden", "connected")
                com.jsos.design.phone.components
                    .Dot(if (online) c.ok else c.muted)
            }
            if (!long) {
                entry.detail?.let {
                    Text(
                        it,
                        style = t.bodySmall,
                        color = c.mutedStrong,
                        modifier = Modifier.weight(.72f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    )
                }
            }
            Icon(JsosIcons.ChevronRight, null, tint = c.muted, modifier = Modifier.size(16.dp))
        }
    }
}

private const val LANGUAGE_SECTION = "VOICE MATRIX"
private val STATUS_SECTIONS = setOf("WATCH", "DEV ACCESS")
