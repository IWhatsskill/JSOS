package com.jsos.phone.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.GatewayUrl
import com.jsos.design.phone.components.StatusTone
import com.jsos.design.phone.screens.GatewayFormState
import com.jsos.design.phone.screens.HudCarrier
import com.jsos.design.phone.screens.HudDeviceState
import com.jsos.design.phone.screens.HudLinkFormState
import com.jsos.design.phone.screens.ReplyMode
import com.jsos.design.phone.screens.SettingsRowState
import com.jsos.design.phone.screens.SettingsUiState
import com.jsos.design.phone.screens.VoiceOption
import com.jsos.phone.core.CoreRuntime
import com.jsos.phone.core.GatewaySettings
import com.jsos.phone.core.RokidKeys
import com.jsos.transport.rokid.CarrierKind
import com.jsos.transport.rokid.DiscoveredGlasses
import com.jsos.transport.rokid.HiRokidAuthorization
import com.jsos.transport.rokid.HudLinkState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * Settings: the gateway link form (draft until saved), the HUD LINK card (Rokid keys as a draft
 * until saved, carrier, scan / pair / authorize) and the reply mode.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    private val runtime: CoreRuntime,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    /** Unsaved edits; null means the form shows the stored settings. */
    private val draft = MutableStateFlow<GatewaySettings?>(null)
    private val keysDraft = MutableStateFlow<RokidKeys?>(null)
    private val editingKeys = MutableStateFlow(false)
    private val keysRevealed = MutableStateFlow(false)
    private val notice = MutableStateFlow<String?>(null)

    /** The key fields' editing state: draft text, whether the fields show at all, whether unmasked. */
    private data class KeysEdit(
        val draft: RokidKeys?,
        val editing: Boolean,
        val revealed: Boolean,
        val notice: String?,
    )

    private data class HudSnapshot(
        val link: HudLinkState,
        val keys: RokidKeys,
        val edit: KeysEdit,
        val carrier: CarrierKind,
        val devices: List<DiscoveredGlasses>,
        val scanning: Boolean,
        val deployment: com.jsos.phone.core.HudDeployment = com.jsos.phone.core.HudDeployment(),
        val wake: Boolean = true,
        val brightness: Int = 0,
        val darkHudVoice: Boolean = false,
        val quietUntil: Long = 0L,
    )

    /** 2.x's retry line: which attempt and in how many seconds, ticking while one waits. */
    private val retryLine: Flow<String?> =
        runtime.client.retry.flatMapLatest { retry ->
            if (retry == null) {
                flowOf(null)
            } else {
                flow {
                    while (true) {
                        val seconds = ((retry.atMs - clock() + SECOND_MS - 1) / SECOND_MS).coerceAtLeast(0)
                        emit("Attempt ${retry.attempt} · retry in $seconds s")
                        delay(SECOND_MS)
                    }
                }
            }
        }

    private val keysEdit: Flow<KeysEdit> = combine(keysDraft, editingKeys, keysRevealed, notice, ::KeysEdit)

    private val deployState = runtime.hud.deployment

    private val hudSnapshot: Flow<HudSnapshot> =
        combine(
            combine(runtime.hudLink, runtime.hud.keys, keysEdit, ::Triple),
            combine(runtime.hud.carrier, runtime.hud.devices, runtime.hud.scanning, ::Triple),
            combine(deployState, runtime.hud.quietUntil, ::Pair),
            combine(runtime.hud.wakeOnStream, runtime.hud.brightness, runtime.hud.darkHudVoice, ::Triple),
        ) { (link, keys, edit), (carrier, devices, scanning), (busy, until), (wake, brightness, darkHudVoice) ->
            HudSnapshot(link, keys, edit, carrier, devices, scanning, busy, wake, brightness, darkHudVoice, until)
        }

    private val recoveryFailed = MutableStateFlow(false)
    private var recovering = false

    fun recoverDevice() {
        if (recovering || runtime.identityReadFailures.value < 2) return
        recovering = true
        viewModelScope.launch {
            try {
                recoveryFailed.value = !runtime.recoverDeviceIdentity()
            } finally {
                recovering = false
            }
        }
    }

    val state: StateFlow<SettingsUiState> =
        combine(
            combine(runtime.client.connectionState, runtime.identityReadFailures, recoveryFailed, ::Triple),
            runtime.settings,
            combine(draft, retryLine, runtime.client.sessionListProblem, ::Triple),
            runtime.tts.enabled,
            hudSnapshot,
            ::settingsState,
        ).stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            settingsState(
                Triple(runtime.client.connectionState.value, runtime.identityReadFailures.value, false),
                runtime.settings.value,
                Triple(draft.value, null, runtime.client.sessionListProblem.value),
                runtime.tts.enabled.value,
                HudSnapshot(
                    runtime.hudLink.value,
                    runtime.hud.keys.value,
                    KeysEdit(keysDraft.value, editingKeys.value, keysRevealed.value, notice.value),
                    runtime.hud.carrier.value,
                    runtime.hud.devices.value,
                    runtime.hud.scanning.value,
                    deployState.value,
                    runtime.hud.wakeOnStream.value,
                    runtime.hud.brightness.value,
                    runtime.hud.darkHudVoice.value,
                runtime.hud.quietUntil.value,
                ),
            ),
        )

    fun retryNow() = runtime.client.retryNow()

    fun setWakeOnStream(on: Boolean) = runtime.hud.setWakeOnStream(on)

    fun setDarkHudVoice(on: Boolean) = runtime.hud.setDarkHudVoice(on)

    fun setChatAlias(enabled: Boolean) {
        runtime.setChatAlias(enabled)
        draft.update { it?.copy(useChatAlias = enabled) }
    }

    fun setBrightness(level: Int) = runtime.hud.setBrightness(level)

    fun forget() = runtime.hud.forget()

    fun editHost(host: String) = draft.update { (it ?: runtime.settings.value).copy(host = host) }

    fun editToken(token: String) = draft.update { (it ?: runtime.settings.value).copy(token = token) }

    /** Stores the draft and (re)connects with it. */
    fun save() {
        val settings = draft.value ?: runtime.settings.value
        runtime.saveSettings(settings)
        draft.value = null
        runtime.connect()
    }

    fun disconnect() = runtime.disconnect()

    /** TEXT shows replies; SPEAK also reads replies to this device aloud (persisted by the runtime). */
    fun setReplyMode(mode: ReplyMode) = runtime.tts.setEnabled(mode == ReplyMode.Speak)

    /** A tap on a settings row: VOICE MATRIX steps through the recognition languages (2.x picker). */
    fun onRow(section: String) {
        if (section != VOICE_ROW) return
        val stored = runtime.settings.value
        val index = LANGUAGES.indexOfFirst { it.first == stored.locale }
        val next = LANGUAGES[(index + 1).mod(LANGUAGES.size)].first
        setLanguage(next)
    }

    fun setLanguage(id: String) {
        if (LANGUAGES.none { it.first == id }) return
        val current = runtime.settings.value
        if (current.locale != id) runtime.setRecognitionLocale(id)
    }

    private fun rows(stored: GatewaySettings): List<SettingsRowState> {
        val language = LANGUAGES.firstOrNull { it.first == stored.locale }?.second ?: stored.locale
        return listOf(
            SettingsRowState(VOICE_ROW, "Recognition language", "$language · ${stored.locale} · tap to change"),
        )
    }

    fun editAccessKey(value: String) = keysDraft.update { (it ?: runtime.hud.keys.value).copy(accessKey = value) }

    fun editClientSecret(value: String) = keysDraft.update { (it ?: runtime.hud.keys.value).copy(clientSecret = value) }

    fun saveKeys() {
        runtime.hud.saveKeys(keysDraft.value ?: runtime.hud.keys.value)
        keysDraft.value = null
        editingKeys.value = false
        keysRevealed.value = false
        notice.value = null
    }

    /** Opens the (masked) key fields prefilled with the stored values. */
    fun editKeys() {
        editingKeys.value = true
        keysRevealed.value = false
    }

    fun cancelKeys() {
        keysDraft.value = null
        editingKeys.value = false
        keysRevealed.value = false
    }

    /** SHOW / HIDE while editing; the fields go back to masked on save or cancel. */
    fun toggleKeysVisible() = keysRevealed.update { !it }

    fun chooseCarrier(carrier: HudCarrier) {
        notice.value = null
        runtime.hud.chooseCarrier(if (carrier == HudCarrier.HiRokid) CarrierKind.HI_ROKID else CarrierKind.DIRECT)
    }

    /** False when the app has to ask for the Bluetooth permissions first (or Bluetooth is off). */
    fun scan(): Boolean {
        notice.value = null
        if (!runtime.hud.keys.value.isConfigured) {
            notice.value = "save the Rokid keys first"
            return true
        }
        val started = runtime.hud.startScan()
        if (!started) notice.value = "Bluetooth permission or Bluetooth itself is off"
        return started
    }

    fun stopScan() = runtime.hud.stopScan()

    fun pair(row: HudDeviceState) {
        val device =
            runtime.hud.devices.value
                .firstOrNull { it.address.takeLast(ID_CHARS) == row.id } ?: return
        notice.value = null
        runtime.hud.pair(device)
    }

    fun reconnect() {
        notice.value = if (runtime.hud.reconnect()) null else "no saved glasses; scan first"
    }

    fun hiRokidResult(
        resultCode: Int,
        data: android.content.Intent?,
    ) {
        when (val outcome = HiRokidAuthorization.parse(resultCode, data)) {
            is HiRokidAuthorization.Outcome.Token -> connectHiRokid(outcome.token)
            HiRokidAuthorization.Outcome.Cancelled -> notice.value = "Hi Rokid authorization cancelled"
            is HiRokidAuthorization.Outcome.Failed -> notice.value = outcome.message
        }
    }

    fun connectHiRokid(token: String) {
        notice.value = null
        runtime.hud.connectHiRokid(token)
    }

    fun hudDisconnect() = runtime.hud.disconnect()

    /** Brings the HUD to the front on the glasses; Core does this by itself when nobody greets. */
    fun startHud() {
        notice.value = "starting the HUD on the glasses"
        runtime.hud.startHud { ok -> notice.value = if (ok) null else "the glasses refused to start the HUD" }
    }

    /** The wearer picked an APK; the upload runs over Hi Rokid and takes a while. */
    fun installHud(apk: android.net.Uri) = runtime.hud.installHud(apk)

    fun cancelInstallHud() = runtime.hud.cancelInstallHud()

    private fun settingsState(
        link: Triple<ConnectionState, Int, Boolean>,
        stored: GatewaySettings,
        editAndRetry: Triple<GatewaySettings?, String?, String?>,
        speak: Boolean,
        hud: HudSnapshot,
    ): SettingsUiState {
        val (connection, failures, failed) = link
        val (edit, retry, listProblem) = editAndRetry
        val form = edit ?: stored
        val (status, tone) = statusChip(connection, stored.isConfigured)
        val cleartext = GatewayUrl.isCleartext(form.toConfig(runtime.clientVersion).webSocketUrl)
        val connected = connection as? ConnectionState.Connected
        val transport =
            buildString {
                append(if (cleartext) "ws" else "wss")
                if (connected != null) append(" · protocol ${connected.protocol}")
            }
        return SettingsUiState(
            version = runtime.clientVersion,
            rows = rows(stored),
            language = stored.locale,
            languages = LANGUAGES.map { (id, name) -> VoiceOption(id, name) },
            replyMode = if (speak) ReplyMode.Speak else ReplyMode.Text,
            gateway =
                GatewayFormState(
                    host = form.host,
                    token = form.token,
                    status = status,
                    tone = tone,
                    identityFailures = if (connected == null) failures else 0,
                    identityRepairFailed = failed && failures > 0,
                    deviceId = runtime.deviceId.take(DEVICE_ID_CHARS),
                    transport = transport,
                    connected = connected != null,
                    retry = retry.takeIf { connected == null },
                    sessionList = listProblem,
                    alternateChatName = runtime.chatAliasOption,
                    useChatAlias = stored.useChatAlias,
                ),
            hud = hudForm(hud),
        )
    }

    private fun hudForm(hud: HudSnapshot): HudLinkFormState {
        val link = hud.link
        val (status, tone) =
            when (link) {
                HudLinkState.Off -> "OFFLINE" to StatusTone.Warn
                is HudLinkState.Connecting -> "CONNECTING" to StatusTone.Busy
                is HudLinkState.Ready -> "ONLINE" to StatusTone.Ok
                is HudLinkState.Waiting -> "RETRYING" to StatusTone.Busy
                is HudLinkState.Failed -> "ERROR" to StatusTone.Error
            }
        val detail =
            hud.edit.notice ?: when (link) {
                HudLinkState.Off -> "${hud.carrier.label} · not connected"
                is HudLinkState.Connecting -> "${link.carrier.label} · attempt ${link.attempt}"
                is HudLinkState.Ready -> "${link.carrier.label} · HUD ${link.peerApp}"
                is HudLinkState.Waiting -> "${link.carrier.label} · retry in ${link.retryInMs / 1_000}s"
                is HudLinkState.Failed -> "${link.carrier.label} · ${link.message}"
            }
        val edit = hud.edit
        val keys = edit.draft ?: hud.keys
        val saved = hud.keys.isConfigured
        // Stored keys stay off the screen until CHANGE KEYS; until they exist the fields are the way in.
        val editing = edit.editing || !saved
        return HudLinkFormState(
            status = status,
            tone = tone,
            detail = detail,
            accessKey = if (editing) keys.accessKey else "",
            clientSecret = if (editing) keys.clientSecret else "",
            credentialsSaved = saved,
            editingKeys = editing,
            keysRevealed = editing && edit.revealed,
            carrier = if (hud.carrier == CarrierKind.HI_ROKID) HudCarrier.HiRokid else HudCarrier.Direct,
            hiRokidInstalled = runtime.hud.hiRokidInstalled,
            scanning = hud.scanning,
            devices = hud.devices.map { HudDeviceState(it.name, it.address.takeLast(ID_CHARS)) },
            connected = link is HudLinkState.Ready,
            canReconnect = runtime.hud.canReconnect,
            canDeploy = runtime.hud.canDeploy,
            deploying = hud.deployment.running,
            deploymentMessage = hud.deployment.message,
            wakeOnStream = hud.wake,
            quietUntil = hud.quietUntil,
            darkHudVoice = hud.darkHudVoice,
            // Only the direct link can set the brightness (2.x did it through the CXR SDK).
            brightness = hud.brightness.takeIf { hud.carrier == CarrierKind.DIRECT },
            canForget = runtime.hud.canReconnect && hud.carrier == CarrierKind.DIRECT,
        )
    }

    private fun statusChip(
        connection: ConnectionState,
        configured: Boolean,
    ): Pair<String, StatusTone> =
        when (connection) {
            ConnectionState.Disconnected -> if (configured) "OFFLINE" to StatusTone.Warn else "SETUP" to StatusTone.Off
            ConnectionState.Connecting, ConnectionState.Authenticating -> "CONNECTING" to StatusTone.Busy
            is ConnectionState.Connected -> "ONLINE" to StatusTone.Ok
            is ConnectionState.PairingRequired -> "PAIRING" to StatusTone.Busy
            is ConnectionState.Error -> "ERROR" to StatusTone.Error
        }

    private companion object {
        const val DEVICE_ID_CHARS = 12
        const val SECOND_MS = 1_000L
        const val VOICE_ROW = "VOICE MATRIX"

        /** The languages dictation and the device voice offer; the first is the default. */
        val LANGUAGES = listOf("de-DE" to "Deutsch", "en-US" to "English (US)", "en-GB" to "English (UK)")
        const val ID_CHARS = 5
    }
}
