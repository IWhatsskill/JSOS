package com.jsos.design.phone.components

import com.jsos.design.localization.uiString
import com.jsos.design.phone.R
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.phone.JsosPhoneSpacing
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.screens.GatewayFormState
import com.jsos.design.phone.screens.HudCarrier
import com.jsos.design.phone.screens.HudLinkFormState
import com.jsos.design.phone.screens.RecognitionCardActions
import com.jsos.design.phone.screens.RecognitionFormState
import com.jsos.design.phone.screens.ReplyMode
import com.jsos.design.phone.screens.SettingsActions
import com.jsos.design.phone.screens.SettingsRowState
import com.jsos.design.phone.screens.VoiceCardActions
import com.jsos.design.phone.screens.VoiceFormState
import com.jsos.design.phone.screens.VoiceOption
import com.jsos.design.phone.screens.VoiceProvider

@Composable
fun SettingsRow(
    row: SettingsRowState,
    onClick: (() -> Unit)? = null,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    JsosCard(
        emphasized = row.emphasized,
        modifier = Modifier.defaultMinSize(minHeight = 68.dp).then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    row.section,
                    style = t.monoMeta.copy(letterSpacing = t.sectionLabel.letterSpacing),
                    color = c.accentInk,
                )
                Text(row.title, style = t.cardTitle.copy(fontSize = t.primaryButton.fontSize), color = c.text)
                Text(
                    row.detail,
                    style = t.monoChip.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal),
                    color = c.muted,
                )
            }
            row.status?.let { (label, tone) -> ReadyChip(label = label, tone = tone) }
            if (onClick != null) {
                Icon(JsosIcons.ChevronRight, contentDescription = null, tint = c.muted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * HUD LINK card: Rokid developer keys (encrypted by Core), the carrier, and the pairing actions -
 * a BLE scan with the found glasses to tap, or the Hi Rokid authorization. Never shows a full
 * address or serial.
 */
@Composable
fun HudLinkCard(
    form: HudLinkFormState,
    actions: SettingsActions = SettingsActions(),
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    JsosCard(emphasized = true) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    uiString(R.string.jsos_phone_hud_link),
                    style = t.monoMeta.copy(letterSpacing = t.sectionLabel.letterSpacing),
                    color = c.accentInk,
                )
                Text(uiString(R.string.jsos_phone_rokid_glasses), style = t.cardTitle.copy(fontSize = t.primaryButton.fontSize), color = c.text)
            }
            ReadyChip(label = form.status, tone = form.tone)
        }
        Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(form.detail, style = t.monoMeta, color = c.muted)
            if (form.editingKeys) {
                // Both keys stay masked while typing; SHOW reveals them on purpose only.
                JsosTextField(
                    value = form.accessKey,
                    onValueChange = actions.onAccessKeyChange,
                    label = uiString(R.string.jsos_phone_access_key),
                    placeholder = uiString(R.string.jsos_phone_access_key),
                    secret = !form.keysRevealed,
                    keyboardType = KeyboardType.Password,
                )
                JsosTextField(
                    value = form.clientSecret,
                    onValueChange = actions.onClientSecretChange,
                    label = uiString(R.string.jsos_phone_client_secret),
                    placeholder = uiString(R.string.jsos_phone_client_secret),
                    secret = !form.keysRevealed,
                    keyboardType = KeyboardType.Password,
                )
                FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PillButton(
                        label = if (form.keysRevealed) uiString(R.string.jsos_phone_hide) else uiString(R.string.jsos_phone_show),
                        onClick = actions.onToggleKeysVisible,
                    )
                    PillButton(
                        label = uiString(R.string.jsos_phone_save_keys),
                        selected = true,
                        onClick = actions.onSaveCredentials,
                    )
                    if (form.credentialsSaved) PillButton(label = uiString(R.string.jsos_phone_cancel), onClick = actions.onCancelKeys)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        uiString(R.string.jsos_phone_saved_keys),
                        style = t.monoMeta,
                        color = c.muted,
                        modifier = Modifier.weight(1f),
                    )
                    PillButton(label = uiString(R.string.jsos_phone_change_keys), onClick = actions.onEditKeys)
                }
            }
            ChoiceField(
                label = uiString(R.string.jsos_phone_connection),
                value = form.carrier.name,
                options = HudCarrier.entries.map { VoiceOption(it.name, it.label) },
                onSelect = { id -> HudCarrier.entries.firstOrNull { it.name == id }?.let(actions.onCarrier) },
            )
            when (form.carrier) {
                HudCarrier.Direct -> {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton(
                            label = if (form.scanning) uiString(R.string.jsos_phone_stop_scan) else uiString(R.string.jsos_phone_scan),
                            modifier = Modifier.weight(1f),
                            selected = !form.scanning,
                            onClick = if (form.scanning) actions.onStopScan else actions.onScan,
                        )
                        if (form.canReconnect && !form.connected) {
                            PillButton(
                                label = uiString(R.string.jsos_phone_reconnect),
                                modifier = Modifier.weight(1f),
                                onClick = actions.onReconnect,
                            )
                        }
                    }
                    form.devices.forEach { device ->
                        PillButton(
                            label = uiString(R.string.jsos_phone_pair_device, device.name, device.id),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { actions.onPair(device) },
                        )
                    }
                }
                HudCarrier.HiRokid ->
                    PillButton(
                        label = if (form.hiRokidInstalled) uiString(R.string.jsos_phone_authorize_hirokid) else uiString(R.string.jsos_phone_hiroki_not_installed),
                        modifier = Modifier.fillMaxWidth(),
                        selected = form.hiRokidInstalled,
                        onClick = { if (form.hiRokidInstalled) actions.onHiRokid() },
                    )
            }
            if (form.canDeploy || form.deploying) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(
                        label = uiString(R.string.jsos_phone_start_hud),
                        modifier = Modifier.weight(1f),
                        onClick = actions.onStartHud,
                    )
                    PillButton(
                        label = if (form.deploying) uiString(R.string.jsos_phone_stop_waiting) else uiString(R.string.jsos_phone_install_hud),
                        modifier = Modifier.weight(1f),
                        onClick = if (form.deploying) actions.onCancelInstallHud else actions.onInstallHud,
                    )
                }
            } else {
                HudActionAvailability(
                    title = uiString(R.string.jsos_phone_hud_deployment_actions),
                    reason = uiString(
                        when {
                            form.carrier == HudCarrier.Direct -> R.string.jsos_phone_hud_deploy_use_hi_rokid
                            !form.hiRokidInstalled -> R.string.jsos_phone_hud_deploy_install_hi_rokid
                            else -> R.string.jsos_phone_hud_deploy_connect_hi_rokid
                        },
                    ),
                )
            }
            form.deploymentMessage?.let { Text(it, color = JsosPhoneTheme.colors.text, style = JsosPhoneTheme.typography.bodySmall) }
            PillButton(
                label = uiString(R.string.jsos_phone_setting_with_state, uiString(R.string.jsos_phone_wake_on_stream), if (form.wakeOnStream) uiString(R.string.jsos_phone_on) else uiString(R.string.jsos_phone_off)),
                modifier = Modifier.fillMaxWidth(),
                selected = form.wakeOnStream,
                onClick = { actions.onWakeOnStream(!form.wakeOnStream) },
            )
            PillButton(
                label = uiString(R.string.jsos_phone_setting_with_state, uiString(R.string.jsos_phone_dark_hud_voice), if (form.darkHudVoice) uiString(R.string.jsos_phone_on) else uiString(R.string.jsos_phone_off)),
                modifier = Modifier.fillMaxWidth(),
                selected = form.darkHudVoice,
                onClick = { actions.onDarkHudVoice(!form.darkHudVoice) },
            )
            if (form.darkHudVoice) {
                Text(
                    uiString(R.string.jsos_phone_dark_hud_hint),
                    style = t.monoMeta,
                    color = c.muted,
                )
            }
            form.brightness?.let { level ->
                ChoiceField(
                    label = uiString(R.string.jsos_phone_brightness),
                    value = level.toString(),
                    options = (0..form.brightnessMax).map { VoiceOption(it.toString(), it.toString()) },
                    onSelect = { it.toIntOrNull()?.let(actions.onBrightness) },
                )
            } ?: HudActionAvailability(
                title = uiString(R.string.jsos_phone_brightness),
                reason = uiString(
                    if (form.carrier == HudCarrier.HiRokid) R.string.jsos_phone_hud_brightness_use_direct
                    else R.string.jsos_phone_hud_brightness_no_value,
                ),
            )
            if (form.connected) {
                PillButton(
                    label = uiString(R.string.jsos_phone_disconnect),
                    modifier = Modifier.fillMaxWidth(),
                    destructive = true,
                    onClick = actions.onHudDisconnect,
                )
            }
            if (form.canForget) {
                // 2.x asks first ("Clear pairing data?"); here the second tap confirms.
                var confirm by remember { mutableStateOf(false) }
                PillButton(
                    label = if (confirm) uiString(R.string.jsos_phone_tap_again_forget) else uiString(R.string.jsos_phone_forget_glasses),
                    modifier = Modifier.fillMaxWidth(),
                    destructive = true,
                    onClick = {
                        if (confirm) actions.onForget()
                        confirm = !confirm
                    },
                )
            } else {
                HudActionAvailability(
                    title = uiString(R.string.jsos_phone_forget_glasses),
                    reason = uiString(
                        if (form.carrier == HudCarrier.HiRokid) R.string.jsos_phone_hud_forget_use_direct
                        else R.string.jsos_phone_hud_no_direct_pairing,
                    ),
                )
            }
        }
    }
}

