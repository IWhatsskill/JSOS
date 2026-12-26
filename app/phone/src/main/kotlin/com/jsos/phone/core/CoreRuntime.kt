package com.jsos.phone.core

import com.jsos.core.openclaw.GatewayConfig
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.SessionInfo
import com.jsos.core.openclaw.TalkSession
import com.jsos.core.protocol.LinkState
import com.jsos.extension.phone.ExtensionScreen
import com.jsos.phone.tts.TtsPlayback
import com.jsos.phone.tts.TtsSettings
import com.jsos.phone.tts.TtsVoice
import com.jsos.phone.voice.RecognitionOption
import com.jsos.phone.voice.RecognitionSettings
import com.jsos.phone.voice.SpeechRecognition
import com.jsos.transport.rokid.HudLinkState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Gateway link settings as the user entered them; the token is encrypted at rest. */
data class GatewaySettings(
    val host: String = "",
    val token: String = "",
    val locale: String = DEFAULT_LOCALE,
    val useChatAlias: Boolean = false,
) {
    /** A host is enough: a gateway behind an identity-aware proxy has no token (the login is the proxy's). */
    val isConfigured: Boolean get() = host.isNotBlank()

    fun toConfig(clientVersion: String): GatewayConfig =
        GatewayConfig(host = host.trim(), token = token.trim(), locale = locale, clientVersion = clientVersion)

    companion object {
        const val DEFAULT_LOCALE = "de-DE"
    }
}

/** What the screens' view models need from Core. [CoreContainer] is the Android implementation. */
private val noIdentityFailure: StateFlow<Int> = MutableStateFlow(0)
private val defaultUiLanguage: StateFlow<String> = MutableStateFlow("")

interface CoreRuntime {
    val approvals: com.jsos.core.openclaw.Approvals? get() = null
    val uiLanguage: StateFlow<String> get() = defaultUiLanguage

    fun setUiLanguage(tag: String) {}

    fun displayText(id: Int, fallback: String): String = fallback

    val client: OpenClawClient
    val talk: TalkSession

    /** Current Live Talk output ("phone speaker", "bluetooth headset", ...). */
    val talkOutput: StateFlow<String>

    /** One-shot speech recognition for voice commands and Agent Wake: the recogniser the user chose. */
    val speech: SpeechRecognition

    /** Which recogniser listens (phone, OpenAI, ElevenLabs, an extension's) and the user's own words. */
    val recognition: StateFlow<RecognitionSettings>

    fun saveRecognition(settings: RecognitionSettings)

    /** The recognisers to choose from, each with why it cannot run now. */
    fun recognitionOptions(): List<RecognitionOption>

    /** Screens a private overlay adds (docs/decisions/0004); none in the public app. */
    val voiceOptions: List<com.jsos.extension.phone.VoiceOptionSwitch> get() = emptyList()
    val extensionScreens: List<ExtensionScreen> get() = emptyList()

    /** What the glasses' voice button does: dictate (2.x COMMAND) or Live Talk. */
    val glassesVoiceMode: StateFlow<GlassesVoiceMode>

    fun setGlassesVoiceMode(mode: GlassesVoiceMode)

    /** BCP-47 tag for recognition, from the gateway locale setting; null = device default. */
    val speechLanguage: String?

    /** Reads assistant replies aloud when enabled. */
    val tts: TtsPlayback

    /** The reading voice: device, ElevenLabs or OpenAI, with the user's own keys. */
    val ttsSettings: StateFlow<TtsSettings>

    fun saveTtsSettings(settings: TtsSettings)

    /** The voices of the ElevenLabs account behind [key]; fails with the HTTP status only. */
    suspend fun elevenLabsVoices(key: String): List<TtsVoice>

    /** State of the link to the glasses (phase E); Off until paired. */
    val hudLink: StateFlow<HudLinkState>

    /** Pairing and link controls for the glasses. */
    val hud: HudControls

    /** State of the link to the watch (phase F); Idle until the watch app runs. */
    val watchLink: StateFlow<LinkState>
    val settings: StateFlow<GatewaySettings>
    val deviceId: String
    val identityReadFailures: StateFlow<Int> get() = noIdentityFailure
    suspend fun recoverDeviceIdentity(): Boolean = false
    val clientVersion: String

    fun setRecognitionLocale(id: String) = saveSettings(settings.value.copy(locale = id))

    fun saveSettings(settings: GatewaySettings)

    /** Optional alternate names for presentation. Sessions retain their original routing keys. */
    val chatAliasOption: String? get() = null

    val displayedSessions: StateFlow<List<SessionInfo>> get() = client.sessions

    fun setChatAlias(enabled: Boolean) {}

    /** Connects with the stored settings; a no-op until host and token are set. */
    fun connect()

    fun disconnect()

    /** The photos waiting to be sent (glasses or chat camera), up to [PhotoStage.MAX]. */
    fun captureChatGlassesPhoto(
        stage: (StagedPhoto) -> Boolean,
        result: (Boolean, String) -> Unit,
    )

    val phoneDictationPreview: com.jsos.phone.hud.HudPhoneDictationPreview

    val phonePhotoDrafts: PhonePhotoDrafts
    val stagedPhotos: StateFlow<List<StagedPhoto>>

    /** Hands all waiting photos to a message being sent. */
    fun takeStagedPhotos(): List<StagedPhoto>

    /** Puts photos back after a send that failed. */
    fun restoreStagedPhotos(photos: List<StagedPhoto>)

    fun dropStagedPhotos()

    /** The previews of photos just sent with [text], so the glasses show them on that message (2.x). */
    fun notePhotos(
        text: String,
        previews: List<String>,
    )

    /** Session keys hidden on this phone; lists leave them out, the open session always stays. */
    val hiddenSessions: StateFlow<Set<String>>

    fun setSessionHidden(
        key: String,
        hidden: Boolean,
    )

    /** Normalized provider/model refs excluded from the ordinary model pickers on this device. */
    val hiddenModels: StateFlow<Set<String>>

    fun setModelHidden(
        ref: String,
        hidden: Boolean,
    )

    /** Starts Live Talk on the current session; the caller has checked the microphone permission. */
    fun startLiveTalk()

    fun stopLiveTalk()
}
