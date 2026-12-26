package com.jsos.phone.ui

import com.jsos.core.openclaw.DeviceIdentity
import com.jsos.core.openclaw.FakeGateway
import com.jsos.core.openclaw.FakeTalkAudioInput
import com.jsos.core.openclaw.FakeTalkAudioOutput
import com.jsos.core.openclaw.InMemoryIdentityStore
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.ReconnectBackoff
import com.jsos.core.openclaw.Role
import com.jsos.core.openclaw.TalkSession
import com.jsos.core.protocol.LinkState
import com.jsos.phone.core.CoreRuntime
import com.jsos.phone.core.GatewaySettings
import com.jsos.phone.core.GlassesVoiceMode
import com.jsos.phone.core.HudControls
import com.jsos.phone.core.PhotoStage
import com.jsos.phone.core.RokidKeys
import com.jsos.phone.core.StagedPhoto
import com.jsos.phone.tts.FakeTtsEngine
import com.jsos.phone.tts.TtsPlayback
import com.jsos.phone.tts.TtsSettings
import com.jsos.phone.tts.TtsVoice
import com.jsos.phone.voice.FakeSpeechRecognition
import com.jsos.phone.voice.RecognitionOption
import com.jsos.phone.voice.RecognitionSettings
import com.jsos.transport.rokid.CarrierKind
import com.jsos.transport.rokid.DiscoveredGlasses
import com.jsos.transport.rokid.HudLinkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/** In-memory [CoreRuntime] around a real client that talks to a [FakeGateway]. */
class TestRuntime(
    override val client: OpenClawClient,
    initial: GatewaySettings = GatewaySettings(),
    val mic: FakeTalkAudioInput = FakeTalkAudioInput(),
    val speaker: FakeTalkAudioOutput = FakeTalkAudioOutput(),
) : CoreRuntime {
    override val talk: TalkSession = TalkSession(client, mic, speaker)
    override val talkOutput: MutableStateFlow<String> = MutableStateFlow("phone speaker")
    override val speech: FakeSpeechRecognition = FakeSpeechRecognition()
    override val speechLanguage: String? = "de-DE"
    override val glassesVoiceMode = MutableStateFlow(GlassesVoiceMode.COMMAND)

    override fun setGlassesVoiceMode(mode: GlassesVoiceMode) {
        glassesVoiceMode.value = mode
    }

    override val hudLink: MutableStateFlow<HudLinkState> = MutableStateFlow(HudLinkState.Off)
    override val hud: FakeHudControls = FakeHudControls()
    override val watchLink: MutableStateFlow<LinkState> = MutableStateFlow(LinkState.Idle)
    val ttsEngine = FakeTtsEngine()
    var ttsEnabledSaved: Boolean? = null
    override val tts: TtsPlayback =
        TtsPlayback(
            client = client,
            talk = talk,
            engine = ttsEngine,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            onEnabledChanged = { ttsEnabledSaved = it },
        )

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            talk.transcripts.filter { it.final && it.text.isNotBlank() }.collect { line ->
                val role = if (line.role.equals("user", ignoreCase = true)) Role.User else Role.Assistant
                client.appendLocalMessage(role, line.text, voice = true)
            }
        }
    }

    private val _settings = MutableStateFlow(initial)
    override val settings: StateFlow<GatewaySettings> = _settings.asStateFlow()
    override val uiLanguage: StateFlow<String> = MutableStateFlow("en")
    override val deviceId: String = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    override val clientVersion: String = "3.0.0-test"
    override val identityReadFailures = MutableStateFlow(0)
    var repairs = 0
    override suspend fun recoverDeviceIdentity(): Boolean {
        repairs++
        identityReadFailures.value = 0
        return true
    }

    var connects = 0
    var disconnects = 0

    override fun saveSettings(settings: GatewaySettings) {
        _settings.value = settings
    }

    override fun connect() {
        connects++
        val current = settings.value
        if (current.isConfigured) client.connect(current.toConfig(clientVersion))
    }

    override fun disconnect() {
        disconnects++
        client.disconnect()
    }

    private val _recognition = MutableStateFlow(RecognitionSettings("phone"))
    override val recognition: StateFlow<RecognitionSettings> = _recognition.asStateFlow()

    override fun saveRecognition(settings: RecognitionSettings) {
        _recognition.value = settings
    }

    var recognitionChoices: () -> List<RecognitionOption> = {
        listOf(
            RecognitionOption("phone", "PHONE"),
            RecognitionOption(
                "openai",
                "OPENAI",
                if (_ttsSettings.value.openAiKey.isBlank()) "OpenAI needs its key" else null,
            ),
            RecognitionOption(
                "elevenlabs",
                "ELEVENLABS",
                if (_ttsSettings.value.elevenLabsKey.isBlank()) "ElevenLabs needs its key" else null,
            ),
        )
    }

    override fun recognitionOptions(): List<RecognitionOption> = recognitionChoices()

    private val _ttsSettings = MutableStateFlow(TtsSettings())
    override val ttsSettings: StateFlow<TtsSettings> = _ttsSettings.asStateFlow()

    override fun saveTtsSettings(settings: TtsSettings) {
        _ttsSettings.value = settings
    }

    /** What [elevenLabsVoices] answers; a thrown failure stands for a refused key. */
    var voices: () -> List<TtsVoice> = { emptyList() }
    val voiceKeys = mutableListOf<String>()

    override suspend fun elevenLabsVoices(key: String): List<TtsVoice> {
        voiceKeys += key
        return voices()
    }

    val photos = PhotoStage()
    override val stagedPhotos: StateFlow<List<StagedPhoto>> get() = photos.photos

    var pendingGlassesResult: ((StagedPhoto) -> Boolean)? = null
    override fun captureChatGlassesPhoto(stage: (StagedPhoto) -> Boolean, result: (Boolean, String) -> Unit) {
        pendingGlassesResult = stage
        hud.takePhoto(result)
    }

    override val phoneDictationPreview = com.jsos.phone.hud.HudPhoneDictationPreview()
    override val phonePhotoDrafts = com.jsos.phone.core.PhonePhotoDrafts()

    override fun takeStagedPhotos(): List<StagedPhoto> = photos.takeAll {
        it.owner?.gateway == client.currentGatewayFingerprint && it.owner?.session == client.currentSessionKey.value
    }

    override fun restoreStagedPhotos(photos: List<StagedPhoto>) = this.photos.restore(photos)

    override fun dropStagedPhotos() { takeStagedPhotos() }

    val notedPhotos = mutableListOf<Pair<String, List<String>>>()

    override fun notePhotos(
        text: String,
        previews: List<String>,
    ) {
        notedPhotos += text to previews
    }

    private val hidden = MutableStateFlow<Set<String>>(emptySet())
    override val hiddenSessions: StateFlow<Set<String>> = hidden.asStateFlow()

    override fun setSessionHidden(
        key: String,
        hidden: Boolean,
    ) {
        this.hidden.value = if (hidden) this.hidden.value + key else this.hidden.value - key
    }

    private val concealedModels = MutableStateFlow<Set<String>>(emptySet())
    override val hiddenModels: StateFlow<Set<String>> = concealedModels.asStateFlow()

    override fun setModelHidden(
        ref: String,
        hidden: Boolean,
    ) {
        val key = ref.trim().lowercase()
        concealedModels.value = if (hidden) concealedModels.value + key else concealedModels.value - key
    }

    override fun startLiveTalk() = talk.start(client.currentSessionKey.value)

    override fun stopLiveTalk() = talk.stop()
}