@Composable
private fun HudActionAvailability(title: String, reason: String) {
    val colors = JsosPhoneTheme.colors
    val typography = JsosPhoneTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = typography.monoMeta, color = colors.text)
        Text(reason, style = typography.bodySmall, color = colors.muted)
    }
}

/** REPLIES card: TEXT shows the agent's replies, SPEAK also reads replies to this device aloud. */
@Composable
fun ReplyModeCard(
    mode: ReplyMode,
    onSelect: (ReplyMode) -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    JsosCard {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                uiString(R.string.jsos_phone_replies),
                style = t.monoMeta.copy(letterSpacing = t.sectionLabel.letterSpacing),
                color = c.accentInk,
            )
            Text(uiString(R.string.jsos_phone_agent_replies), style = t.cardTitle.copy(fontSize = t.primaryButton.fontSize), color = c.text)
            Text(
                if (mode == ReplyMode.Speak) uiString(R.string.jsos_phone_text_plus_audio) else uiString(R.string.jsos_phone_text_only),
                style = t.monoChip.copy(fontWeight = FontWeight.Normal),
                color = c.muted,
            )
        }
        ChoiceField(
            label = uiString(R.string.jsos_phone_replies),
            value = mode.name,
            options = listOf(VoiceOption(ReplyMode.Text.name, uiString(R.string.jsos_phone_text_only)), VoiceOption(ReplyMode.Speak.name, uiString(R.string.jsos_phone_text_voice))),
            onSelect = { id -> ReplyMode.entries.firstOrNull { it.name == id }?.let(onSelect) },
        )
    }
}

