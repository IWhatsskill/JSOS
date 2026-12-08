package com.jsos.phone.core

import com.jsos.design.localization.UiLanguages
import com.jsos.design.localization.UiResources

import android.Manifest
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioDeviceInfo
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import com.jsos.core.hud.document.HudDocumentJson
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudMeasurement
import com.jsos.core.hud.document.HudPatchJson
import com.jsos.core.hud.document.ViewCompactTextSize
import com.jsos.core.hud.document.ViewSize
import com.jsos.core.openclaw.Approvals
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.DeviceIdentity
import com.jsos.core.openclaw.ImageAttachment
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.AgentActivity
import com.jsos.core.openclaw.ChatEvent
import com.jsos.core.openclaw.Role
import com.jsos.core.openclaw.SessionInfo
import com.jsos.core.openclaw.SessionNames
import com.jsos.core.openclaw.TalkSession
import com.jsos.core.openclaw.TalkState
import com.jsos.core.openclaw.isRunning
import com.jsos.core.protocol.HelloBody
import com.jsos.core.protocol.HudAppNoticeBody
import com.jsos.core.protocol.HudAppNoticePacket
import com.jsos.core.protocol.HudChatPinCommand
import com.jsos.core.protocol.HudCommandBody
import com.jsos.core.protocol.HudCommandKinds
import com.jsos.core.protocol.HudStatusBody
import com.jsos.core.protocol.LinkState
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.RingTapAction
import com.jsos.core.protocol.SurfaceTypes
import com.jsos.extension.phone.CoreExtension
import com.jsos.extension.phone.CoreExtensions
import com.jsos.extension.phone.ExtensionControls
import com.jsos.extension.phone.ExtensionDictationResult
import com.jsos.extension.phone.ExtensionGateway
import com.jsos.extension.phone.ExtensionGatewayAccess
import com.jsos.extension.phone.ExtensionGlasses
import com.jsos.extension.phone.ExtensionHost
import com.jsos.extension.phone.ExtensionHudApp
import com.jsos.extension.phone.ExtensionWatchChannel
import com.jsos.extension.phone.ExtensionLiveAudio
import com.jsos.extension.phone.ExtensionRingShortcut
import com.jsos.extension.phone.ExtensionScreen
import com.jsos.extension.phone.ExtensionSpeech
import com.jsos.extension.phone.ExtensionVoice
import com.jsos.phone.BuildConfig
import com.jsos.phone.audio.AndroidTalkAudioInput
import com.jsos.phone.audio.AndroidTalkAudioOutput
import com.jsos.phone.audio.GlassesAudio
import com.jsos.phone.audio.TalkAudioRoute
import com.jsos.phone.data.AndroidIdentityStore
import com.jsos.phone.data.GatewaySettingsStore
import com.jsos.phone.data.HudNotificationStore
import com.jsos.phone.data.HudDisplayStore
import com.jsos.phone.data.HudWeatherSource
import com.jsos.phone.data.KeystoreSecretCipher
import com.jsos.phone.data.RingChoiceStore
import com.jsos.phone.data.RokidCredentialStore
import com.jsos.phone.data.SecretCipher
import com.jsos.phone.data.SessionVisibilityStore
import com.jsos.phone.data.TtsSettingsStore
import com.jsos.phone.data.VoiceSettingsStore
import com.jsos.phone.hud.HudAction
import com.jsos.phone.hud.HudDictation
import com.jsos.phone.hud.HudDisplay
import com.jsos.phone.hud.HudInputRouter
import com.jsos.phone.hud.HudMenus
import com.jsos.phone.hud.HudMenuState
import com.jsos.phone.hud.HudReadingSource
import com.jsos.phone.hud.HudProjection
import com.jsos.phone.hud.answerMicrophoneReads
import com.jsos.phone.hud.forwardAppNotices
import com.jsos.phone.hud.MapsNavigationListener
import com.jsos.phone.hud.HudPrompts
import com.jsos.phone.tts.AndroidTtsEngine
import com.jsos.phone.tts.CloudSpeech
import com.jsos.phone.tts.MediaClipPlayer
import com.jsos.phone.tts.SwitchingTtsEngine
import com.jsos.phone.tts.TtsCatalog
import com.jsos.phone.tts.TtsOutput
import com.jsos.phone.tts.TtsPlayback
import com.jsos.phone.tts.TtsProvider
import com.jsos.phone.tts.TtsSettings
import com.jsos.phone.tts.TtsVoice
import com.jsos.phone.voice.AndroidPcmCapture
import com.jsos.phone.voice.AndroidSpeechRecognizer
import com.jsos.phone.voice.ChosenSpeechRecognition
import com.jsos.phone.voice.ElevenLabsTranscriber
import com.jsos.phone.voice.ExtensionTranscriber
import com.jsos.phone.voice.OpenAiTranscriber
import com.jsos.phone.voice.RecognitionOption
import com.jsos.phone.voice.RecognitionSettings
import com.jsos.phone.voice.SpeechRecognition
import com.jsos.phone.voice.SpeechResult
import com.jsos.phone.voice.Transcriber
import com.jsos.phone.voice.Vocabulary
import com.jsos.transport.rokid.AndroidCarrierFactory
import com.jsos.transport.rokid.BleGlassesScanner
import com.jsos.transport.rokid.CarrierKind
import com.jsos.transport.rokid.DirectPairing
import com.jsos.transport.rokid.DiscoveredGlasses
import com.jsos.transport.rokid.GlassesDisplay
import com.jsos.transport.rokid.GlassesKey
import com.jsos.transport.rokid.GlassesLinkManager
import com.jsos.transport.rokid.HiRokidAuthorization
import com.jsos.transport.rokid.HudLinkState
import com.jsos.transport.rokid.PrefsGlassesStore
import com.jsos.transport.wear.PlayWearMessaging
import com.jsos.transport.wear.WearCarrier
import com.jsos.transport.wear.WearLink
import java.util.UUID
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Wires Core for the running app: Keystore-backed secret storage, the persistent device
 * identity, the gateway settings and one [OpenClawClient] that lives as long as the process.
 */
