package com.jsos.design.phone.components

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
                    "HUD LINK",
                    style = t.monoMeta.copy(letterSpacing = t.sectionLabel.letterSpacing),
                    color = c.accentInk,
                )
                Text("Rokid glasses", style = t.cardTitle.copy(fontSize = t.primaryButton.fontSize), color = c.text)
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
                    label = "ROKID ACCESS KEY",
                    placeholder = "developer access key",
                    secret = !form.keysRevealed,
                    keyboardType = KeyboardType.Password,
                )
                JsosTextField(
                    value = form.clientSecret,
                    onValueChange = actions.onClientSecretChange,
                    label = "ROKID CLIENT SECRET",
                    placeholder = "client secret",
                    secret = !form.keysRevealed,
                    keyboardType = KeyboardType.Password,
                )
                FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PillButton(
                        label = if (form.keysRevealed) "HIDE" else "SHOW",
                        onClick = actions.onToggleKeysVisible,
                    )
                    PillButton(
                        label = "SAVE KEYS",
                        selected = true,
                        onClick = actions.onSaveCredentials,
                    )
                    if (form.credentialsSaved) PillButton(label = "CANCEL", onClick = actions.onCancelKeys)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Rokid keys stored · hidden",
                        style = t.monoMeta,
                        color = c.muted,
                        modifier = Modifier.weight(1f),
                    )
                    PillButton(label = "CHANGE KEYS", onClick = actions.onEditKeys)
                }
            }
            ChoiceField(
                label = "Verbindung",
                value = form.carrier.name,
                options = HudCarrier.entries.map { VoiceOption(it.name, it.label) },
                onSelect = { id -> HudCarrier.entries.firstOrNull { it.name == id }?.let(actions.onCarrier) },
            )
            when (form.carrier) {
                HudCarrier.Direct -> {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton(
                            label = if (form.scanning) "STOP SCAN" else "SCAN",
                            modifier = Modifier.weight(1f),
                            selected = !form.scanning,
                            onClick = if (form.scanning) actions.onStopScan else actions.onScan,
                        )
                        if (form.canReconnect && !form.connected) {
                            PillButton(
                                label = "RECONNECT",
                                modifier = Modifier.weight(1f),
                                onClick = actions.onReconnect,
                            )
                        }
                    }
                    form.devices.forEach { device ->
                        PillButton(
                            label = "PAIR ${device.name.uppercase()} · ${device.id}",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { actions.onPair(device) },
                        )
                    }
                }
                HudCarrier.HiRokid ->
                    PillButton(
                        label = if (form.hiRokidInstalled) "AUTHORIZE HI ROKID & CONNECT" else "HI ROKID NOT INSTALLED",
                        modifier = Modifier.fillMaxWidth(),
                        selected = form.hiRokidInstalled,
                        onClick = { if (form.hiRokidInstalled) actions.onHiRokid() },
                    )
            }
            if (form.canDeploy || form.deploying) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(
                        label = "START HUD",
                        modifier = Modifier.weight(1f),
                        onClick = actions.onStartHud,
                    )
                    PillButton(
                        label = if (form.deploying) "Warten beenden" else "HUD installieren",
                        modifier = Modifier.weight(1f),
                        onClick = if (form.deploying) actions.onCancelInstallHud else actions.onInstallHud,
                    )
                }
            }
            form.deploymentMessage?.let { Text(it, color = JsosPhoneTheme.colors.text, style = JsosPhoneTheme.typography.bodySmall) }
            PillButton(
                label = if (form.wakeOnStream) "WAKE ON STREAM · ON" else "WAKE ON STREAM · OFF",
                modifier = Modifier.fillMaxWidth(),
                selected = form.wakeOnStream,
                onClick = { actions.onWakeOnStream(!form.wakeOnStream) },
            )
            PillButton(
                label = if (form.darkHudVoice) "DARK HUD VOICE · ON" else "DARK HUD VOICE · OFF",
                modifier = Modifier.fillMaxWidth(),
                selected = form.darkHudVoice,
                onClick = { actions.onDarkHudVoice(!form.darkHudVoice) },
            )
            if (form.darkHudVoice) {
                Text(
                    "Double-tap the ring or hold the touchpad to speak with the HUD dark. " +
                        "Replies are read aloud. Repeat the sleep gesture to show the HUD.",
                    style = t.monoMeta,
                    color = c.muted,
                )
            }
            form.brightness?.let { level ->
                ChoiceField(
                    label = "Helligkeit",
                    value = level.toString(),
                    options = (0..form.brightnessMax).map { VoiceOption(it.toString(), it.toString()) },
                    onSelect = { it.toIntOrNull()?.let(actions.onBrightness) },
                )
            }
            if (form.connected) {
                PillButton(
                    label = "DISCONNECT",
                    modifier = Modifier.fillMaxWidth(),
                    destructive = true,
                    onClick = actions.onHudDisconnect,
                )
            }
            if (form.canForget) {
                // 2.x asks first ("Clear pairing data?"); here the second tap confirms.
                var confirm by remember { mutableStateOf(false) }
                PillButton(
                    label = if (confirm) "TAP AGAIN TO FORGET THE GLASSES" else "FORGET GLASSES",
                    modifier = Modifier.fillMaxWidth(),
                    destructive = true,
                    onClick = {
                        if (confirm) actions.onForget()
                        confirm = !confirm
                    },
                )
            }
        }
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
                "REPLIES",
                style = t.monoMeta.copy(letterSpacing = t.sectionLabel.letterSpacing),
                color = c.accentInk,
            )
            Text("Agent replies", style = t.cardTitle.copy(fontSize = t.primaryButton.fontSize), color = c.text)
            Text(
                if (mode == ReplyMode.Speak) "text plus voice · phone or headset" else "text only · no voice",
                style = t.monoChip.copy(fontWeight = FontWeight.Normal),
                color = c.muted,
            )
        }
        ChoiceField(
            label = "Antworten",
            value = mode.name,
            options = listOf(VoiceOption(ReplyMode.Text.name, "Nur Text"), VoiceOption(ReplyMode.Speak.name, "Text und Sprache")),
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
                    "SYSTEM LINK",
                    style = t.monoMeta.copy(letterSpacing = t.sectionLabel.letterSpacing),
                    color = c.accentInk,
                )
                Text("OpenClaw gateway", style = t.cardTitle.copy(fontSize = t.primaryButton.fontSize), color = c.text)
            }
            ReadyChip(label = form.status, tone = form.tone)
        }
        Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            JsosTextField(
                value = form.host,
                onValueChange = actions.onHostChange,
                label = "HOST",
                placeholder = "host, host:port or wss://…",
                keyboardType = KeyboardType.Uri,
            )
            JsosTextField(
                value = form.token,
                onValueChange = actions.onTokenChange,
                label = "TOKEN",
                placeholder = "gateway token",
                secret = true,
                keyboardType = KeyboardType.Password,
            )
            form.alternateChatName?.let { alternate ->
                ChoiceField(
                    label = "Chatnamen",
                    value = if (form.useChatAlias) "alias" else "gateway",
                    options = listOf(VoiceOption("gateway", "Vom Gateway"), VoiceOption("alias", alternate)),
                    onSelect = { actions.onChatAlias(it == "alias") },
                )
            }
            Text("Device ${form.deviceId} · ${form.transport}", style = t.monoMeta, color = c.muted)
            // A refused list keeps the old one on screen; this says why (2.x).
            form.sessionList?.let { reason -> Text("SESSION LIST: $reason", style = t.monoMeta, color = c.warnInk) }
            form.retry?.let { retry ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(retry, style = t.monoMeta, color = c.muted, modifier = Modifier.weight(1f))
                    PillButton(label = "RETRY NOW", onClick = actions.onRetryNow)
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(
                    label = "SAVE & CONNECT",
                    modifier = Modifier.weight(1f),
                    selected = true,
                    onClick = actions.onSave,
                )
                if (form.connected) {
                    PillButton(label = "DISCONNECT", destructive = true, onClick = actions.onDisconnect)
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
                "VOICE",
                style = t.monoMeta.copy(letterSpacing = t.sectionLabel.letterSpacing),
                color = c.accentInk,
            )
            Text("Reading voice", style = t.cardTitle.copy(fontSize = t.primaryButton.fontSize), color = c.text)
            Text(form.status, style = t.monoChip.copy(fontWeight = FontWeight.Normal), color = c.muted)
        }
        ChoiceField(
            label = "Anbieter",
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
                        ChoiceField("OUT", form.output, form.outputs.map { VoiceOption(it, it) }, actions.onOutput)
                    }
                }
                if (form.speeds.isNotEmpty()) {
                    Box(modifier = Modifier.weight(1f)) {
                        ChoiceField("SPEED", form.speed, form.speeds.map { VoiceOption(it, it) }, actions.onSpeed)
                    }
                }
            }
        }
        if (form.provider != VoiceProvider.Device) {
            Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                JsosTextField(
                    value = form.apiKey,
                    onValueChange = actions.onKeyChange,
                    label = "API KEY",
                    placeholder = if (form.keyStored) "stored · type to replace" else "your ${form.provider.title} key",
                    secret = true,
                    keyboardType = KeyboardType.Password,
                )
                if (form.models.isNotEmpty()) {
                    ChoiceField(
                        label = "MODEL",
                        value = form.model,
                        options = form.models.map { VoiceOption(it, it) },
                        onSelect = actions.onModel,
                    )
                }
                if (form.voices.isNotEmpty()) {
                    ChoiceField(
                        label = "VOICE",
                        value = form.voiceId,
                        options = form.voices,
                        onSelect = actions.onVoice,
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (form.canLoadVoices) PillButton(label = "LOAD VOICES", onClick = actions.onLoadVoices)
                    PillButton(
                        label = "SAVE",
                        modifier = Modifier.weight(1f),
                        selected = form.dirty,
                        onClick = actions.onSave,
                    )
                }
            }
        } else if (form.dirty) {
            PillButton(
                label = "SAVE",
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
                "RECOGNITION",
                style = t.monoMeta.copy(letterSpacing = t.sectionLabel.letterSpacing),
                color = c.accentInk,
            )
            Text("Speech to text", style = t.cardTitle.copy(fontSize = t.primaryButton.fontSize), color = c.text)
            Text(form.status, style = t.monoChip.copy(fontWeight = FontWeight.Normal), color = c.muted)
        }
        ChoiceField("Anbieter", form.choice, form.options, actions.onChoice)
        Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (form.needsKey) {
                JsosTextField(
                    value = form.apiKey,
                    onValueChange = actions.onKeyChange,
                    label = "API KEY",
                    placeholder = if (form.keyStored) "stored · type to replace" else "your ${form.keyFor} key",
                    secret = true,
                    keyboardType = KeyboardType.Password,
                )
            }
            JsosTextField(
                value = form.words,
                onValueChange = actions.onWordsChange,
                label = "YOUR WORDS",
                placeholder = "names and terms, comma separated",
            )
            PillButton(
                label = "SAVE",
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
                options.firstOrNull { it.id == value }?.name ?: value.ifBlank { "Auswählen" },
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