/** SYSTEM LINK card with the editable gateway host and token, status chip and the link actions. */
@Composable
fun GatewayLinkCard(
    form: GatewayFormState,
    actions: SettingsActions = SettingsActions(),
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    JsosCard(emphasized = true) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    uiString(R.string.jsos_phone_system_link),
                    style = t.monoMeta.copy(letterSpacing = t.sectionLabel.letterSpacing),
                    color = c.accentInk,
                )
                Text(uiString(R.string.jsos_phone_openclaw_gateway), style = t.cardTitle.copy(fontSize = t.primaryButton.fontSize), color = c.text)
            }
            ReadyChip(label = form.status, tone = form.tone)
        }
        Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            JsosTextField(
                value = form.host,
                onValueChange = actions.onHostChange,
                label = uiString(R.string.jsos_phone_host),
                placeholder = uiString(R.string.jsos_phone_host_hint),
                keyboardType = KeyboardType.Uri,
            )
            JsosTextField(
                value = form.token,
                onValueChange = actions.onTokenChange,
                label = uiString(R.string.jsos_phone_token),
                placeholder = uiString(R.string.jsos_phone_gateway_token),
                secret = true,
                keyboardType = KeyboardType.Password,
            )
            form.alternateChatName?.let { alternate ->
                ChoiceField(
                    label = uiString(R.string.jsos_phone_chat_names),
                    value = if (form.useChatAlias) "alias" else "gateway",
                    options = listOf(VoiceOption("gateway", uiString(R.string.jsos_phone_from_gateway)), VoiceOption("alias", alternate)),
                    onSelect = { actions.onChatAlias(it == "alias") },
                )
            }
            Text(uiString(R.string.jsos_phone_device_transport, form.deviceId, form.transport), style = t.monoMeta, color = c.muted)
            // A refused list keeps the old one on screen; this says why (2.x).
            form.sessionList?.let { reason -> Text(uiString(R.string.jsos_phone_session_list, reason), style = t.monoMeta, color = c.warnInk) }
            form.retry?.let { retry ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(retry, style = t.monoMeta, color = c.muted, modifier = Modifier.weight(1f))
                    PillButton(label = uiString(R.string.jsos_phone_retry_now), onClick = actions.onRetryNow)
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(
                    label = uiString(R.string.jsos_phone_save_connect),
                    modifier = Modifier.weight(1f),
                    selected = true,
                    onClick = actions.onSave,
                )
                if (form.connected) {
                    PillButton(label = uiString(R.string.jsos_phone_disconnect), destructive = true, onClick = actions.onDisconnect)
                }
            }
        }
    }
}