/** Records what the Settings screen asks of the glasses link. */
class FakeHudControls : HudControls {
    override val keys = MutableStateFlow(RokidKeys())
    override val carrier = MutableStateFlow(CarrierKind.DIRECT)
    override val devices = MutableStateFlow<List<DiscoveredGlasses>>(emptyList())
    override val scanning = MutableStateFlow(false)
    override var canReconnect = false
    override var hiRokidInstalled = true
    override val scanPermissions: List<String> = listOf("android.permission.BLUETOOTH_SCAN")
    var scanAllowed = true
    var scans = 0
    var paired: DiscoveredGlasses? = null
    var reconnects = 0
    val tokens = mutableListOf<String>()
    var disconnects = 0

    override fun saveKeys(keys: RokidKeys) {
        this.keys.value = keys
    }

    override fun chooseCarrier(kind: CarrierKind) {
        carrier.value = kind
    }

    override fun startScan(): Boolean {
        scans++
        scanning.value = scanAllowed
        return scanAllowed
    }

    override fun stopScan() {
        scanning.value = false
    }

    override fun pair(device: DiscoveredGlasses) {
        paired = device
    }

    override fun reconnect(): Boolean {
        reconnects++
        return canReconnect
    }

    override fun connectHiRokid(token: String) {
        tokens += token
    }

    override fun disconnect() {
        disconnects++
    }

    override val wakeOnStream = MutableStateFlow(true)

    override fun setWakeOnStream(on: Boolean) {
        wakeOnStream.value = on
    }

    override val weatherEnabled = MutableStateFlow(false)

    override fun setWeatherEnabled(on: Boolean) {
        weatherEnabled.value = on
    }

    override val hudLayout = MutableStateFlow("classic")
    override val hudMenuStyle = MutableStateFlow("classic")

    override fun setHudMenuStyle(style: String) {
        hudMenuStyle.value = style
    }

    override fun setHudLayout(layout: String) {
        hudLayout.value = layout
    }

    override val darkHudVoice = MutableStateFlow(false)

    override fun setDarkHudVoice(on: Boolean) {
        darkHudVoice.value = on
    }

    override val brightness = MutableStateFlow(0)

    override fun setBrightness(level: Int) {
        brightness.value = level
    }

    var forgets = 0

    override fun forget() {
        forgets++
        canReconnect = false
    }

    override var canDeploy = true
    var photos = 0
    var photoSucceeds = true
    var hudStarts = 0

    override fun takePhoto(onResult: (Boolean, String) -> Unit) {
        photos++
        onResult(photoSucceeds, if (photoSucceeds) "photo sent" else "the glasses are not linked")
    }

    var installed: String? = null

    override fun startHud(onResult: (Boolean) -> Unit) {
        hudStarts++
        onResult(true)
    }

    override val deployment = MutableStateFlow(com.jsos.phone.core.HudDeployment())
    override fun installHud(apk: android.net.Uri) = Unit
    override fun cancelInstallHud() = Unit
}

internal fun testClient(scope: CoroutineScope): OpenClawClient =
    OpenClawClient(
        identity = DeviceIdentity.fromSeed(ByteArray(32) { it.toByte() }, InMemoryIdentityStore()),
        scope = scope,
        backoff = ReconnectBackoff(baseMs = 20, maxMs = 40, random = Random(1)),
        clock = { 1_700_000_000_000L },
        requestTimeoutMs = 3_000,
    )

internal fun GatewaySettings.Companion.forGateway(gateway: FakeGateway): GatewaySettings {
    val config = gateway.start()
    return GatewaySettings(host = config.host, token = config.token)
}

internal suspend fun FakeGateway.awaitRequest(method: String): JsonObject =
    withTimeout(5_000) {
        var found: JsonObject? = null
        while (found == null) {
            val next = requests.receive()
            if (next["method"]?.jsonPrimitive?.contentOrNull == method) found = next
        }
        found
    }