class CoreContainer(
    private val context: Context,
    override val clientVersion: String,
) : CoreRuntime {
    // Redacted lines only: the client and the stores never pass tokens, keys or message content.
    private val log: (String) -> Unit = { Log.i(TAG, it) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cipher: SecretCipher = KeystoreSecretCipher().also {
        com.jsos.phone.data.migration.LegacyPublicUpgrade.run(context, it, log)
    }
    private val identityStore = AndroidIdentityStore(context, cipher, log)
    private val settingsStore = GatewaySettingsStore(context, cipher, log)
    private val identity = DeviceIdentity.load(identityStore)

    private val sessionVisibility = SessionVisibilityStore(context)

    override val client: OpenClawClient =
        OpenClawClient(
            identity = identity,
            log = log,
            readLastSession = sessionVisibility::lastOpened,
            saveLastSession = sessionVisibility::rememberOpened,
            // A private overlay may put the gateway behind a login proxy (ExtensionGatewayAccess).
            handshakeHeaders = { origin ->
                gatewayAccess().fold(emptyMap()) { all, access ->
                    all +
                        access.headers(origin)
                }
            },
            sessionListFilters = { url ->
                gatewayAccess().fold(emptyMap()) { all, access ->
                    all +
                        access.sessionFilters(url)
                }
            },
        )

    /** What the gateway waits on the user for (approvals, an agent's questions); the glasses show it as cards. */
    private val approvals = Approvals(client, scope, log = log)

    private fun gatewayAccess(): List<ExtensionGatewayAccess> =
        extensions.mapNotNull { runCatching { it.gatewayAccess() }.getOrNull() }

    @Volatile private var liveStartedFromGlasses = false
    private val liveCompanionOwner = MutableStateFlow<AttachmentOwner?>(null)
    private val talkVisualOutput = com.jsos.phone.audio.TalkVisualOutput()
    private val route = TalkAudioRoute(context, log)
    private val _talkOutput = MutableStateFlow("phone speaker")
    override val talkOutput: StateFlow<String> = _talkOutput.asStateFlow()
    override val talk: TalkSession by lazy {
        TalkSession(client, AndroidTalkAudioInput(log), AndroidTalkAudioOutput(log, onSpeechMotion = talkVisualOutput::offer), log = log).also { session ->
            // Final Live Talk transcripts show up in the chat like typed messages (local until
            // the next history load; the gateway keeps its own record of the call).
            scope.launch {
                session.transcripts.filter { it.final && it.text.isNotBlank() }.collect { line ->
                    val role = if (line.role.equals("user", ignoreCase = true)) Role.User else Role.Assistant
                    client.appendLocalMessage(role, line.text, voice = true)
                    if (role == Role.User) withContext(Dispatchers.Main.immediate) {
                        if (session.isCurrentUserCommand(line)) runAddressedLiveCommand(line.text, liveStartedFromGlasses)
                    }
                }
            }
        }
    }

    // The recogniser the user chose: the phone's own, or whole utterances to OpenAI, ElevenLabs (with
    // the keys the reading voice uses) or one an extension adds - with his words, without a silent
    // fallback (accuracy first).
    private val openAiTranscriber = OpenAiTranscriber(key = { ttsStore.settings.value.openAiKey })
    private val elevenLabsTranscriber = ElevenLabsTranscriber(key = { ttsStore.settings.value.elevenLabsKey })
    private val extensionTranscribers = MutableStateFlow<List<Transcriber>>(emptyList())

    private fun transcribers(): List<Transcriber> =
        listOf(openAiTranscriber, elevenLabsTranscriber) + extensionTranscribers.value

    override val speech: SpeechRecognition =
        ChosenSpeechRecognition(
            phone = AndroidSpeechRecognizer(context, log),
            transcribers = ::transcribers,
            choice = { recognitionState.value.choice },
            // Dictation from the glasses hears only through theirs (2.x), never the phone's own microphone.
            capture = AndroidPcmCapture(glassesOnly = { glassesMicOnly }, glassesInput = { route.glassesInput() }),
            vocabulary = ::vocabulary,
            scope = scope,
            log = log,
        )
    override val speechLanguage: String?
        get() = settings.value.locale.takeIf { it.isNotBlank() }
    private val voiceSettings = VoiceSettingsStore(context)

    private val recognitionState by lazy {
        // Until the user chooses: OpenAI when its key is there (as before), the phone otherwise.
        val initial = voiceSettings.recognizer ?: if (ttsStore.settings.value.openAiKey.isNotBlank()) {
            OpenAiTranscriber.ID
        } else ChosenSpeechRecognition.PHONE
        MutableStateFlow(RecognitionSettings(initial, voiceSettings.recognitionWords))
    }
    override val recognition: StateFlow<RecognitionSettings> get() = recognitionState

    override fun saveRecognition(settings: RecognitionSettings) {
        voiceSettings.recognizer = settings.choice
        voiceSettings.recognitionWords = settings.words
        recognitionState.value = settings
        log("recognition: ${settings.choice}, ${Vocabulary.parse(settings.words).size} own word(s)")
    }

    override fun recognitionOptions(): List<RecognitionOption> =
        listOf(RecognitionOption(ChosenSpeechRecognition.PHONE, "PHONE")) +
            transcribers().map { RecognitionOption(it.id, it.label, it.unavailable()) }

    /** The gateway's agent names, again after every connect; the recognisers expect them. */
    @Volatile
    private var agentNames: List<String> = emptyList()

    private fun vocabulary(): List<String> =
        Vocabulary.build(
            Vocabulary.BASE,
            agentNames,
            Vocabulary.parse(recognitionState.value.words),
            extensions.flatMap { extension -> runCatching { extension.vocabulary() }.getOrDefault(emptyList()) },
        )

    override val phoneDictationPreview = com.jsos.phone.hud.HudPhoneDictationPreview()
    private val displayStore = HudDisplayStore(context)
    private val uiLanguageState = MutableStateFlow(UiLanguages.normalizedTag(displayStore.uiLanguage).orEmpty())
    override val uiLanguage: StateFlow<String> = uiLanguageState.asStateFlow()
    private val resolvedUiLanguage = MutableStateFlow(
        UiLanguages.resolvedTag(uiLanguage.value, context.resources.configuration.locales),
    )
    private val noticeStore = HudNotificationStore(context)

    private data class PendingGlassesNotice(
        val id: String,
        val appId: String,
        val manager: GlassesLinkManager,
        val ready: HudLinkState.Ready,
        val coreSession: String,
        val chatWindow: Long,
        val selection: String,
        val expiresAt: Long,
        val containsPreview: Boolean,
        val prepare: () -> Boolean,
    )

    // Owned by linkScope on the main thread. The private destination never leaves Core.
    private var glassesNotice: PendingGlassesNotice? = null
    private var glassesNoticeExpiry: Job? = null
    private val hudWeather = HudWeatherSource(context)
    private val talkVisualOn = MutableStateFlow(displayStore.talkVisualEnabled)
    private val hudDisplay = MutableStateFlow(displayStore.display)
    private val layoutSelection = hudDisplay.map { it.layout }
        .stateIn(scope, SharingStarted.Eagerly, hudDisplay.value.layout)
    private val menuSelection = hudDisplay.map { it.menuStyle }
        .stateIn(scope, SharingStarted.Eagerly, hudDisplay.value.menuStyle)

    /** Whether Core asked Rokid to record; best effort, as in 2.x - the glasses do not report back. */
    private val arRecording = MutableStateFlow(false)

    /**
     * Rokid's AR capture runs on the glasses, so Core only asks the HUD for it. The menu has just
     * closed; the short wait lets the display show the conversation again before Rokid captures it.
     */
    private fun runAr(action: HudAction) {
        val kind =
            when (action) {
                HudAction.AR_PICTURE -> HudCommandKinds.AR_PICTURE
                HudAction.AR_RECORD_START -> HudCommandKinds.AR_RECORD_START
                HudAction.AR_RECORD_STOP -> HudCommandKinds.AR_RECORD_STOP
                else -> return
            }
        linkScope.launch {
            delay(AR_SETTLE_MS)
            if (sendHudCommand(kind) && kind != HudCommandKinds.AR_PICTURE) {
                arRecording.value = kind == HudCommandKinds.AR_RECORD_START
            }
        }
    }

    /** 2.x SRC: the reading voice one provider on (Android, ElevenLabs, OpenAI), kept like the phone's choice. */
    private fun cycleTtsSource() {
        val current = ttsStore.settings.value
        val next = TtsProvider.entries[(current.provider.ordinal + 1) % TtsProvider.entries.size]
        ttsStore.save(current.copy(provider = next))
        if (!ttsStore.settings.value.usable) notice("${next.label} is not set up on the phone; the phone voice reads.")
    }

    /** Something only the glasses can do; false (with a notice unless [quiet]) while they are not linked. */
    private fun sendHudCommand(
        kind: String,
        value: String = "",
        quiet: Boolean = false,
        chatPin: HudChatPinCommand? = null,
    ): Boolean {
        val body = ProtocolJson.codec.encodeToJsonElement(HudCommandBody.serializer(), HudCommandBody(kind, value, chatPin))
        val sent = glasses.send(SurfaceTypes.HUD_COMMAND, body)
        log("hud command $kind sent=$sent")
        if (!sent && !quiet) notice("The glasses are not linked.")
        return sent
    }

    /** Closing the HUD also ends Core's active capture/call and current playback. */
    private fun onHudClosed() {
        stopContinuousListening()
        measurements.select(null)
        setManualHudDark(false)
        if (dictation.value.listening || extensionDictation != null) cancelDictation()
        stopLiveTalk()
        tts.stop()
    }

    private fun exitGlasses(): Boolean {
        onHudClosed()
        return sendHudCommand(HudCommandKinds.EXIT, quiet = true)
    }

    private val ringStore = RingChoiceStore(context)
    private val ringChoice = MutableStateFlow(ringStore.choice)
    private var ringShortcut: ExtensionRingShortcut? = null

    /** The glasses keep the ring's tap actions; they get Core's choice on every change and every new link. */
    private fun sendRingActions(quiet: Boolean = false) {
        val choice = ringChoice.value
        val triple =
            choice.triple.takeUnless { it == RingTapAction.EXTENSION && ringShortcut == null }
                ?: RingTapAction.TRIPLE_DEFAULT
        sendHudCommand(HudCommandKinds.RING_ACTIONS, RingTapAction.encode(triple, choice.quadruple), quiet)
    }

    private fun runRingShortcut() {
        if (ringChoice.value.triple != RingTapAction.EXTENSION || glasses.state.value !is HudLinkState.Ready) return
        val shortcut = ringShortcut ?: return
        runCatching { shortcut.trigger() }
            .onSuccess { result ->
                log("ring extension triggered=${result.handled}")
                if (result.handled) result.openHudAppId?.let { hudProjection?.openApp(it) }
            }
            .onFailure { log("ring extension failed (${it.javaClass.simpleName})") }
    }

    /** The ring boxes on the glasses menu: tap actions cycle and are kept, the rest goes to the glasses. */
    private fun runRing(action: HudAction) {
        when (action) {
            HudAction.RING_TRIPLE, HudAction.RING_QUADRUPLE -> {
                val current = ringChoice.value
                val next =
                    if (action == HudAction.RING_TRIPLE) {
                        current.copy(triple = current.triple.next(allowExtension = ringShortcut != null))
                    } else {
                        current.copy(quadruple = current.quadruple.next())
                    }
                ringStore.choice = next
                ringChoice.value = next
                sendRingActions()
            }
            HudAction.RING_PAIR -> if (sendHudCommand(HudCommandKinds.RING_RECONNECT)) {
                notice("Looking for the R08 ring. Keep it close and awake.")
            }
            HudAction.RING_SETUP -> sendHudCommand(HudCommandKinds.RING_SETUP)
            HudAction.RING_FORGET -> {
                if (pendingRingForget != null) return
                val id = UUID.randomUUID().toString()
                pendingRingForget = id
                if (!sendHudCommand(HudCommandKinds.RING_FORGET, id)) {
                    pendingRingForget = null
                    return
                }
                notice("Removing the R08 pairing…")
                linkScope.launch {
                    delay(10_000)
                    if (pendingRingForget == id) {
                        pendingRingForget = null
                        notice("The glasses did not confirm removal of the R08 pairing.")
                    }
                }
            }
            else -> Unit
        }
    }

    /** SIZE and the DISPLAY rows on the glasses menu: the setting changes and is kept. */
    private fun changeDisplay(action: HudAction) =
        updateHudDisplay { current ->
            when (action) {
                HudAction.SIZE -> current.nextPosition()
                HudAction.TEXT_EXTRA_SMALL -> current.withTextSize(ViewSize.COMPACT, ViewCompactTextSize.EXTRA_SMALL)
                HudAction.TEXT_SMALL -> current.withTextSize(ViewSize.COMPACT, ViewCompactTextSize.SMALL)
                HudAction.TEXT_COMPACT -> current.withTextSize(ViewSize.COMPACT)
                HudAction.TEXT_NORMAL -> current.withTextSize(ViewSize.NORMAL)
                HudAction.TEXT_COMFORTABLE -> current.withTextSize(ViewSize.COMFORTABLE)
                HudAction.TEXT_LARGE -> current.withTextSize(ViewSize.LARGE)
                HudAction.OWN_MESSAGES -> current.toggleOwn()
                else -> current
            }
        }

    @Synchronized
    private fun updateHudDisplay(change: (HudDisplay) -> HudDisplay) {
        val current = hudDisplay.value
        val next = change(current)
        if (next == current) return
        displayStore.display = next
        hudDisplay.value = next
        log("hud display ${next.position} ${next.size} own=${next.showOwn} layout=${next.layout} menu=${next.menuStyle}")
    }

    private val _hiddenSessions = MutableStateFlow(sessionVisibility.hidden)
    override val hiddenSessions: StateFlow<Set<String>> = _hiddenSessions.asStateFlow()

    override fun setSessionHidden(
        key: String,
        hidden: Boolean,
    ) {
        val next = if (hidden) _hiddenSessions.value + key else _hiddenSessions.value - key
        sessionVisibility.hidden = next
        _hiddenSessions.value = next
        log("session visibility changed, ${next.size} hidden")
    }

    private val _hiddenModels = MutableStateFlow(sessionVisibility.hiddenModels)
    override val hiddenModels: StateFlow<Set<String>> = _hiddenModels.asStateFlow()

    override fun setModelHidden(
        ref: String,
        hidden: Boolean,
    ) {
        val key = ref.trim().lowercase()
        if (key.substringBefore('/').isBlank() || key.substringAfter('/', "").isBlank()) return
        synchronized(sessionVisibility) {
            val before = _hiddenModels.value
            val next = if (hidden) before + key else before - key
            if (next == before) return
            sessionVisibility.hiddenModels = next
            _hiddenModels.value = next
        }
    }

    private val ttsStore = TtsSettingsStore(context, cipher, log)
    override val ttsSettings: StateFlow<TtsSettings> get() = ttsStore.settings

    override fun saveTtsSettings(settings: TtsSettings) {
        val previous = readingOutput()
        ttsStore.save(settings)
        if (previous != TtsOutput.OFF && readingOutput() == TtsOutput.OFF) tts.stop()
    }

    private val cloudSpeech = CloudSpeech()

    override suspend fun elevenLabsVoices(key: String): List<TtsVoice> = cloudSpeech.elevenLabsVoices(key)

    override val tts: TtsPlayback by lazy {
        TtsPlayback(
            client = client,
            talk = talk,
            engine =
                SwitchingTtsEngine(
                    settings = { ttsStore.settings.value },
                    device =
                        AndroidTtsEngine(
                            context,
                            languageTag = { speechLanguage },
                            speechRate = { ttsStore.settings.value.speed },
                            log = log,
                        ),
                    cloud = cloudSpeech,
                    player = MediaClipPlayer(context, log),
                    scope = scope,
                    onFallback = { reason -> notice("Cloud voice failed ($reason). The phone voice reads instead.") },
                    log = log,
                ),
            scope = scope,
            enabledInitially = voiceSettings.ttsEnabled,
            onEnabledChanged = { voiceSettings.ttsEnabled = it },
            output = ::readingOutput,
            route = ::routeReading,
            onReadingMotion = talkVisualOutput::offerReading,
            log = log,
        )
    }
    override val settings: StateFlow<GatewaySettings> get() = settingsStore.settings

    private val chatNames by lazy { extensions.firstNotNullOfOrNull { it.chatNames() } }

    override val chatAliasOption: String? get() = chatNames?.label

    override fun setChatAlias(enabled: Boolean) = settingsStore.setChatAlias(enabled)

    override val displayedSessions: StateFlow<List<SessionInfo>> by lazy {
        combine(client.sessions, settings.map { it.useChatAlias }.distinctUntilChanged()) { sessions, useAlias ->
            if (useAlias) sessions.map { namedSession(it, useAlias = true) } else sessions
        }.stateIn(
            scope,
            SharingStarted.Eagerly,
            client.sessions.value.map { namedSession(it, settings.value.useChatAlias) },
        )
    }

    private fun namedSession(
        session: SessionInfo,
        useAlias: Boolean,
    ): SessionInfo {
        val alias = if (useAlias) chatNames?.alias?.invoke(session) else null
        return if (alias == null) session else session.copy(presentationName = alias)
    }
    override val deviceId: String get() = identity.deviceId

    // Glasses link (phase E): one manager on the main thread; carriers are the Rokid SDK paths.
    val rokidCredentials = RokidCredentialStore(context, cipher, log)
    private val glassesStore = PrefsGlassesStore(context)
    private val linkScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val measurements: PhoneMeasurements by lazy {
        PhoneMeasurements(linkScope, { com.jsos.phone.data.speedUpdates(context) },
            { com.jsos.phone.data.readLastPressure(context) }, ::requestWatchPulse,
            { id, metric, start -> glasses.requestRingMeasurement(id, metric, start) })
    }

    val glasses: GlassesLinkManager by lazy {
        GlassesLinkManager(
            self = HelloBody(surface = "core", app = clientVersion, scopedPromptInput = true),
            scope = linkScope,
            factory =
                AndroidCarrierFactory(
                    context = context,
                    credentials = rokidCredentials,
                    store = glassesStore,
                    hudPackage = HUD_PACKAGE,
                    hudActivity = HUD_ACTIVITY,
                    onKey = ::onGlassesKey,
                    log = log,
                ),
            store = glassesStore,
            log = log,
        ).also { manager ->
            talkVisualOutput.attach(linkScope, manager.state, talk.state, talkVisualOn, { manager.localSession }) { frame ->
                manager.send(
                    com.jsos.core.protocol.HudTalkFrame.TYPE,
                    ProtocolJson.codec.encodeToJsonElement(com.jsos.core.protocol.HudTalkFrame.serializer(), frame),
                )
            }
            // The gateway's approvals and questions as 2.x's cards, over everything on the glasses.
            val prompts =
                HudPrompts(
                    approvals = approvals.approvals,
                    questions = approvals.questions,
                    decide = approvals::decide,
                    answer = approvals::answer,
                    cancel = approvals::cancel,
                    onSpeak = ::listenForCard,
                    voiceConnection = {
                        (manager.state.value as? HudLinkState.Ready)?.let { manager.localSession to it.peerSession }
                    },
                    onStopSpeaking = ::cancelDictation,
                    scope = linkScope,
                    log = log,
                )
            prompts.start()
            // A new card lights the display over the direct link even without Wake on Stream (2.x).
            linkScope.launch {
                prompts.showing.filterNotNull().collect {
                    if (continuousRecording) stopContinuousListening()
                    if (!manualHudDark) manager.wakeDisplay()
                }
            }
            val linked = manager.state.map { it is HudLinkState.Ready }
            val peerSessions = manager.state.map { (it as? HudLinkState.Ready)?.peerSession }
            val hudOptions =
                combine(ringStatus, darkHudVoiceState, manager.state, talkVisualOn,
                    noticeStore.settings.map { it.enabled }.distinctUntilChanged()) { ring, darkVoice, link, visualOn, noticesOn ->
                    val peer = link as? HudLinkState.Ready
                    HudMenuState(
                        ringStatus = ring,
                        darkHudVoice = darkVoice,
                        talkVisualLabel = peer?.talkVisual,
                        appNoticesEnabled = noticesOn.takeIf { peer?.appNotices == true },
                        measurementsAvailable = peer?.ringMetrics == true,
                        photoAnalysisAvailable = peer != null,
                        talkVisualEnabled = visualOn,
                    )
                }
            val localizedHudOptions =
                combine(hudOptions, uiLanguage, resolvedUiLanguage.map { UiResources(context, it) }) { options, tag, strings ->
                    options.copy(uiLanguage = tag, uiResources = strings)
                }
            val hudOptionsWithMeasurement = combine(localizedHudOptions, measurements.state) { options, reading ->
                if (!options.measurementsAvailable) return@combine options
                val label = reading.id?.let(HudMenus::measurementLabel)
                options.copy(
                    selectedMeasurement = reading.id,
                    measurement = label?.let { HudMeasurement(it, reading.value.take(32), reading.detail.take(96), reading.observedAtMs) },
                )
            }
            // Whatever the feed shows, the glasses show: one document per change while linked.
            val projection =
                HudProjection(
                    prompts = prompts,
                    dictation = dictation,
                    photoNotes = photoNotes,
                    client = client,
                    reading = tts.readingSource,
                    companionLive = combine(liveCompanionOwner, talk.state, talkVisualOutput.audibleLive) { owner, call, audible ->
                        owner?.takeIf { call == TalkState.Listening || call == TalkState.Speaking }?.let {
                            com.jsos.phone.hud.HudLiveVoice(it, audible)
                        }
                    },
                    liveInputLevel = { talk.micLevel.value / 100f },
                    playout = talkVisualOutput.playoutTurns,
                    outputLevel = { owner, source, generation ->
                        val active = if (source != null) tts.ownsReading(source, generation)
                            else talk.isActive && liveCompanionOwner.value == owner
                        if (active) talkVisualOutput.measuredLevel(source != null, generation) else 0f
                    },
                    queuedReading = tts.queuedReading,
                    phoneDictation = phoneDictationPreview.state,
                    microphoneTurns = combine(phoneDictationPreview.meter.activeTurn, manager.state) { turn, state ->
                        turn.takeIf { (state as? HudLinkState.Ready)?.microphoneLevel == true }
                    },
                    weather = hudWeather.whileConnected(linked),
                    weatherEnabled = hudWeather.enabled,
                    navigation = MapsNavigationListener.whileConnected(linked),
                    failedInputs = hudRecovery.failed.map { failed -> failed.mapValues { it.value.input() } },
                    peer = peerSessions,
                    talking = talk.state.map { it.isRunning },
                    spoken = spokenLines,
                    notice = notices,
                    hidden = hiddenSessions,
                    hiddenModels = hiddenModels,
                    displayedSessions = displayedSessions,
                    staged = combine(client.currentSessionKey, client.connectionState, photoView, photos.photos) { _, _, viewId, shelf ->
                        waitingPhotos(photoOwner(viewId), shelf).map { it.preview }
                    },
                    onPhotoViewChanged = { photoView.value = it },
                    onLeaveConversation = ::stopContinuousListening,
                    display = hudDisplay,
                    apps = hudApps,
                    // Labels and marks follow the state: END while a call runs, TTS ON, the size in use, ...
                    menu =
                        combine(
                            combine(talk.state, tts.enabled, dictation, ::Triple),
                            hudDisplay,
                            arRecording,
                            ringChoice,
                            combine(ttsStore.settings, sendAuto, hudOptionsWithMeasurement, continuousListening) { voice, auto, options, listening ->
                                Triple(voice, auto, options.copy(continuousListening = listening))
                            },
                        ) { (call, speaking, heard), display, recording, ring, (voice, auto, options) ->
                            options.copy(
                                talking = call.isRunning || heard.listening,
                                speaking = speaking,
                                display = display,
                                arRecording = recording,
                                ring = ring,
                                voice = voice.provider.label,
                                sendAuto = auto,
                                ttsOut = voice.output.name,
                            )
                        },
                    send = { document ->
                        val body = ProtocolJson.codec.parseToJsonElement(HudDocumentJson.encode(document))
                        manager.send(SurfaceTypes.HUD_DOCUMENT, body)
                    },
                    sendPatch = { patch ->
                        val body = ProtocolJson.codec.parseToJsonElement(HudPatchJson.encode(patch))
                        manager.send(SurfaceTypes.HUD_PATCH, body)
                    },
                    scope = linkScope,
                    log = log,
                )
            projection.start()
            hudProjection = projection
            manager.answerMicrophoneReads(linkScope, phoneDictationPreview.meter, projection)
            val router =
                HudInputRouter(
                    client = client,
                    projection = projection,
                    prompts = prompts,
                    onVoice = ::voiceFromGlasses,
                    onContinuousListen = { toggleContinuousListening(manager, projection) },
                    onHudHidden = ::stopContinuousListening,
                    onPhoto = { takeGlassesPhoto(manager) },
                    onPhotoAnalysis = { analyzePhotoInGlassesChat(manager) },
                    onTts = { tts.toggle() },
                    onTtsSource = ::cycleTtsSource,
                    // Slash commands as the phone sends them; `/model` refreshes the model list after it.
                    onCommand = { command -> scope.launch { runCatching { client.sendSlashCommand(command) } } },
                    onDisplay = ::changeDisplay,
                    onUiLanguage = ::setUiLanguage,
                    onAr = ::runAr,
                    onRing = ::runRing,
                    onRingExtension = ::runRingShortcut,
                    onManualDarkChanged = { dark ->
                        (manager.state.value as? HudLinkState.Ready)?.let { peer ->
                            observedHudDark.value = peer.peerSession to dark
                        }
                        if (dark) stopContinuousListening()
                        setManualHudDark(dark)
                    },
                    onDarkVoice = {
                        if (manualHudDark &&
                            (!prompts.active || talk.isActive || dictation.value.listening)
                        ) {
                            projection.toContent()
                            voiceFromGlasses()
                        }
                    },
                    onSendPhotos = { sendStaged() },
                    onRemovePhoto = { index ->
                        val retry = currentHudRetry()
                        if (retry == null) photos.removeAt(index) { it.owner == photoOwner() } else hudRecovery.edit(retry, index)
                    },
                    onClearText = ::clearDictation,
                    onSendMode = ::toggleSendMode,
                    onTtsOut = ::cycleTtsOutput,
                    onDarkHudVoice = { hud.setDarkHudVoice(!darkHudVoiceState.value) },
                    onTalkVisualEnabled = { enabled -> hud.setTalkVisualEnabled(enabled) },
                    onAppNoticesEnabled = noticeStore::setEnabled,
                    onAppNoticeAction = { id, open -> handleGlassesNoticeAction(manager, id, open) },
                    readyHudPeer = { (manager.state.value as? HudLinkState.Ready)?.peerSession },
                    localHudSession = { manager.localSession },
                    onMeasurement = measurements::select,
                    onNewSession = { scope.launch { runCatching { client.createSession() } } },
                    onExit = { exitGlasses() },
                    onHudClosed = ::onHudClosed,
                    hidden = { hiddenSessions.value },
                    onShowSession = { key -> setSessionHidden(key, hidden = false) },
                    onShowModel = { ref -> setModelHidden(ref, hidden = false) },
                    log = log,
                )
            linkScope.launch { manager.incoming.collect(router::handle) }
            manager.forwardAppNotices(linkScope, noticeStore)
            linkScope.launch {
                combine(manager.state, client.currentSessionKey, client.connectionState) { _, _, _ -> Unit }.collect {
                    if (continuousTarget?.invoke() == false) stopContinuousListening()
                }
            }
            linkScope.launch {
                manager.state.collect { ready ->
                    if (glassesNotice?.let { it.manager === manager && it.ready !== ready } == true) {
                        clearGlassesNotice()
                    }
                }
            }
            linkScope.launch {
                MapsNavigationListener.hudNotices.collect { notice ->
                    if (notice.clearsAll && glassesNotice?.manager === manager) clearGlassesNotice()
                }
            }
            linkScope.launch {
                noticeStore.settings.collect { preferences ->
                    val pending = glassesNotice ?: return@collect
                    if (pending.manager === manager && (!preferences.enabled || (pending.containsPreview && !preferences.preview))) {
                        clearGlassesNotice(removeFromHud = true)
                    }
                }
            }
            linkScope.launch {
                val screenOff = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        if (intent.action == Intent.ACTION_SCREEN_OFF && glassesNotice?.manager === manager) {
                            clearGlassesNotice(removeFromHud = true)
                        }
                    }
                }
                ContextCompat.registerReceiver(
                    context, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                try {
                    awaitCancellation()
                } finally {
                    context.unregisterReceiver(screenOff)
                }
            }
            measurements.listenToRing(manager, linkScope, peerSessions)
            // What only the glasses know: the ring, for RING TOOLS.
            linkScope.launch {
                manager.incoming.filter { it.type == SurfaceTypes.HUD_STATUS }.collect { envelope ->
                    runCatching { ProtocolJson.codec.decodeFromJsonElement(HudStatusBody.serializer(), envelope.body) }
                        .getOrNull()
                        ?.let { status ->
                            ringStatus.value = status.ring
                            log("glasses ring ${status.ring}")
                            status.ringForget?.takeIf { it.id == pendingRingForget }?.let { result ->
                                pendingRingForget = null
                                notice(if (result.forgotten) "The ring is no longer paired." else "Could not remove the R08 pairing.")
                            }
                        }
                }
            }
            // A glasses app that (re)connects gets the ring's tap actions again.
            linkScope.launch {
                peerSessions.distinctUntilChanged().collect { peer ->
                    if (peer != null) {
                        sendRingActions(quiet = true)
                        sendWakeOnStream(quiet = true)
                        sendDarkHudVoice(quiet = true)
                        sendHudCommand(HudCommandKinds.UI_LANGUAGE, resolvedUiLanguage.value, quiet = true)
                    }
                }
            }
        }
    }
    override val hudLink: StateFlow<HudLinkState> get() = glasses.state
    private val scanner by lazy { BleGlassesScanner(context, log) }

    // The watch runs the same link over the Wear Data Layer; Core is `core` on both links.
    private val watch: WearLink by lazy {
        WearLink(
            surface = "core",
            appVersion = clientVersion,
            scope = linkScope,
            carrier = { WearCarrier(PlayWearMessaging(context, log), linkScope, log) },
            log = log,
        )
    }
    private val watchPulsePort by lazy {
        PhoneWatchPulse(watch) { id, bpm, measuredAt, status -> measurements.watchPulse(id, bpm, measuredAt, status) }
    }
    private suspend fun requestWatchPulse(requestId: String, start: Boolean): Boolean =
        withContext(Dispatchers.Main.immediate) { watchPulsePort.request(requestId, start) }

    override val watchLink: StateFlow<LinkState> get() = watch.state

    /**
     * The direct temple key toggles our call. Hi Rokid keeps control of the native assistant;
     * its start event is just an observation for extensions.
     */
    private fun onGlassesKey(key: GlassesKey) {
        log("glasses key $key")
        if (key != GlassesKey.AI_KEY_DOWN) return
        if (glassesStore.preferredCarrier != CarrierKind.DIRECT) {
            extensions.forEach { extension ->
                runCatching { extension.onNativeAiStart() }
                    .onFailure { log("native assistant observer failed (" + it.javaClass.simpleName + ")") }
            }
            log("glasses key handled by Hi Rokid")
            return
        }
        if (talk.isActive) stopLiveTalk() else startLiveTalk(fromGlasses = true)
    }

    /**
     * The latest line of a running call, so the surfaces can show it while it is being said.
     * Cleared when the call ends, otherwise the last sentence would hang there.
     */
    private val spokenLines: StateFlow<Pair<String, String>?> by lazy {
        val lines = MutableStateFlow<Pair<String, String>?>(null)
        scope.launch {
            talk.transcripts.collect { line -> if (line.text.isNotBlank()) lines.value = line.role to line.text }
        }
        scope.launch { talk.state.collect { state -> if (!state.isRunning) lines.value = null } }
        lines
    }

    /**
     * A short word from Core to the wearer, for things only the phone knows: a call that failed
     * and why, or a missing permission. It stands on the glasses and the watch for a while and
     * gives way to the next call.
     */
    private val notices = MutableStateFlow<String?>(null)
    private var noticeTimer: Job? = null

    private fun notice(text: String) {
        log("notice: $text")
        noticeTimer?.cancel()
        notices.value = text
        noticeTimer =
            scope.launch {
                delay(NOTICE_MS)
                notices.value = null
            }
    }

    private var lastReplyHudStartAt: Long? = null
    private var replyWakeRetry: Job? = null

    private fun incomingReply(displayName: String) {
        val label = displayName.filterNot(Char::isISOControl).trim().take(REPLY_LABEL_CHARS)
        if (label.isEmpty()) return
        linkScope.launch {
            if (!wakeState.value || manualHudDark) {
                log("reply wake skipped: disabled or manually dark")
                return@launch
            }
            val manager = glasses
            val gateway = settings.value
            replyWakeRetry?.cancel()
            replyWakeRetry = null
            if (sendReplyWake(manager, label)) return@launch
            replyWakeRetry = linkScope.launch retry@{
                withTimeoutOrNull(REPLY_HUD_RETRY_WINDOW_MS) {
                    // A rejected send can briefly leave the link state showing Ready.
                    delay(REPLY_HUD_RETRY_DELAY_MS)
                    manager.state.first { it is HudLinkState.Ready }
                } ?: return@retry
                if (manager === glasses && settings.value == gateway && wakeState.value && !manualHudDark) {
                    sendReplyWake(manager, label)
                }
            }
        }
    }

    private fun sendReplyWake(manager: GlassesLinkManager, label: String): Boolean {
        val ready = manager.state.value as? HudLinkState.Ready ?: return false
        val body = ProtocolJson.codec.encodeToJsonElement(
            HudCommandBody.serializer(),
            HudCommandBody(HudCommandKinds.REPLY_NOTICE, label),
        )
        val sent = manager.send(SurfaceTypes.HUD_COMMAND, body)
        log("reply wake command queued=$sent")
        if (!sent) return false
        if (manager.hasManagedHudCamera || micOwner != null) return true
        if (ready.carrier != CarrierKind.HI_ROKID) {
            manager.wakeDisplay()
            return true
        }
        // The HUD process holds the notice while Hi Rokid opens the Activity.
        val apps = manager.apps ?: return true
        val now = android.os.SystemClock.elapsedRealtime()
        val last = lastReplyHudStartAt
        if (last == null || now - last >= REPLY_HUD_START_GAP_MS) {
            lastReplyHudStartAt = now
            apps.startHud { opened -> log("reply wake HUD open=$opened") }
        }
        return true
    }

    private fun clearNotice() {
        noticeTimer?.cancel()
        notices.value = null
    }

    /** The watch shows the same conversation, sized for a round screen, and answers the same way. */
    private fun startWatchProjection() {
        val projection =
            HudProjection(
                client = client,
                peer = watch.state.map { (it as? LinkState.Ready)?.peer?.takeUnless { peer -> peer.watchControls }?.session },
                talking = talk.state.map { it.isRunning },
                spoken = spokenLines,
                notice = notices,
                hidden = hiddenSessions,
                send = { document ->
                    val body = ProtocolJson.codec.parseToJsonElement(HudDocumentJson.encode(document))
                    watch.send(SurfaceTypes.HUD_DOCUMENT, body)
                },
                scope = linkScope,
                maxMessages = HudProjection.WATCH_MESSAGES,
                maxCharsOlder = HudProjection.WATCH_CHARS_OLDER,
                maxCharsLatest = HudProjection.WATCH_CHARS_LATEST,
                name = "watch",
                log = log,
            )
        projection.start()
        val router =
            HudInputRouter(
                client = client,
                projection = projection,
                onVoice = { if (talk.isActive) stopLiveTalk() else startLiveTalk() },
                onPhoto = { takeGlassesPhoto(glasses) },
                hidden = { hiddenSessions.value },
                log = log,
            )
        linkScope.launch {
            watch.incoming.collect { envelope ->
                val peer = (watch.state.value as? LinkState.Ready)?.peer
                if (peer?.surface == "watch" && !peer.watchControls) router.handle(envelope)
            }
        }
        WatchCompanion(
            watch = watch, client = client, displayed = displayedSessions, channels = watchChannels,
            hiddenSessions = hiddenSessions, hiddenModels = hiddenModels,
            talk = talk.state, spoken = spokenLines, liveOutput = talkOutput,
            ttsOutput = ttsSettings.map { it.output }.stateIn(linkScope, SharingStarted.Eagerly, ttsSettings.value.output),
            hud = glasses.state, hudReported = observedHudDark, darkVoice = darkHudVoiceState,
            uiLanguage = uiLanguage, setUiLanguage = ::setUiLanguage, resolvedUiLanguage = resolvedUiLanguage,
            setOutput = { output -> saveTtsSettings(ttsSettings.value.copy(output = output)) },
            setLive = { start ->
                if (start && !talk.isActive) startLiveTalk() else if (!start && talk.isActive) stopLiveTalk()
                talk.isActive == start
            },
            setDark = { dark -> sendHudCommand(HudCommandKinds.MANUAL_DARK_SET, if (dark) "on" else "off", quiet = true) },
            scope = linkScope,
        ).start()
    }

    /** The ring as the glasses last reported it (`RingStatus`). */
    private val ringStatus = MutableStateFlow("")
    private var pendingRingForget: String? = null

    /** 2.x "Wake on Stream" and the glasses brightness (direct link), as the wearer set them. */
    private val wakeState = MutableStateFlow(displayStore.wakeOnStream)
    private val observedHudDark = MutableStateFlow<Pair<String, Boolean>?>(null)
    private val darkHudVoiceState = MutableStateFlow(displayStore.darkHudVoice)
    @Volatile
    private var manualHudDark = false

    private fun setManualHudDark(dark: Boolean) {
        val active = dark && darkHudVoiceState.value
        if (manualHudDark == active) return
        manualHudDark = active
        if (active) replyWakeRetry?.cancel()
        tts.setForcedEnabled(active)
        if (!active && (!tts.enabled.value || readingOutput() == TtsOutput.OFF)) {
            if (tts.enabled.value) tts.stop()
            routeReading(null)
        }
        log("HUD manually dark=$active")
    }
    private val brightnessState = MutableStateFlow(glassesStore.glassBrightness)

    private fun applyDirectBrightness(level: Int): Boolean {
        val clamped = level.coerceIn(GlassesDisplay.MIN_BRIGHTNESS, GlassesDisplay.MAX_BRIGHTNESS)
        glassesStore.glassBrightness = clamped
        brightnessState.value = clamped
        return !manualHudDark && glasses.refreshDisplaySettings()
    }

    private fun sendWakeOnStream(quiet: Boolean) =
        sendHudCommand(HudCommandKinds.WAKE_ON_STREAM, if (wakeState.value) "on" else "off", quiet = quiet)

    override fun setUiLanguage(tag: String) {
        val validTag = UiLanguages.normalizedTag(tag) ?: return
        if (uiLanguageState.value == validTag) return
        displayStore.uiLanguage = validTag
        uiLanguageState.value = validTag
        refreshUiLanguage()
    }

    fun refreshUiLanguage() {
        val effectiveTag = UiLanguages.resolvedTag(uiLanguage.value, context.resources.configuration.locales)
        if (resolvedUiLanguage.value == effectiveTag) return
        resolvedUiLanguage.value = effectiveTag
        sendHudCommand(HudCommandKinds.UI_LANGUAGE, effectiveTag, quiet = true)
    }

    private fun sendDarkHudVoice(quiet: Boolean) =
        sendHudCommand(HudCommandKinds.DARK_VOICE_ENABLED, if (darkHudVoiceState.value) "on" else "off", quiet = quiet)

    override val hud: HudControls =
        object : HudControls {
            private val _keys = MutableStateFlow(RokidKeys(rokidCredentials.accessKey, rokidCredentials.clientSecret))
            override val keys: StateFlow<RokidKeys> = _keys.asStateFlow()
            private val _carrier = MutableStateFlow(glassesStore.preferredCarrier ?: CarrierKind.DIRECT)
            override val carrier: StateFlow<CarrierKind> = _carrier.asStateFlow()
            override val devices: StateFlow<List<DiscoveredGlasses>> get() = scanner.devices
            override val scanning: StateFlow<Boolean> get() = scanner.scanning
            override val canReconnect: Boolean get() = glassesStore.savedGlasses != null
            override val hiRokidInstalled: Boolean by lazy { HiRokidAuthorization.isInstalled(context) }
            override val scanPermissions: List<String> get() = scanner.requiredPermissions()

            override fun saveKeys(keys: RokidKeys) {
                rokidCredentials.save(keys.accessKey, keys.clientSecret)
                _keys.value = RokidKeys(rokidCredentials.accessKey, rokidCredentials.clientSecret)
                log("rokid keys saved, configured=${_keys.value.isConfigured}")
            }

            override fun chooseCarrier(kind: CarrierKind) {
                if (_carrier.value != kind) glasses.disconnect()
                glassesStore.preferredCarrier = kind
                _carrier.value = kind
            }

            override fun startScan(): Boolean = scanner.start()

            override fun stopScan() = scanner.stop()

            override fun pair(device: DiscoveredGlasses) {
                scanner.stop()
                _carrier.value = CarrierKind.DIRECT
                glasses.connectDirect(DirectPairing.Discovered(device.handle))
            }

            override fun reconnect(): Boolean = glasses.reconnect()

            override fun connectHiRokid(token: String) {
                _carrier.value = CarrierKind.HI_ROKID
                rokidCredentials.hiRokidToken = token
                glasses.connectHiRokid(token)
            }

            override fun disconnect() = glasses.disconnect()

            override val wakeOnStream: StateFlow<Boolean> get() = wakeState

            override fun setWakeOnStream(on: Boolean) {
                if (!on) replyWakeRetry?.cancel()
                displayStore.wakeOnStream = on
                wakeState.value = on
                sendWakeOnStream(quiet = true)
            }

            override val talkVisualEnabled: StateFlow<Boolean> get() = talkVisualOn

            override fun setTalkVisualEnabled(on: Boolean) {
                displayStore.talkVisualEnabled = on
                talkVisualOn.value = on
            }

            override val weatherEnabled get() = hudWeather.enabled

            override fun setWeatherEnabled(on: Boolean) {
                hudWeather.setEnabled(on)
                CoreService.start(context)
            }

            override val hudLayout: StateFlow<String> get() = layoutSelection

            override fun setHudLayout(layout: String) =
                updateHudDisplay { it.copy(layout = HudLayouts.normalize(layout)) }

            override val hudMenuStyle: StateFlow<String> get() = menuSelection

            override fun setHudMenuStyle(style: String) =
                updateHudDisplay { it.copy(menuStyle = HudMenuStyles.normalize(style)) }

            override val darkHudVoice: StateFlow<Boolean> get() = darkHudVoiceState

            override fun setDarkHudVoice(on: Boolean) {
                displayStore.darkHudVoice = on
                darkHudVoiceState.value = on
                if (!on) setManualHudDark(false)
                sendDarkHudVoice(quiet = true)
            }

            override val brightness: StateFlow<Int> get() = brightnessState

            override fun setBrightness(level: Int) {
                applyDirectBrightness(level)
            }

            override fun forget() {
                glassesStore.savedGlasses = null
                glassesStore.snPayload = null
                glasses.disconnect()
                log("glasses pairing forgotten")
            }

            override val canDeploy: Boolean get() = glasses.apps != null

            override fun takePhoto(onResult: (Boolean, String) -> Unit) = takeGlassesPhoto(glasses, onResult)

            override fun startHud(onResult: (Boolean) -> Unit) {
                val apps = glasses.apps ?: return onResult(false)
                apps.startHud(onResult)
            }

            override val deployment get() = hudApkUpload.state
            override fun installHud(apk: Uri) = hudApkUpload.start { context.contentResolver.openInputStream(apk) }
            override fun cancelInstallHud() = hudApkUpload.cancel()

        }

    private val photos = PhotoStage()
    private val photoAnalysis = HudPhotoAnalysis(linkScope)
    private val photoView = MutableStateFlow<String?>(null)

    private fun photoOwner(viewId: String? = photoView.value): AttachmentOwner? {
        val chat = client.currentChatOwner()
        return if (viewId == null) chat else AttachmentOwner(chat?.gateway.orEmpty(), chat?.session.orEmpty(), viewId)
    }

    private fun waitingPhotos(owner: AttachmentOwner? = photoOwner(), shelf: List<StagedPhoto> = photos.photos.value): List<StagedPhoto> =
        if (owner == null) emptyList() else shelf.filter { it.owner == owner }
    private val hudRecovery = HudSendRecovery()
    override fun captureChatGlassesPhoto(stage: (StagedPhoto) -> Boolean, result: (Boolean, String) -> Unit) =
        takeGlassesPhoto(glasses, result, stage)

    override val phonePhotoDrafts = PhonePhotoDrafts()
    override val stagedPhotos: StateFlow<List<StagedPhoto>> get() = photos.photos

    override fun takeStagedPhotos(): List<StagedPhoto> {
        val owner = photoOwner(null) ?: return emptyList()
        return photos.takeAll { it.owner == owner }
    }

    override fun restoreStagedPhotos(photos: List<StagedPhoto>) = this.photos.restore(photos)

    /** Photo previews by the id of the message they went with; the newest few only. */
    private val photoNotes = MutableStateFlow<Map<String, List<String>>>(emptyMap())

    override fun notePhotos(
        text: String,
        previews: List<String>,
    ) {
        val shown = previews.filter { it.isNotEmpty() }
        if (shown.isEmpty()) return
        val sent =
            client.messages.value.lastOrNull { it.role == Role.User && it.content.trim() == text.trim() } ?: return
        photoNotes.update { notes ->
            (notes + (sent.id to shown))
                .entries
                .toList()
                .takeLast(MAX_PHOTO_NOTES)
                .associate { it.toPair() }
        }
    }

    override fun dropStagedPhotos() {
        takeStagedPhotos()
    }

    /**
     * 2.x TTS OUT: a reply is read through the glasses (they become the communication device) or
     * the phone's speaker; the route goes back afterwards. A call or dictation owns the route then.
     */
    private fun routeReading(output: TtsOutput?) {
        if (micOwner != null || talk.isActive || dictation.value.listening) return
        when (output) {
            TtsOutput.GLASSES -> route.apply()
            TtsOutput.PHONE -> route.applySpeaker()
            TtsOutput.OFF -> Unit
            null -> route.clear()
        }
    }

    private fun readingOutput(): TtsOutput {
        val selected = ttsStore.settings.value.output
        return if (manualHudDark && selected == TtsOutput.OFF) TtsOutput.GLASSES else selected
    }

    /** The glasses' OPTIONS row TTS OUT: glasses, phone, off. */
    private fun cycleTtsOutput() {
        val current = ttsStore.settings.value
        saveTtsSettings(current.copy(output = current.output.next()))
    }

    // ---- the glasses' voice button and dictation (JSOS 2.x COMMAND mode) ----

    private val _glassesVoiceMode = MutableStateFlow(voiceSettings.glassesMode)
    override val glassesVoiceMode: StateFlow<GlassesVoiceMode> = _glassesVoiceMode.asStateFlow()

    override fun setGlassesVoiceMode(mode: GlassesVoiceMode) {
        voiceSettings.glassesMode = mode
        _glassesVoiceMode.value = mode
        log("glasses voice button: ${mode.id}")
    }

    private val sendAuto = MutableStateFlow(voiceSettings.sendAuto)

    private fun toggleSendMode() {
        val auto = !sendAuto.value
        voiceSettings.sendAuto = auto
        sendAuto.value = auto
    }

    /** Dictated text waiting in the glasses' input row, or what is heard so far. */
    private val dictation = MutableStateFlow(HudDictation())

    /** The glasses' projection, to put the wearer on SEND after dictating. */
    private var hudProjection: HudProjection? = null
    private val hudDictationCapture = HudDictationCapture(speech, phoneDictationPreview.meter)
    private val continuousListening = MutableStateFlow(false)
    private var continuousJob: Job? = null
    private var continuousRecording = false
    private var continuousTarget: (() -> Boolean)? = null

    private fun toggleContinuousListening(manager: GlassesLinkManager, projection: HudProjection) {
        if (continuousListening.value) {
            stopContinuousListening()
            return
        }
        val peer = (manager.state.value as? HudLinkState.Ready)?.peerSession ?: return
        val owner = client.currentChatOwner() ?: return notice("Zum Zuhören zuerst den Chat verbinden.")
        val selection = client.selectionStamp
        fun stillCurrent(): Boolean =
            hudProjection === projection && projection.openApp == null &&
                (manager.state.value as? HudLinkState.Ready)?.peerSession == peer &&
                client.connectionState.value is ConnectionState.Connected &&
                client.selectionStamp == selection && client.currentChatOwner() == owner

        if (!stillCurrent() || projection.showingPrompt() || manualHudDark) return
        if (micOwner != null || talk.isActive || dictation.value.listening) {
            notice("Beende zuerst das laufende Diktat oder Gespräch.")
            return
        }
        if (dictation.value.text.isNotBlank() || waitingPhotos().isNotEmpty() || currentHudRetry() != null) {
            notice("Sende oder leere zuerst den aktuellen Entwurf.")
            return
        }
        continuousTarget = ::stillCurrent
        continuousListening.value = true
        val job = linkScope.launch(start = CoroutineStart.LAZY) {
            try {
                runHudContinuousConversation(
                    stillCurrent = ::stillCurrent,
                    listen = {
                        client.agentActivity.first { it == AgentActivity.Ready }
                        tts.speaking.first { !it }
                        if (!stillCurrent() || projection.showingPrompt()) null else captureContinuousSpeech()
                    },
                    ask = { text ->
                        askDuringContinuousListening(owner, selection, text, ::stillCurrent)
                    },
                    draft = { text ->
                        if (stillCurrent()) {
                            val draft = HudDictation(text)
                            dictation.value = draft
                            projection.focusSend(draft)
                        }
                    },
                    reportError = { notice(it) },
                )
            } finally {
                // A late completion after STOP must not end a newer session.
                if (continuousJob === kotlin.coroutines.coroutineContext[Job]) stopContinuousListening()
            }
        }
        continuousJob = job
        job.start()
    }

    private fun stopContinuousListening() {
        val job = continuousJob ?: return
        continuousJob = null
        continuousTarget = null
        continuousListening.value = false
        if (continuousRecording) {
            continuousRecording = false
            cancelDictation()
        }
        job.cancel()
    }

    private suspend fun captureContinuousSpeech(): SpeechResult =
        suspendCancellableCoroutine { result ->
            continuousRecording = true
            val started = startDictation(onTurn = { heard ->
                linkScope.launch {
                    if (result.isActive) {
                        continuousRecording = false
                        result.resume(heard)
                    }
                }
            })
            if (!started) {
                continuousRecording = false
                result.resume(SpeechResult.Error("Brillenmikrofon konnte nicht starten."))
            }
        }

    private suspend fun askDuringContinuousListening(
        owner: AttachmentOwner,
        selection: String,
        words: String,
        stillCurrent: () -> Boolean,
    ): HudConversationResult = coroutineScope {
        if (!stillCurrent()) return@coroutineScope HudConversationResult.Failed
        val answerId = UUID.randomUUID().toString()
        val finished = async(start = CoroutineStart.UNDISPATCHED) {
            var hasReply = false
            client.chatEvents.first { event ->
                if (event is ChatEvent.Message && event.message.id == answerId) hasReply = true
                event is ChatEvent.StreamEnd && event.messageId == answerId
            }
            hasReply
        }
        val decided = async(start = CoroutineStart.UNDISPATCHED) {
            tts.processedReplies.first { it == answerId }
        }
        try {
            // A submitted turn can still finish after STOP. Only the next capture is cancelled.
            val sent = withContext(NonCancellable) {
                client.sendMessage(words, expectedGateway = owner.gateway, expectedSession = owner.session,
                    localMessageId = null, expectedSelection = selection, assistantMessageId = answerId)
            }
            if (!sent) return@coroutineScope HudConversationResult.Failed
            val replied = withTimeoutOrNull(5 * 60_000L) {
                if (finished.await()) decided.await()
                tts.speaking.first { !it }
                true
            } ?: false
            if (replied) HudConversationResult.Continue else HudConversationResult.TimedOut
        } finally {
            finished.cancel()
            decided.cancel()
        }
    }

    /**
     * The glasses' voice button (hold, MIC, the ring's double tap in the conversation), as 2.x's
     * `GlassesVoiceButtonMode`: a running call ends; LIVE starts one; COMMAND dictates into the
     * input row, and pressing again while listening stops.
     */
    private fun voiceFromGlasses() {
        if (continuousListening.value) {
            notice("Dauer-Zuhören läuft. STOP findest du im Chat-Menü.")
            return
        }
        if (micTaken()) return
        when {
            talk.isActive -> stopLiveTalk()
            // An extension's view takes dictated words; a call would talk to the gateway.
            _glassesVoiceMode.value == GlassesVoiceMode.LIVE && hudProjection?.openApp == null -> startLiveTalk(fromGlasses = true)
            dictation.value.listening -> cancelDictation()
            else -> startDictation()
        }
    }

    /** Text dictated before this turn; what is heard now is added to it. */
    private var dictatedBefore = ""

    /** Voice actions from a companion can explain a missing grant, but only the phone can request it. */
    private fun hasMicrophoneFor(action: String): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return true
        notice("$action needs the microphone. Open JSOS Core on the phone and allow it.")
        return false
    }

    private var extensionDictation: CancellableContinuation<ExtensionDictationResult>? = null

    private fun currentGlassesView(appId: String): (() -> Boolean)? {
        if (Looper.myLooper() != Looper.getMainLooper()) return null
        val manager = glasses
        val peer = (manager.state.value as? HudLinkState.Ready)?.peerSession ?: return null
        val screen = hudProjection ?: return null
        val window = screen.extensionDictationWindow(appId, peer) ?: return null
        val localSession = manager.localSession
        return {
            Looper.myLooper() == Looper.getMainLooper() &&
                hudProjection === screen && glasses === manager && manager.localSession == localSession &&
                (manager.state.value as? HudLinkState.Ready)?.peerSession == peer &&
                screen.extensionDictationWindow(appId, peer) == window
        }
    }

    private suspend fun dictateOnGlasses(appId: String, onLevel: (Float) -> Unit): ExtensionDictationResult =
        withContext(Dispatchers.Main.immediate) {
            val ownsView = currentGlassesView(appId)
                ?: return@withContext ExtensionDictationResult.Unavailable("Brillenansicht nicht verfügbar.")
            if (micOwner != null || dictation.value.listening || talk.isActive) {
                return@withContext ExtensionDictationResult.Unavailable("Beende zuerst das laufende Diktat oder Gespräch.")
            }
            suspendCancellableCoroutine<ExtensionDictationResult> { result ->
                extensionDictation = result
                micOwner = EXTENSION_DICTATION_MIC
                result.invokeOnCancellation {
                    linkScope.launch { if (extensionDictation === result) cancelDictation() }
                }
                if (!result.isActive || extensionDictation !== result) return@suspendCancellableCoroutine
                val replyToExtension: (String?, String?) -> Unit = { text, error ->
                    linkScope.launch {
                        if (extensionDictation !== result) return@launch
                        val reply = when {
                            !ownsView() -> ExtensionDictationResult.Unavailable("Brillenansicht oder Verbindung gewechselt.")
                            error != null -> ExtensionDictationResult.Unavailable(error)
                            text.isNullOrBlank() -> ExtensionDictationResult.Empty
                            else -> ExtensionDictationResult.Text(text.trim())
                        }
                        finishExtensionDictation(result, reply)
                    }
                }
                var inputReady = false
                val levelToExtension: (Float) -> Unit = { level ->
                    linkScope.launch {
                        if (extensionDictation !== result || !ownsView()) return@launch
                        if (!inputReady) {
                            inputReady = true
                            log("extension dictation input ready")
                        }
                        onLevel(level)
                    }
                }
                val started = try {
                    startDictation(questionReply = replyToExtension, onQuestionLevel = levelToExtension)
                } catch (failure: RuntimeException) {
                    log("extension dictation start failed: ${failure.javaClass.simpleName}")
                    cancelDictation()
                    false
                }
                if (!started) {
                    finishExtensionDictation(result, ExtensionDictationResult.Unavailable("Brillendiktat konnte nicht starten."))
                }
            }
        }

    private fun finishExtensionDictation(
        owner: CancellableContinuation<ExtensionDictationResult>,
        result: ExtensionDictationResult,
    ) {
        if (extensionDictation !== owner) return
        extensionDictation = null
        micOwner = null
        val outcome = when (result) {
            is ExtensionDictationResult.Text -> "Text"
            ExtensionDictationResult.Empty -> "Empty"
            is ExtensionDictationResult.Unavailable -> "Unavailable"
        }
        log("extension dictation result=$outcome")
        owner.resume(result)
    }

    /** Starts listening; false (and said on the surfaces) when it cannot. */
    private fun startDictation(
        questionReply: ((String?, String?) -> Unit)? = null,
        onQuestionLevel: ((Float) -> Unit)? = null,
        onTurn: ((SpeechResult) -> Unit)? = null,
    ): Boolean {
        if (!hasMicrophoneFor("Dictation")) return false
        if (!speech.available) {
            val problem = recognitionOptions().firstOrNull { it.id == recognitionState.value.choice }?.problem
            notice(problem ?: "Speech recognition is not available on this phone.")
            return false
        }
        tts.stop()
        // As 2.x: the glasses become the phone's communication device, so their microphone listens.
        // Without them the phone's own microphone would, far from the mouth: then nothing is recorded.
        if (!route.apply().glasses) {
            if (!talk.isActive) route.clear()
            notice(GlassesAudio.MIC_MISSING)
            log("dictation refused: the glasses are no audio device")
            return false
        }
        dictatedBefore = dictation.value.text
        dictation.value = HudDictation(dictatedBefore, listening = true)
        // Android's own recogniser picks its microphone itself; only the others are checked.
        val checked = transcribers().any { it.id == recognitionState.value.choice }
        log("dictation started${if (checked) "" else ", glasses microphone not checked (phone recogniser)"}")
        // The capture starts inside listen(): only this dictation must hear through the glasses.
        glassesMicOnly = true
        try {
            hudDictationCapture.listen(
                speechLanguage,
                questionReply = questionReply,
                meterChat = true,
                meterOwner = photoOwner(),
                onQuestionLevel = onQuestionLevel,
                onChatPartial = { heard ->
                    val words = if (heard == com.jsos.phone.voice.UtteranceRecognition.HEARING) dictatedBefore else joined(dictatedBefore, heard)
                    dictation.value = HudDictation(words, listening = true, heard = heard.isNotBlank())
                },
                onFinished = {
                    if (!talk.isActive) route.clear()
                    dictation.value = HudDictation(dictatedBefore)
                },
                onChatResult = { result ->
                    if (onTurn != null) onTurn(result) else when (result) {
                        is SpeechResult.Text -> dictated(result)
                        SpeechResult.Empty -> notice("Nothing heard. Press again and speak.")
                        is SpeechResult.Error -> notice("Dictation failed: ${result.message}")
                    }
                },
            )
        } finally {
            glassesMicOnly = false
        }
        return true
    }

    /** True while dictation from the glasses starts its capture; see [AndroidPcmCapture]. */
    @Volatile private var glassesMicOnly = false

    /** OTHER on a question card: the phone listens as for dictation, the words go to the card. */
    private fun listenForCard(reply: (String?, String?) -> Unit): Boolean {
        stopContinuousListening()
        if (micOwner != null || talk.isActive) return false
        if (dictation.value.listening) cancelDictation()
        return startDictation(questionReply = reply)
    }

    private fun cancelDictation() {
        hudDictationCapture.stop()
        if (!talk.isActive) route.clear()
        dictation.value = HudDictation(dictatedBefore)
        extensionDictation?.let {
            finishExtensionDictation(it, ExtensionDictationResult.Unavailable("Brillendiktat beendet."))
        }
        log("dictation cancelled")
    }

    private fun dictated(result: SpeechResult.Text) {
        val text = result.text
        if (text.isBlank()) return
        val command = if (result.requiresConfirmation) null else DictationCommand.of(text)
        when (command) {
            DictationCommand.SEND -> sendStaged()
            DictationCommand.CLEAR -> clearDictation()
            null -> {
                val draft = HudDictation(joined(dictatedBefore, text))
                log("dictation done, ${text.length} chars")
                if (sendAuto.value && !result.requiresConfirmation) {
                    sendStaged(draft.text)
                } else {
                    dictation.value = draft
                    hudProjection?.focusSend(draft)
                }
            }
        }
    }

    private fun joined(
        before: String,
        heard: String,
    ): String = listOf(before, heard.trim()).filter { it.isNotBlank() }.joinToString(" ")

    private fun currentHudRetry(): HudSendDraft? {
        if (hudProjection?.openApp != null || dictation.value.listening ||
            dictation.value.text.isNotBlank() || waitingPhotos().isNotEmpty()) return null
        return client.currentChatOwner()?.let { hudRecovery.failed.value[it] }
    }

    private fun clearDictation() {
        currentHudRetry()?.let { hudRecovery.edit(it) }
        if (extensionDictation != null) cancelDictation()
        else if (dictation.value.listening) hudDictationCapture.stop()
        dictation.value = HudDictation()
        dictatedBefore = ""
    }

    /**
     * SEND in the glasses' input row: the dictated text and every waiting photo go out as one
     * message (2.x: a question about what the wearer sees); photos alone get the short caption.
     */
    private fun sendStaged(liveText: String = dictation.value.text.trim()) {
        // A delayed tap must not submit the partial words of a newly started turn.
        if (dictation.value.listening) return
        val app = hudProjection?.openApp
        val owner = client.currentChatOwner()
        val retry = if (liveText.isBlank()) currentHudRetry() else null
        if (retry == null && liveText.isBlank() && waitingPhotos().isEmpty()) return
        // Local extension commands can run offline and do not consume photos from the current stage.
        val withPhotos = waitingPhotos().isNotEmpty()
        if (retry == null && liveText.isNotEmpty() && (app == null || !withPhotos) &&
            commandHandled(liveText, withPhotos, inApp = app != null)) {
            dictation.value = HudDictation()
            dictatedBefore = ""
            return
        }
        if (app == null && (owner == null || !hudRecovery.begin(owner, retry))) {
            if (liveText.isNotBlank()) dictation.value = HudDictation(liveText)
            val reason = when {
                owner == null -> "Zum Senden zuerst verbinden."
                hudRecovery.failed.value.containsKey(owner) -> "Neuen Entwurf zuerst sichern oder leeren. Danach ist der vorige Fehlversuch mit SEND erreichbar."
                else -> "Versand läuft. Der neue Entwurf bleibt erhalten."
            }
            notice(reason)
            return
        }
        val text = retry?.text ?: liveText
        val stageOwner = photoOwner()
        val waiting = retry?.photos ?: photos.takeAll { stageOwner != null && it.owner == stageOwner }
        val turn = if (app == null && owner != null && text.isNotEmpty() && HudLayouts.isRokidConversation(hudDisplay.value.layout)) {
            phoneDictationPreview.begin(owner)
        } else null
        val localId = turn?.let { phoneDictationPreview.sending(it, text) }
        dictation.value = HudDictation()
        dictatedBefore = ""
        app?.let { app ->
            val jpegs =
                waiting.mapNotNull {
                    runCatching {
                        Base64.decode(
                            it.image.base64,
                            Base64.NO_WRAP,
                        )
                    }.getOrNull()
                }
            val sent = runCatching { app.onSend(text, jpegs) }.getOrDefault(false)
            log("staged input to view ${app.id} sent=$sent, ${text.length} chars, ${jpegs.size} photo(s)")
            if (!sent) {
                photos.restore(waiting)
                dictation.value = HudDictation(text)
                notice("That could not be sent. Try SEND again.")
            }
            return
        }
        val draft = retry ?: HudSendDraft(checkNotNull(owner), text, waiting)
        val messageText = waiting.photoMessageText(text)
        scope.launch {
            val sent =
                runCatching {
                    client.sendMessage(
                        messageText, waiting.map { it.image },
                        expectedGateway = draft.owner.gateway, expectedSession = draft.owner.session, localMessageId = localId,
                    )
                }.getOrDefault(false)
            log("staged input sent=$sent, ${text.length} chars, ${waiting.size} photo(s)")
            hudRecovery.finish(draft, sent)
            if (sent && client.currentChatOwner() == draft.owner) notePhotos(messageText, waiting.map { it.preview })
            if (!sent) notice("Versand fehlgeschlagen. SEND steht im ursprünglichen Chat bereit, sobald der aktuelle Entwurf leer ist.")
            phoneDictationPreview.end(turn)
        }
    }

    private fun analyzePhotoInGlassesChat(manager: GlassesLinkManager) {
        stopContinuousListening()
        val projection = hudProjection
        val app = projection?.openApp
        val owner = client.currentChatOwner()
        val peer = (manager.state.value as? HudLinkState.Ready)?.peerSession
        val appContext = app?.photoAnalysisContext
        val appWindow = if (app != null && peer != null) projection.extensionDictationWindow(app.id, peer) else null
        val chatReady = if (app != null) appContext != null && appWindow != null
            else owner != null && client.connectionState.value is ConnectionState.Connected
        if (peer.isNullOrBlank() || !chatReady) {
            notice("Zum Foto analysieren zuerst Brille und Chat verbinden.")
            return
        }
        val selection = client.selectionStamp
        fun stillCurrent(): Boolean {
            if ((manager.state.value as? HudLinkState.Ready)?.peerSession != peer || hudProjection !== projection) return false
            return if (app != null) {
                projection.openApp === app && appContext == app.photoAnalysisContext &&
                    appWindow == projection.extensionDictationWindow(app.id, peer)
            } else {
                projection?.openApp == null && client.selectionStamp == selection && client.currentChatOwner() == owner
            }
        }
        photoAnalysis.start(
            stillCurrent = ::stillCurrent,
            capture = { accept, result -> takeGlassesPhoto(manager, result, accept) },
            send = { photo ->
                if (app != null) {
                    val jpeg = Base64.decode(photo.image.base64, Base64.NO_WRAP)
                    app.onSend(HUD_PHOTO_DESCRIPTION_PROMPT, listOf(jpeg))
                } else {
                    val chat = checkNotNull(owner)
                    val sent = client.sendMessage(
                        PHOTO_ANALYSIS_PROMPT, listOf(photo.image), expectedGateway = chat.gateway,
                        expectedSession = chat.session, localMessageId = null, expectedSelection = selection,
                    )
                    if (sent && stillCurrent()) notePhotos(PHOTO_ANALYSIS_PROMPT, listOf(photo.preview))
                    sent
                }
            },
            report = { outcome ->
                notice(when (outcome) {
                    HudPhotoAnalysis.Outcome.Capturing -> "Foto wird aufgenommen …"
                    HudPhotoAnalysis.Outcome.Busy -> "Fotoaufnahme läuft bereits."
                    HudPhotoAnalysis.Outcome.CaptureFailed -> "Das Foto konnte nicht aufgenommen werden."
                    HudPhotoAnalysis.Outcome.ChatChanged -> "Foto verworfen: Chat oder Verbindung gewechselt."
                    HudPhotoAnalysis.Outcome.SendFailed -> "Foto konnte nicht gesendet werden."
                    HudPhotoAnalysis.Outcome.Sent -> "Foto zur Analyse gesendet."
                })
            },
        )
    }

    /**
     * A picture from the glasses waits on the stage (JSOS 2.x): the wearer sends it with a tap,
     * or it goes with the next message typed on the phone, so the agent sees what the wearer sees
     * together with the question about it. The photo never touches storage.
     */
    private fun takeGlassesPhoto(
        manager: GlassesLinkManager,
        onResult: (Boolean, String) -> Unit = { _, _ -> },
        chatStage: ((StagedPhoto) -> Boolean)? = null,
    ) {
        val captureOwner = photoOwner()
        if (captureOwner == null && chatStage == null) {
            onResult(false, "Zum Vormerken zuerst einen Chat oder eine Brillenansicht öffnen.")
            return
        }
        val camera = manager.camera
        if (camera == null) {
            log("photo: the glasses link cannot take pictures")
            onResult(false, "the glasses are not linked")
            return
        }
        camera.takePhoto { bytes, error ->
            if (bytes == null) {
                log("photo failed: ${error ?: "unknown"}")
                onResult(false, error ?: "the photo failed")
                return@takePhoto
            }
            scope.launch {
                val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
                val image = StagedPhoto(ImageAttachment(encoded, "glasses-photo.jpg"), preview(bytes))
                withContext(Dispatchers.Main.immediate) {
                    val staged = chatStage?.invoke(image) ?: photos.stage(image.copy(owner = checkNotNull(captureOwner)))
                    log("photo staged=$staged, ${bytes.size / 1024} KiB, ${photos.photos.value.size} waiting")
                    if (staged) {
                        onResult(true, "Foto im ursprünglichen Entwurf bereit.")
                    } else if (chatStage != null) {
                        onResult(false, "Foto nicht übernommen: Sitzung gewechselt oder bereits vier Fotos vorgemerkt.")
                    } else {
                        notice("${PhotoStage.MAX} photos are waiting already. Send or remove one first.")
                        onResult(false, "${PhotoStage.MAX} photos are waiting already")
                    }
                }
            }
        }
    }

    /**
     * A small preview of a photo for the glasses' input row (2.x shows thumbnails there): 64 px
     * wide (the box on the glasses is 54), JPEG, base64 - one or two KiB over the link. Empty
     * when the picture cannot be read.
     */
    private fun preview(jpeg: ByteArray): String =
        runCatching {
            val full = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return ""
            val height = (PREVIEW_WIDTH * full.height / full.width.coerceAtLeast(1)).coerceAtLeast(1)
            val small = full.scale(PREVIEW_WIDTH, height)
            val out = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, PREVIEW_QUALITY, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }.getOrDefault("")

    private val hudApkUpload by lazy {
        HudApkUpload(linkScope, Dispatchers.IO, File(context.cacheDir, "hud-upload"), { glasses.apps })
    }

    init {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            combine(client.connectionState, client.currentSessionKey) { connection, session ->
                if (connection is ConnectionState.Connected) client.currentGatewayFingerprint?.let {
                    AttachmentOwner(it, session ?: OpenClawClient.MAIN_SESSION)
                } else null
            }.distinctUntilChanged().collect { phoneDictationPreview.invalidateUnless(it) }
        }
        // A failed call says why on the glasses; a new call wipes the old word.
        scope.launch {
            talk.state.collect { state ->
                when {
                    state is TalkState.Error -> notice("Live Talk failed: ${state.message}")
                    state.isRunning -> clearNotice()
                }
            }
        }
        // The session list is Core's, not the Home screen's: the glasses can switch sessions
        // without anyone opening the phone. The agents' names help the recognisers.
        scope.launch {
            client.connectionState.collect { state ->
                if (state is ConnectionState.Connected) {
                    runCatching { client.refreshSessions() }
                    client.listAgents()?.let { catalog ->
                        agentNames = catalog.agents.mapNotNull { agent -> agent.name?.takeIf { it.isNotBlank() } }
                    }
                }
            }
        }
    }

    /** Connects once at start when a gateway is configured. */
    fun start() {
        val device = identity.deviceId.take(DEVICE_ID_LOG_CHARS)
        log("core $clientVersion started, device $device, configured=${settings.value.isConfigured}")
        if (tts.enabled.value) log("tts enabled (${tts.provider})")
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            client.replyWakeEvents.collect { key ->
                if (key in hiddenSessions.value) return@collect
                val session = client.sessions.value.firstOrNull { it.key == key } ?: SessionInfo(key)
                incomingReply(namedSession(session, settings.value.useChatAlias).name)
            }
        }
        // Before connecting, so what already waits is loaded as the link comes up.
        approvals.start()
        connect()
        watchPulsePort.start(linkScope)
        watch.start()
        startWatchProjection()
        // The direct link comes back with the saved identifiers; Hi Rokid with the stored token.
        when (glassesStore.preferredCarrier) {
            CarrierKind.DIRECT -> if (glasses.reconnect()) log("hud link: reconnecting")
            CarrierKind.HI_ROKID ->
                rokidCredentials.hiRokidToken?.let { token ->
                    log("hud link: hi rokid auto-connect")
                    glasses.connectHiRokid(token)
                }
            null -> Unit
        }
        startExtensions()
    }

    /** What Core hands a private overlay's extensions (docs/decisions/0004); none in the public build. */
    val extensionHost: ExtensionHost =
        object : ExtensionHost {
            override val context: Context get() = this@CoreContainer.context
            override val client: OpenClawClient get() = this@CoreContainer.client
            override val scope: CoroutineScope get() = this@CoreContainer.scope
            override val speech: ExtensionSpeech =
                object : ExtensionSpeech {
                    override val enabled: StateFlow<Boolean> get() = tts.enabled
                    override val provider: String get() = ttsStore.settings.value.provider.label

                    override suspend fun voices(): List<ExtensionVoice> {
                        val settings = ttsStore.settings.value
                        return when (settings.provider) {
                            TtsProvider.ELEVENLABS ->
                                runCatching { cloudSpeech.elevenLabsVoices(settings.elevenLabsKey) }
                                    .getOrDefault(emptyList())
                                    .map { ExtensionVoice(it.id, it.name) }
                            TtsProvider.OPENAI ->
                                TtsCatalog
                                    .openAiVoices(
                                        settings.openAiModel,
                                    ).map { ExtensionVoice(it, it) }
                            TtsProvider.DEVICE -> emptyList()
                        }
                    }

                    override fun speak(
                        text: String,
                        voice: String?,
                        onDone: (Boolean) -> Unit,
                    ) = tts.read(text, voice, onDone)

                    override fun stop() = tts.stop()
                }

            override val glasses: ExtensionGlasses = RokidExtensionGlasses({ this@CoreContainer.glasses }, scope, ::incomingReply)

            override val liveAudio: ExtensionLiveAudio =
                object : ExtensionLiveAudio {
                    override fun take(owner: String): Boolean = acquire(owner, glassesMic = false)

                    override fun takeGlasses(owner: String): Boolean = acquire(owner, glassesMic = true)

                    override fun glassesInput(owner: String): AudioDeviceInfo? =
                        if (micOwner == owner) route.glassesInput() else null

                    private fun acquire(owner: String, glassesMic: Boolean): Boolean {
                        if (micOwner?.let { it != owner } == true) return false
                        if (!hasMicrophoneFor(owner)) return false
                        if (talk.isActive) stopLiveTalk()
                        stopContinuousListening()
                        if (dictation.value.listening) cancelDictation()
                        micOwner = owner
                        tts.stop()
                        if (glassesMic) {
                            if (!runCatching { route.apply().glasses }.getOrDefault(false)) {
                                release(owner)
                                notice(GlassesAudio.MIC_MISSING)
                                return false
                            }
                        } else {
                            when (ttsStore.settings.value.output) {
                                // Over Hi Rokid the glasses play as a media device; call mode would take them away.
                                TtsOutput.GLASSES -> if (glassesAsMedia) route.clear() else route.apply()
                                TtsOutput.PHONE -> route.applySpeaker()
                                TtsOutput.OFF -> route.clear()
                            }
                        }
                        log("microphone taken by $owner")
                        return true
                    }

                    override fun release(owner: String) {
                        if (micOwner != owner) return
                        micOwner = null
                        route.clear()
                        log("microphone released by $owner")
                    }

                    override val output: String get() = ttsStore.settings.value.output.name

                    override val glassesAsMedia: Boolean
                        get() =
                            (this@CoreContainer.glasses.state.value as? HudLinkState.Ready)?.carrier ==
                                CarrierKind.HI_ROKID
                }

            override val controls: ExtensionControls =
                object : ExtensionControls {
                    override fun currentGlassesView(appId: String): (() -> Boolean)? =
                        this@CoreContainer.currentGlassesView(appId)

                    override suspend fun dictateOnGlasses(appId: String, onLevel: (Float) -> Unit): ExtensionDictationResult =
                        this@CoreContainer.dictateOnGlasses(appId, onLevel)

                    override fun changeGlassesBrightness(step: Int): Pair<Boolean, String> {
                        if (step != 1 && step != -1) return false to "Unbekannte Helligkeitsstufe."
                        val ready = this@CoreContainer.glasses.state.value as? HudLinkState.Ready ?: return false to "Die Brille ist nicht verbunden."
                        if (ready.carrier == CarrierKind.DIRECT) {
                            val next = (brightnessState.value + step).coerceIn(GlassesDisplay.MIN_BRIGHTNESS, GlassesDisplay.MAX_BRIGHTNESS)
                            val applied = applyDirectBrightness(next)
                            if (manualHudDark) return true to "Helligkeit $next/15 fürs Aufwecken gespeichert."
                            return if (applied) true to "Helligkeit $next/15 an die Brille übermittelt."
                            else false to "Helligkeit gespeichert, die Brille konnte sie noch nicht übernehmen."
                        }
                        val queued = sendHudCommand(HudCommandKinds.BRIGHTNESS_STEP, step.toString(), quiet = true)
                        return if (queued) true to "Helligkeitsänderung ans HUD gesendet."
                        else false to "Die Helligkeitsänderung konnte nicht gesendet werden."
                    }

                    override fun takeGlassesPhoto(): Pair<Boolean, String> {
                        val manager = this@CoreContainer.glasses
                        if (manager.camera == null) return false to "Brillenkamera nicht verbunden."
                        if (photos.photos.value.size >= PhotoStage.MAX) return false to "Die Fotoablage ist voll."
                        val owner = client.currentChatOwner()
                        val view = hudProjection?.openApp?.id
                        // Queue the device request after the immediate acknowledgement. Some drivers
                        // report a failure synchronously; that outcome must stay visible.
                        linkScope.launch(Dispatchers.Main) {
                            if (owner != client.currentChatOwner() || view != hudProjection?.openApp?.id) {
                                notice("Fotoauftrag durch Sitzungswechsel beendet.")
                                return@launch
                            }
                            this@CoreContainer.takeGlassesPhoto(manager, onResult = { ok, _ ->
                                notice(if (ok) "Brillenfoto bereit." else "Brillenfoto konnte nicht übernommen werden.")
                            }, chatStage = { photo ->
                                owner == client.currentChatOwner() && view == hudProjection?.openApp?.id &&
                                    photoOwner(view)?.let { photos.stage(photo.copy(owner = it)) } == true
                            })
                        }
                        return true to "Brillenfoto angefordert."
                    }

                    private fun withVoiceHud(action: (HudProjection, HudLinkState.Ready) -> Pair<Boolean, String>): Pair<Boolean, String> {
                        val peer = this@CoreContainer.glasses.state.value as? HudLinkState.Ready
                            ?: return false to "Brille nicht verbunden."
                        val surface = hudProjection ?: return false to "HUD noch nicht bereit."
                        if (surface.showingPrompt()) return false to "Die offene Rückfrage zuerst abschließen."
                        return action(surface, peer)
                    }

                    override fun openGlassesSession(name: String) = withVoiceHud { surface, _ ->
                        surface.openVoiceSession(name, hiddenSessions.value) { namedSession(it, settings.value.useChatAlias).name }
                    }

                    override fun selectGlassesAppSlot(appName: String, slotName: String) = withVoiceHud { surface, _ ->
                        if (appName.isBlank() || slotName.isBlank()) false to "Bitte App und Slot nennen."
                        else surface.selectVoiceSlot(appName.trim(), slotName.trim())
                    }

                    override fun setVisibleGlassesChatPin(pinned: Boolean) = withVoiceHud { surface, peer ->
                        val local = this@CoreContainer.glasses.localSession
                        val window = surface.visiblePinWindow(peer.peerSession)
                        if (manualHudDark || observedHudDark.value == (peer.peerSession to true) || waitingPhotos().isNotEmpty() ||
                            local.isBlank() || peer.peerSession.isBlank() || window == null) {
                            false to "Keine sichtbare Chatkarte zum Anpinnen oder Lösen."
                        } else {
                            val pin = HudChatPinCommand(local, peer.peerSession, window, pinned)
                            if (sendHudCommand(HudCommandKinds.CHAT_PIN_SET, quiet = true, chatPin = pin))
                                true to if (pinned) "Anpinnen der Chatkarte angefordert." else "Lösen der Chatkarte angefordert."
                            else false to "Brille nicht verbunden."
                        }
                    }

                    override fun openGlassesApp(name: String): Pair<Boolean, String> = withVoiceHud { surface, _ ->
                        val label = name.trim()
                        if (label.isEmpty() || label.length > 100) return@withVoiceHud false to "Bitte einen App-Namen nennen."
                        when (surface.openNamedView(label)) {
                            true -> true to "HUD-Ansicht gewählt: $label"
                            false -> false to "Dieser Brillen-App-Name ist nicht eindeutig."
                            null -> if (sendHudCommand(HudCommandKinds.OPEN_APP, label, quiet = true))
                                true to "App-Start auf der Brille angefordert." else false to "Brille nicht verbunden."
                        }
                    }

                    override fun setGlassesAppLive(id: String, on: Boolean): Pair<Boolean, String> {
                        if (on && this@CoreContainer.glasses.state.value !is HudLinkState.Ready) return false to "Brille nicht verbunden."
                        val app = hudApps.value.singleOrNull { it.id == id } ?: return false to "Live-Ansicht nicht verfügbar."
                        val result = app.setLive(on) ?: return false to "Diese Ansicht hat keinen Live-Modus."
                        if (on && result.first) hudProjection?.openApp(app.id)
                        return result
                    }

                    override fun runAddressedLiveCommand(text: String) = this@CoreContainer.runAddressedLiveCommand(text, fromGlasses = true)

                    override fun stopSpeaking(): String {
                        tts.stop()
                        return "Stopped speaking"
                    }

                    override fun closeGlasses(): String =
                        if (exitGlasses()) {
                            "JSOS closed on the glasses"
                        } else {
                            "The glasses are not linked"
                        }

                    override fun liveTalk(on: Boolean?): String {
                        val start = on ?: !talk.isActive
                        if (start == talk.isActive) return if (start) "Live Talk runs" else "Live Talk is off"
                        if (start) startLiveTalk() else stopLiveTalk()
                        return if (start) "Live Talk" else "Live Talk ended"
                    }

                    override fun cycleSession(step: Int): String {
                        val skip = hiddenSessions.value
                        val sessions =
                            client.sessions.value.filter {
                                SessionNames.shouldShowInPicker(it) &&
                                    it.key !in skip
                            }
                        if (sessions.isEmpty()) return "No sessions"
                        val index = sessions.indexOfFirst { it.key == client.currentSessionKey.value }
                        val next = sessions[(index + step).mod(sessions.size)]
                        client.switchSession(next.key)
                        return next.name
                    }

                    override fun cycleModel(step: Int): String {
                        val models = client.modelOptions.value
                        val hidden = hiddenModels.value
                        val options = models.options.filterNot { it.ref.trim().lowercase() in hidden }
                        if (options.isEmpty()) return "No models"
                        val current = options.indexOfFirst { it.ref == models.currentRef }
                        val index = if (current < 0 && step < 0) 0 else current
                        val next = options[(index + step).mod(options.size)]
                        scope.launch { runCatching { client.sendSlashCommand(next.command) } }
                        return next.label
                    }

                    override fun showGlassesAppNotice(
                        appId: String,
                        title: String,
                        preview: String,
                        onOpen: () -> Boolean,
                    ): Boolean = publishGlassesAppNotice(appId, title, preview, onOpen)

                    override fun notice(text: String) = this@CoreContainer.notice(text)

                    override fun useGateway(
                        host: String,
                        token: String,
                    ): String {
                        val next = settingsStore.settings.value.copy(host = host.trim(), token = token.trim())
                        client.disconnect()
                        settingsStore.save(next)
                        connect()
                        log("gateway changed by an extension")
                        return "Gateway switched"
                    }
                }

            override fun gateway(): ExtensionGateway? =
                settingsStore.settings.value
                    .takeIf { it.isConfigured }
                    ?.let { ExtensionGateway(it.host.trim(), it.token.trim()) }

            override fun log(message: String) = this@CoreContainer.log(message)
        }

    private fun publishGlassesAppNotice(
        appId: String,
        title: String,
        preview: String,
        prepare: () -> Boolean,
    ): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper() || manualHudDark) return false
        val preferences = noticeStore.read()
        if (!preferences.enabled) return false
        val app = hudApps.value.singleOrNull { it.id == appId } ?: return false
        val manager = glasses
        val ready = manager.state.value as? HudLinkState.Ready ?: return false
        if (!ready.appNotices || observedHudDark.value == (ready.peerSession to true)) return false
        val sourceWindow = hudProjection?.noticeWindow(ready.peerSession) ?: return false
        val coreSession = manager.localSession
        if (coreSession.isBlank() || ready.peerSession.isBlank()) return false

        val deviceLocked = context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked != false
        val safePreview = if (!deviceLocked && preferences.preview) noticeLine(preview, 160) else ""
        val id = UUID.randomUUID().toString()
        val notice = HudAppNoticeBody(
            id = id,
            app = noticeLine(app.launcherLabel, 48),
            title = if (deviceLocked) "Neue Mitteilung" else noticeLine(title, 96).ifBlank { "Neue Mitteilung" },
            text = safePreview,
            postedAtMs = System.currentTimeMillis(),
            actionable = true,
            windowId = sourceWindow,
        )
        if (!notice.isValid()) return false
        val pending = PendingGlassesNotice(
            id,
            appId,
            manager,
            ready,
            coreSession,
            sourceWindow,
            client.selectionStamp,
            SystemClock.elapsedRealtime() + HudAppNoticeBody.DISPLAY_MS,
            safePreview.isNotEmpty(),
            prepare,
        )
        val previous = glassesNotice
        glassesNotice = pending
        val packet = HudAppNoticePacket(coreSession, ready.peerSession, notice)
        if (!sendGlassesNoticePacket(manager, packet)) {
            glassesNotice = previous
            return false
        }
        glassesNoticeExpiry?.cancel()
        glassesNoticeExpiry = linkScope.launch {
            delay(HudAppNoticeBody.DISPLAY_MS)
            if (glassesNotice === pending) clearGlassesNotice()
        }
        return true
    }

    private fun noticeLine(value: String, limit: Int): String =
        value.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().take(limit)
            .dropLastWhile { Character.isHighSurrogate(it) }

    private fun sendGlassesNoticePacket(manager: GlassesLinkManager, packet: HudAppNoticePacket): Boolean =
        manager.send(HudAppNoticePacket.TYPE, ProtocolJson.codec.encodeToJsonElement(HudAppNoticePacket.serializer(), packet))

    private fun clearGlassesNotice(removeFromHud: Boolean = false) {
        val pending = glassesNotice
        glassesNotice = null
        glassesNoticeExpiry?.cancel()
        glassesNoticeExpiry = null
        if (removeFromHud && pending != null && pending.manager.state.value === pending.ready &&
            pending.manager.localSession == pending.coreSession
        ) {
            val removal = HudAppNoticeBody(id = pending.id, app = "", title = "", removed = true)
            sendGlassesNoticePacket(
                pending.manager,
                HudAppNoticePacket(pending.coreSession, pending.ready.peerSession, removal),
            )
        }
    }

    private fun handleGlassesNoticeAction(manager: GlassesLinkManager, id: String, open: Boolean) {
        val pending = glassesNotice ?: return
        if (id != pending.id || manager !== pending.manager || manager.state.value !== pending.ready ||
            manager.localSession != pending.coreSession
        ) return

        // The HUD already consumed the gesture. Keep its local dismissal animation uninterrupted.
        // Consume once before the callback so a retry cannot affect a different card.
        clearGlassesNotice()
        if (!open || SystemClock.elapsedRealtime() >= pending.expiresAt || !noticeStore.enabled ||
            client.selectionStamp != pending.selection || manualHudDark ||
            observedHudDark.value == (pending.ready.peerSession to true)
        ) return
        hudProjection?.openNoticeApp(pending.appId, pending.id, pending.ready.peerSession, pending.chatWindow) {
            runCatching { pending.prepare() }.getOrDefault(false)
        }
    }

    /** An extension's live session holds the microphone; Core's own listening waits (ExtensionLiveAudio). */
    @Volatile
    private var micOwner: String? = null

    /** True (and said on the surfaces) while an extension holds the microphone. */
    private fun micTaken(): Boolean {
        val owner = micOwner ?: return false
        notice("$owner has the microphone. Stop it first.")
        return true
    }

    private val extensions: List<CoreExtension> by lazy {
        runCatching { CoreExtensions.load() }.getOrElse { emptyList() }
    }

    private fun runAddressedLiveCommand(text: String, fromGlasses: Boolean): Boolean =
        extensions.any { extension ->
            runCatching { extension.handleLiveCommand(text, fromGlasses) }
                .onFailure { log("live command failed (${it.javaClass.simpleName})") }.getOrDefault(false)
        }

    private fun commandHandled(
        text: String,
        withPhotos: Boolean,
        inApp: Boolean,
    ): Boolean =
        extensions.any { extension ->
            runCatching { if (inApp) extension.handleHudAppCommand(text, withPhotos) else extension.handleCommand(text, withPhotos) }
                .onFailure { log("extension ${extension.id} command failed (${it.javaClass.simpleName})") }
                .getOrDefault(false)
        }

    /** The extensions' glasses views, once they started. */
    private val watchChannels = MutableStateFlow<List<ExtensionWatchChannel>>(emptyList())
    private val hudApps = MutableStateFlow<List<ExtensionHudApp>>(emptyList())

    override val extensionScreens: List<ExtensionScreen> by lazy {
        extensions.flatMap { extension -> runCatching { extension.screens() }.getOrElse { emptyList() } }
    }

    private fun startExtensions() {
        // A refused handshake goes to whoever put the gateway behind a login proxy.
        scope.launch {
            client.handshakeRejections.collect { rejection ->
                gatewayAccess().forEach { runCatching { it.onRejected(rejection.originUrl, rejection.httpCode, rejection.selection) } }
            }
        }
        extensions.forEach { extension ->
            val host = object : ExtensionHost by extensionHost {
                override val speech = object : ExtensionSpeech by extensionHost.speech {
                    override fun speak(text: String, voice: String?, onDone: (Boolean) -> Unit) =
                        tts.readFor(HudReadingSource.Extension(extension.id), text, voice, onDone)
                }
            }
            runCatching { extension.start(host) }
                .onSuccess { log("extension ${extension.id} started") }
                .onFailure { log("extension ${extension.id} failed to start (${it.javaClass.simpleName})") }
        }
        ringShortcut =
            extensions.firstNotNullOfOrNull { extension ->
                runCatching { extension.ringShortcut() }.getOrNull()?.takeIf { it.label.isNotBlank() }
            }
        val choice = ringChoice.value
        val label = ringShortcut?.label
        ringChoice.value =
            if (choice.triple == RingTapAction.EXTENSION && label == null) {
                choice.copy(triple = RingTapAction.TRIPLE_DEFAULT)
            } else {
                choice.copy(extensionLabel = label)
            }
        if (choice.triple == RingTapAction.EXTENSION && hudProjection != null &&
            glasses.state.value is HudLinkState.Ready
        ) {
            sendRingActions(quiet = true)
        }
        watchChannels.value = extensions.flatMap { it.watchChannels() }
            .filter { it.id.isNotBlank() && it.id != "core" && it.label.isNotBlank() }
            .groupBy { it.id }.values.mapNotNull { it.singleOrNull() }
        hudApps.value =
            extensions.flatMap { extension -> runCatching { extension.hudApps() }.getOrElse { emptyList() } }
        extensionTranscribers.value =
            extensions
                .flatMap { extension -> runCatching { extension.recognizers() }.getOrElse { emptyList() } }
                .map(::ExtensionTranscriber)
    }

    override fun saveSettings(settings: GatewaySettings) = settingsStore.save(settings)

    override fun connect() {
        val current = settings.value
        if (current.isConfigured) client.connect(current.toConfig(clientVersion))
    }

    override fun disconnect() = client.disconnect()

    override fun startLiveTalk() = startLiveTalk(fromGlasses = false)

    private fun startLiveTalk(fromGlasses: Boolean) {
        if (micTaken()) return
        stopContinuousListening()
        if (!hasMicrophoneFor("Live Talk")) return
        tts.stop()
        val chosen = route.apply()
        _talkOutput.value = chosen.label
        // Headset or glasses: no speaker echo, keep the microphone open so the relay can be
        // interrupted by speaking. Phone speaker: gate the microphone while the assistant plays.
        talk.gateMicrophoneDuringPlayback = !chosen.external
        if (!talk.isActive) {
            liveCompanionOwner.value = client.currentChatOwner()
            liveStartedFromGlasses = fromGlasses
        }
        talk.start(client.currentSessionKey.value)
    }

    override fun stopLiveTalk() {
        liveStartedFromGlasses = false
        liveCompanionOwner.value = null
        talk.stop()
        route.clear()
    }

    private companion object {
        const val TAG = "JsosCore"
        const val EXTENSION_DICTATION_MIC = "Brillendiktat"
        const val DEVICE_ID_LOG_CHARS = 12

        /** The JSOS HUD the Hi Rokid session targets; debug builds carry the side-by-side suffix. */
        val HUD_PACKAGE: String = BuildConfig.HUD_PACKAGE

        /** Hi Rokid starts an activity by class name; the suffix never changes the class. */
        const val HUD_ACTIVITY = "com.jsos.glasses.HudActivity"

        /** Own value: menu closed -> document out -> rendered on the glasses, before Rokid captures. */
        const val AR_SETTLE_MS = 800L

        /** Messages whose photo previews the glasses keep showing. */
        const val MAX_PHOTO_NOTES = 20

        /** The glasses' photo previews: width in px and JPEG quality. */
        const val PREVIEW_WIDTH = 64
        const val PREVIEW_QUALITY = 60

        /** How long a notice stays on the surfaces. */
        const val NOTICE_MS = 15_000L
        const val REPLY_LABEL_CHARS = 48
        const val REPLY_HUD_START_GAP_MS = 3_000L
        const val REPLY_HUD_RETRY_DELAY_MS = 180L
        const val REPLY_HUD_RETRY_WINDOW_MS = 3_000L
    }
}