/**
 * VOICE card: who reads replies aloud. DEVICE needs nothing; ELEVENLABS and OPENAI take the
 * user's own API key (masked, never shown once saved), a voice and for OpenAI a model.
 */
@Composable
fun VoiceCard(
    form: VoiceFormState,
    actions: VoiceCardActions = VoiceCardActions(),
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    JsosCard {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                uiString(R.string.jsos_phone_voice_caps),
                style = t.monoMeta.copy(letterSpacing = t.sectionLabel.letterSpacing),
                color = c.accentInk,
            )
            Text(uiString(R.string.jsos_phone_reading_voice), style = t.cardTitle.copy(fontSize = t.primaryButton.fontSize), color = c.text)
            Text(form.status, style = t.monoChip.copy(fontWeight = FontWeight.Normal), color = c.muted)
        }
        ChoiceField(
            label = uiString(R.string.jsos_phone_provider),
            value = form.provider.name,
            options = VoiceProvider.entries.map { VoiceOption(it.name, it.title) },
            onSelect = { id -> VoiceProvider.entries.firstOrNull { it.name == id }?.let(actions.onProvider) },
        )
        if (form.outputs.isNotEmpty() || form.speeds.isNotEmpty()) {
            // Both take effect at once, for every voice.
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (form.outputs.isNotEmpty()) {
                    Box(modifier = Modifier.weight(1f)) {
                        ChoiceField(uiString(R.string.jsos_phone_output), form.output, form.outputs.map { VoiceOption(it, it) }, actions.onOutput)
                    }
                }
                if (form.speeds.isNotEmpty()) {
                    Box(modifier = Modifier.weight(1f)) {
                        ChoiceField(uiString(R.string.jsos_phone_speed), form.speed, form.speeds.map { VoiceOption(it, it) }, actions.onSpeed)
                    }
                }
            }
        }
        if (form.provider != VoiceProvider.Device) {
            Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                JsosTextField(
                    value = form.apiKey,
                    onValueChange = actions.onKeyChange,
                    label = uiString(R.string.jsos_phone_api_key),
                    placeholder = if (form.keyStored) uiString(R.string.jsos_phone_stored_key) else uiString(R.string.jsos_phone_provider_key, form.provider.title),
                    secret = true,
                    keyboardType = KeyboardType.Password,
                )
                if (form.models.isNotEmpty()) {
                    ChoiceField(
                        label = uiString(R.string.jsos_phone_model_caps),
                        value = form.model,
                        options = form.models.map { VoiceOption(it, it) },
                        onSelect = actions.onModel,
                    )
                }
                if (form.voices.isNotEmpty()) {
                    ChoiceField(
                        label = uiString(R.string.jsos_phone_voice_caps),
                        value = form.voiceId,
                        options = form.voices,
                        onSelect = actions.onVoice,
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (form.canLoadVoices) PillButton(label = uiString(R.string.jsos_phone_load_voices), onClick = actions.onLoadVoices)
                    PillButton(
                        label = uiString(R.string.jsos_phone_save),
                        modifier = Modifier.weight(1f),
                        selected = form.dirty,
                        onClick = actions.onSave,
                    )
                }
            }
        } else if (form.dirty) {
            PillButton(
                label = uiString(R.string.jsos_phone_save),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                selected = true,
                onClick = actions.onSave,
            )
        }
    }
}

/**
 * RECOGNITION card: who turns speech into text - the phone, OpenAI, ElevenLabs or one an
 * extension adds. A cloud recogniser takes its key here; the user's own words help it hear names.
 */
@Composable
fun RecognitionCard(
    form: RecognitionFormState,
    actions: RecognitionCardActions = RecognitionCardActions(),
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    JsosCard {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                uiString(R.string.jsos_phone_recognition_caps),
                style = t.monoMeta.copy(letterSpacing = t.sectionLabel.letterSpacing),
                color = c.accentInk,
            )
            Text(uiString(R.string.jsos_phone_speech_to_text), style = t.cardTitle.copy(fontSize = t.primaryButton.fontSize), color = c.text)
            Text(form.status, style = t.monoChip.copy(fontWeight = FontWeight.Normal), color = c.muted)
        }
        ChoiceField(uiString(R.string.jsos_phone_provider), form.choice, form.options, actions.onChoice)
        Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (form.needsKey) {
                JsosTextField(
                    value = form.apiKey,
                    onValueChange = actions.onKeyChange,
                    label = uiString(R.string.jsos_phone_api_key),
                    placeholder = if (form.keyStored) uiString(R.string.jsos_phone_stored_key) else uiString(R.string.jsos_phone_provider_key, form.keyFor),
                    secret = true,
                    keyboardType = KeyboardType.Password,
                )
            }
            JsosTextField(
                value = form.words,
                onValueChange = actions.onWordsChange,
                label = uiString(R.string.jsos_phone_vocabulary),
                placeholder = uiString(R.string.jsos_phone_vocabulary_hint),
            )
            PillButton(
                label = uiString(R.string.jsos_phone_save),
                modifier = Modifier.fillMaxWidth(),
                selected = form.dirty,
                onClick = actions.onSave,
            )
        }
    }
}

/** A labelled option picker shared by connection, voice and appearance settings. */
@Composable
internal fun ChoiceField(
    label: String,
    value: String,
    options: List<VoiceOption>,
    onSelect: (String) -> Unit,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(JsosPhoneSpacing.panelRadius)
    Box {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp)
                    .border(1.dp, c.border, shape)
                    .clickable { open = true }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(label, style = t.monoLabel.copy(fontSize = t.monoMeta.fontSize), color = c.muted)
            Text(
                options.firstOrNull { it.id == value }?.name ?: value.ifBlank { uiString(R.string.jsos_phone_select) },
                style = t.body,
                color = c.text,
                modifier = Modifier.weight(1f),
            )
            Icon(JsosIcons.ChevronDown, contentDescription = null, tint = c.muted, modifier = Modifier.size(18.dp))
        }
        if (open) {
            DeckChoiceSheet(
                title = label,
                choices = options.map { DeckChoice(id = it.id, label = it.name, detail = it.detail, selected = it.id == value) },
                onDismiss = { open = false },
                onSelect = { id ->
                    open = false
                    onSelect(id)
                },
                searchable = options.size > 7,
            )
        }
    }
}
