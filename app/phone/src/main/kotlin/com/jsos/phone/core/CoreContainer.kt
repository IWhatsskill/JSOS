package com.jsos.phone.core

import com.jsos.core.openclaw.presentedText
import android.os.SystemClock
import android.Manifest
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
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import com.jsos.core.hud.document.HudDocumentJson
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMeasurement
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudPatchJson
import com.jsos.core.hud.document.ViewCompactTextSize
import com.jsos.core.hud.document.ViewSize
import com.jsos.core.openclaw.AgentActivity
import com.jsos.core.openclaw.Approvals
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.DeviceIdentity
import com.jsos.core.openclaw.ImageAttachment
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.Role
import com.jsos.core.openclaw.SessionInfo
import com.jsos.core.openclaw.SessionNames
import com.jsos.core.openclaw.TalkSession
import com.jsos.core.openclaw.TalkState
import com.jsos.core.openclaw.isRunning
import com.jsos.core.protocol.HelloBody
import com.jsos.core.protocol.HudChatPinCommand
import com.jsos.core.protocol.HudCommandBody
import com.jsos.core.protocol.HudCommandKinds
import com.jsos.core.protocol.HudQuiet
import com.jsos.core.protocol.HudStatusBody
import com.jsos.core.protocol.LinkState
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.RingTapAction
import com.jsos.core.protocol.SurfaceTypes
import com.jsos.design.localization.UiLanguages
import com.jsos.design.localization.UiResources
import com.jsos.extension.phone.CoreExtension
import com.jsos.extension.phone.CoreExtensions
import com.jsos.extension.phone.ExtensionControls
import com.jsos.extension.phone.ExtensionDictationResult
import com.jsos.extension.phone.ExtensionGateway
import com.jsos.extension.phone.ExtensionGatewayAccess
import com.jsos.extension.phone.ExtensionGlasses
import com.jsos.extension.phone.ExtensionHost
import com.jsos.extension.phone.ExtensionHudApp
import com.jsos.extension.phone.ExtensionLiveAudio
import com.jsos.extension.phone.ExtensionRingShortcut
import com.jsos.extension.phone.ExtensionScreen
import com.jsos.extension.phone.ExtensionSpeech
import com.jsos.extension.phone.ExtensionVoice
import com.jsos.extension.phone.ExtensionWatchChannel
import com.jsos.phone.BuildConfig
import com.jsos.phone.audio.AndroidTalkAudioInput
import com.jsos.phone.audio.AndroidTalkAudioOutput
import com.jsos.phone.audio.GlassesAudio
import com.jsos.phone.audio.TalkAudioRoute
import com.jsos.phone.data.AndroidIdentityStore
import com.jsos.phone.data.EncryptedFollowUpStorage
import com.jsos.phone.data.GatewaySettingsStore
import com.jsos.phone.data.HudDisplayStore
import com.jsos.phone.data.HudNotificationStore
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
import com.jsos.phone.hud.HudMenuState
import com.jsos.phone.hud.HudMenus
import com.jsos.phone.hud.HudProjection
import com.jsos.phone.hud.LocalHudChoices
import com.jsos.phone.hud.HudPrompts
import com.jsos.phone.hud.HudReadingSource
import com.jsos.phone.hud.MapsNavigationListener
import com.jsos.phone.hud.answerMicrophoneReads
import com.jsos.phone.hud.forwardAppNotices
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
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume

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
    private val cipher: SecretCipher =
        KeystoreSecretCipher().also {
            com.jsos.phone.data.migration.LegacyPublicUpgrade
                .run(context, it, log)
        }
    private val identityStore = AndroidIdentityStore(context, cipher, log)
    private val settingsStore = GatewaySettingsStore(context, cipher, log)
    private fun restoreDevice(): DeviceIdentity? = identityStore.loadDevice()
    @Volatile private var identity: DeviceIdentity? = restoreDevice()

    private val sessionVisibility = SessionVisibilityStore(context)

    override val client: OpenClawClient =
        OpenClawClient(
            restoreIdentity = { restoreDevice()?.also { identity = it } },
            identity = identity,
            log = log,
            readLastSession = sessionVisibility::lastOpened,
            saveLastSession = sessionVisibility::rememberOpened,
            followUpStorage = EncryptedFollowUpStorage(context.noBackupFilesDir, cipher) {
                linkScope.launch { notice(hudText(com.jsos.phone.R.string.hint_queue)) }
            },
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
    override val approvals = Approvals(client, scope, log = log)

    private fun gatewayAccess(): List<ExtensionGatewayAccess> =
        extensions.mapNotNull { runCatching { it.gatewayAccess() }.getOrNull() }

    private val liveRouteOwned = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile private var liveStartedFromGlasses = false
    private val liveCompanionOwner = MutableStateFlow<AttachmentOwner?>(null)
    private val talkVisualOutput =
        com.jsos.phone.audio
            .TalkVisualOutput()
    private val route = TalkAudioRoute(context, log)
    private val _talkOutput = MutableStateFlow("phone speaker")
    override val talkOutput: StateFlow<String> = _talkOutput.asStateFlow()
    override val talk: TalkSession by lazy {
        TalkSession(
            client,
            AndroidTalkAudioInput(log),
            AndroidTalkAudioOutput(log, onSpeechMotion = talkVisualOutput::offer),
            log = log,
        ).also { session ->
            // Final Live Talk transcripts show up in the chat like typed messages (local until
            // the next history load; the gateway keeps its own record of the call).
            scope.launch {
                session.transcripts.filter { it.final && it.text.isNotBlank() }.collect { line ->
                    val role = if (line.role.equals("user", ignoreCase = true)) Role.User else Role.Assistant
                    val mode =
                        if (role == Role.User && liveStartedFromGlasses) {
                            HudVoiceMode.parse(line.text, addressed = true)
                        } else {
                            null
                        }
                    if (mode == null) client.appendLocalMessage(role, line.text, voice = true)
                    if (role == Role.User) {
                        withContext(Dispatchers.Main.immediate) {
                            if (session.isCurrentUserCommand(
                                    line,
                                )
                            ) {
                                runAddressedLiveCommand(line.text, liveStartedFromGlasses)
                            }
                        }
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
        val initial =
            voiceSettings.recognizer ?: if (ttsStore.settings.value.openAiKey
                    .isNotBlank()
            ) {
                OpenAiTranscriber.ID
            } else {
                ChosenSpeechRecognition.PHONE
            }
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

    override val phoneDictationPreview =
        com.jsos.phone.hud
            .HudPhoneDictationPreview()
    private val displayStore = HudDisplayStore(context)
    private val quietDeadline = MutableStateFlow(displayStore.quietUntil.takeIf {
        HudQuiet.active(it, System.currentTimeMillis())
    } ?: HudQuiet.OFF)
    private var quietTimeout: Job? = null

    private fun isQuiet(): Boolean = HudQuiet.active(quietDeadline.value, System.currentTimeMillis())

    private fun sendQuiet() {
        sendHudCommand(
            HudCommandKinds.QUIET_UNTIL,
            HudQuiet.encode(quietDeadline.value, System.currentTimeMillis()),
            quiet = true,
        )
    }

    private fun scheduleQuietEnd() {
        quietTimeout?.cancel()
        val until = quietDeadline.value
        if (until == HudQuiet.OFF || until == HudQuiet.ALWAYS) return
        quietTimeout = linkScope.launch {
            delay((until - System.currentTimeMillis()).coerceIn(0L, 7_200_000L))
            if (quietDeadline.value == until) setQuietMode(0)
        }
    }

    private fun setQuietMode(minutes: Int) {
        if (minutes !in HudQuiet.choices) return
        val until = HudQuiet.deadline(minutes, System.currentTimeMillis())
        displayStore.quietUntil = until
        quietDeadline.value = until
        if (until != HudQuiet.OFF) {
            replyWakeRetry?.cancel()
            replySlot.current = null
            noticeDelivery.clearGlassesNotice(removeFromHud = true)
            tts.quietChanged()
        }
        sendQuiet()
        scheduleQuietEnd()
    }

    private val uiLanguageState = MutableStateFlow(UiLanguages.normalizedTag(displayStore.uiLanguage).orEmpty())
    override val uiLanguage: StateFlow<String> = uiLanguageState.asStateFlow()
    private val resolvedUiLanguage =
        MutableStateFlow(
            UiLanguages.resolvedTag(uiLanguage.value, context.resources.configuration.locales),
        )
    @Volatile private var promptLocale: Pair<String, UiResources>? = null

    override fun displayText(id: Int, fallback: String): String = hudText(id)

    private fun hudText(id: Int): String {
        val tag = resolvedUiLanguage.value
        val resources = promptLocale?.takeIf { it.first == tag }?.second
            ?: UiResources(context, tag).also { promptLocale = tag to it }
        return resources.text(id)
    }

    private val noticeStore = HudNotificationStore(context)

    private val noticeDelivery by lazy {
        HudNoticeDelivery(
            context, client, noticeStore, linkScope, { glasses }, { hudProjection }, { hudApps.value },
            { manualHudDark }, ::isQuiet, { observedHudDark.value }, { hudText(com.jsos.phone.R.string.hint_notify) },
        )
    }
    private val hudWeather = HudWeatherSource(context)
    private val talkVisualOn = MutableStateFlow(displayStore.talkVisualEnabled)
    private val hudDisplay = MutableStateFlow(displayStore.display)
    private val layoutSelection =
        hudDisplay
            .map { it.layout }
            .stateIn(scope, SharingStarted.Eagerly, hudDisplay.value.layout)
    private val menuSelection =
        hudDisplay
            .map { it.menuStyle }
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
        if (!ttsStore.settings.value.usable) notice(hudText(com.jsos.phone.R.string.hint_phone_voice) + " (${next.label})")
    }

    /** Something only the glasses can do; false (with a notice unless [quiet]) while they are not linked. */
    private fun sendHudCommand(
        kind: String,
        value: String = "",
        quiet: Boolean = false,
        chatPin: HudChatPinCommand? = null,
    ): Boolean {
        val body =
            ProtocolJson.codec.encodeToJsonElement(
                HudCommandBody.serializer(),
                HudCommandBody(kind, value, chatPin),
            )
        val sent = glasses.send(SurfaceTypes.HUD_COMMAND, body)
        log("hud command $kind sent=$sent")
        if (!sent && !quiet) notice(hudText(com.jsos.phone.R.string.hud_prompt_offline))
        return sent
    }

    /** Closing the HUD also ends Core's active capture/call and current playback. */
    private fun onHudClosed() {
        localChoices.clear()
        stopContinuousListening(ListeningEnd.CLOSED)
        measurements.select(null)
        forgetSpokenDisplay()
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
            }.onFailure { log("ring extension failed (${it.javaClass.simpleName})") }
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
            HudAction.RING_PAIR ->
                if (sendHudCommand(HudCommandKinds.RING_RECONNECT)) {
                    notice(hudText(com.jsos.phone.R.string.hint_ring_search))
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
                notice(hudText(com.jsos.phone.R.string.hint_ring_drop))
                linkScope.launch {
                    delay(10_000)
                    if (pendingRingForget == id) {
                        pendingRingForget = null
                        notice(hudText(com.jsos.phone.R.string.hint_ring_fail))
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
                HudAction.WORK_OFF -> current.copy(workMode = com.jsos.core.hud.document.HudWorkMode.OFF)
                HudAction.WORK_ICON -> current.copy(workMode = com.jsos.core.hud.document.HudWorkMode.ICON)
                HudAction.WORK_BRIEF -> current.copy(workMode = com.jsos.core.hud.document.HudWorkMode.BRIEF)
                HudAction.WORK_DETAIL -> current.copy(workMode = com.jsos.core.hud.document.HudWorkMode.DETAIL)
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
        log(
            "hud display ${next.position} ${next.size} own=${next.showOwn} layout=${next.layout} menu=${next.menuStyle}",
        )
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
                    onFallback = { _ -> notice(hudText(com.jsos.phone.R.string.hint_phone_voice)) },
                    log = log,
                ),
            scope = scope,
            enabledInitially = voiceSettings.ttsEnabled,
            onEnabledChanged = { voiceSettings.ttsEnabled = it },
            output = ::readingOutput,
            quiet = ::isQuiet,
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

    override val deviceId: String get() = identity?.deviceId.orEmpty()
    override val identityReadFailures get() = identityStore.unreadableAttempts

    override suspend fun recoverDeviceIdentity(): Boolean {
        if (identity != null || client.connectionState.value is ConnectionState.Connected) return false
        val restored = withContext(Dispatchers.IO) {
            runCatching { identityStore.recoverAfterConfirmation() }.getOrNull()
        } ?: return false
        identity = restored
        connect()
        return true
    }

    // Glasses link (phase E): one manager on the main thread; carriers are the Rokid SDK paths.
    val rokidCredentials = RokidCredentialStore(context, cipher, log)
    private val glassesStore = PrefsGlassesStore(context)
    private val linkScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val localChoices = LocalHudChoices(linkScope, SystemClock::elapsedRealtime)
    val measurements: PhoneMeasurements by lazy {
        PhoneMeasurements(
            linkScope,
            {
                com.jsos.phone.data
                    .speedUpdates(context)
            },
            {
                com.jsos.phone.data
                    .readLastPressure(context)
            },
            ::requestWatchPulse,
            { id, metric, start -> glasses.requestRingMeasurement(id, metric, start) },
        )
    }

    val glasses: GlassesLinkManager by lazy {
        GlassesLinkManager(
                self = HelloBody(surface = "core", app = clientVersion, scopedPromptInput = true, hudActionsV2 = true),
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
            allowAutomaticStart = { !isQuiet() },
        ).also { manager ->
            talkVisualOutput.attach(
                linkScope,
                manager.state,
                talk.state,
                talkVisualOn,
                { manager.localSession },
            ) { frame ->
                manager.send(
                    com.jsos.core.protocol.HudTalkFrame.TYPE,
                    ProtocolJson.codec.encodeToJsonElement(
                        com.jsos.core.protocol.HudTalkFrame
                            .serializer(),
                        frame,
                    ),
                )
            }
            // The gateway's approvals and questions as 2.x's cards, over everything on the glasses.
            val prompts =
                HudPrompts(
                    translate = ::hudText,
                    approvals = approvals.approvals,
                    questions = combine(approvals.questions, localChoices.question) { remote, local ->
                        if (local == null || remote.isNotEmpty()) remote else listOf(local)
                    }.stateIn(linkScope, SharingStarted.Eagerly, approvals.questions.value),
                    decide = approvals::decide,
                    decideVisible = { item, decision -> approvals.decideShown(item, decision, false) },
                    answer = { id, answers ->
                        if (LocalHudChoices.owns(id)) {
                            localChoices.accept(id, answers)
                            null
                        } else approvals.answer(id, answers)
                    },
                    cancel = { id ->
                        if (LocalHudChoices.owns(id)) {
                            localChoices.clear(id)
                            null
                        } else approvals.cancel(id)
                    },
                    onSpeak = ::listenForCard,
                    voiceConnection = {
                        (manager.state.value as? HudLinkState.Ready)?.let { manager.localSession to it.peerSession }
                    },
                    onStopSpeaking = ::cancelDictation,
                    scope = linkScope,
                    log = log,
                )
            currentPrompts = prompts
            prompts.start()
            linkScope.launch { prompts.showing.collect { refreshCommandListener() } }
            // A new card lights the display over the direct link even without Wake on Stream (2.x).
            linkScope.launch {
                prompts.showing.filterNotNull().collect {
                    pauseContinuousCapture()
                    if (!manualHudDark && !isQuiet()) manager.wakeDisplay()
                }
            }
            val linked = manager.state.map { it is HudLinkState.Ready }
            val peerSessions = manager.state.map { (it as? HudLinkState.Ready)?.peerSession }
            val hudOptions =
                combine(
                    ringStatus,
                    darkHudVoiceState,
                    manager.state,
                    talkVisualOn,
                    noticeStore.settings.map { it.enabled }.distinctUntilChanged(),
                ) { ring, darkVoice, link, visualOn, noticesOn ->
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
                combine(
                    hudOptions,
                    uiLanguage,
                    resolvedUiLanguage.map { UiResources(context, it) },
                    quietDeadline,
                ) { options, tag, strings, until ->
                    options.copy(uiLanguage = tag, uiResources = strings, quietUntil = until)
                }
            val hudOptionsWithMeasurement =
                combine(localizedHudOptions, measurements.state) { options, reading ->
                    if (!options.measurementsAvailable) return@combine options
                    val label = reading.id?.let(HudMenus::measurementLabel)
                    options.copy(
                        selectedMeasurement = reading.id,
                        measurement =
                            label?.let {
                                HudMeasurement(
                                    it,
                                    reading.value.take(32),
                                    reading.detail.take(96),
                                    reading.observedAtMs,
                                )
                            },
                    )
                }
            // Whatever the feed shows, the glasses show: one document per change while linked.
            val projection =
                HudProjection(
                    prompts = prompts,
                    workSupported = { modernHud(manager) },
                    dictation = dictation,
                    photoNotes = combine(photoNotes, com.jsos.phone.ui.replyThumbnails(client, linked)) { sent, received ->
                        sent + received
                    },
                    client = client,
                    reading = tts.readingSource,
                    companionLive =
                        combine(liveCompanionOwner, talk.state, talkVisualOutput.audibleLive) { owner, call, audible ->
                            owner?.takeIf { call == TalkState.Listening || call == TalkState.Speaking }?.let {
                                com.jsos.phone.hud
                                    .HudLiveVoice(it, audible)
                            }
                        },
                    liveInputLevel = { talk.micLevel.value / 100f },
                    playout = talkVisualOutput.playoutTurns,
                    outputLevel = { owner, source, generation ->
                        val active =
                            if (source != null) {
                                tts.ownsReading(source, generation)
                            } else {
                                talk.isActive && liveCompanionOwner.value == owner
                            }
                        if (active) talkVisualOutput.measuredLevel(source != null, generation) else 0f
                    },
                    queuedReading = tts.queuedReading,
                    phoneDictation = phoneDictationPreview.state,
                    microphoneTurns =
                        combine(phoneDictationPreview.meter.activeTurn, manager.state) { turn, state ->
                            turn.takeIf { (state as? HudLinkState.Ready)?.microphoneLevel == true }
                        },
                    weather = hudWeather.whileConnected(linked),
                    weatherEnabled = hudWeather.enabled,
                    navigation = MapsNavigationListener.routesWhileConnected(linked),
                    failedInputs = hudRecovery.failed.map { failed -> failed.mapValues { it.value.input() } },
                    peer = peerSessions,
                    talking = talk.state.map { it.isRunning },
                    spoken = spokenLines,
                    notice = notices,
                    hidden = hiddenSessions,
                    hiddenModels = hiddenModels,
                    displayedSessions = displayedSessions,
                    staged =
                        combine(
                            client.currentSessionKey,
                            client.connectionState,
                            photoView,
                            photos.photos,
                        ) { _, _, viewId, shelf ->
                            waitingPhotos(photoOwner(viewId), shelf).map { it.preview }
                        },
                    onPhotoViewChanged = { photoView.value = it },
                    onLeaveConversation = { stopContinuousListening(ListeningEnd.CHANGED) },
                    display = hudDisplay,
                    apps = hudApps,
                    // Labels and marks follow the state: END while a call runs, TTS ON, the size in use, ...
                    menu =
                        combine(
                            combine(talk.state, tts.enabled, dictation, ::Triple),
                            hudDisplay,
                            arRecording,
                            ringChoice,
                            combine(
                                ttsStore.settings,
                                sendAuto,
                                hudOptionsWithMeasurement,
                                continuousListening,
                            ) { voice, auto, options, listening ->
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
                    onHudHidden = {
                        stopContinuousListening(ListeningEnd.CLOSED)
                        forgetSpokenDisplay()
                    },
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
                    onDarkChoice = { choice -> darkChoice(manager, projection, choice) },
                    onManualDarkChanged = { dark ->
                        (manager.state.value as? HudLinkState.Ready)?.let { peer ->
                            observedHudDark.value = peer.peerSession to dark
                        }
                        val wasRequested = spokenDisplay.requested
                        displayAck?.cancel()
                        displayAck = null
                        spokenDisplay.report(dark)
                        if (dark && !spokenDisplay.confirmed && !modernHud(manager)) stopContinuousListening(ListeningEnd.CLOSED)
                        setManualHudDark(dark)
                        publishDarkControls(manager, force = true)
                        refreshCommandListener()
                        if (!dark && wasRequested) notice(hudText(com.jsos.phone.R.string.hud_prompt_visible))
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
                        if (retry ==
                            null
                        ) {
                            photos.removeAt(index) { it.owner == photoOwner() }
                        } else {
                            hudRecovery.edit(retry, index)
                        }
                    },
                    onClearText = ::clearDictation,
                    onSendMode = ::toggleSendMode,
                    onTtsOut = ::cycleTtsOutput,
                    onDarkHudVoice = { hud.setDarkHudVoice(!darkHudVoiceState.value) },
                    onTalkVisualEnabled = { enabled -> hud.setTalkVisualEnabled(enabled) },
                    onAppNoticesEnabled = noticeStore::setEnabled,
                    onQuiet = ::setQuietMode,
                    onReplyVisibility = ::replyVisibility,
                    onAppNoticeAction = { id, open -> noticeDelivery.handleGlassesNoticeAction(manager, id, open) },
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
            manager.forwardAppNotices(linkScope, noticeStore, ::isQuiet)
            linkScope.launch {
                combine(tts.speaking, talk.state, dictation, continuousListening) { speaking, call, draft, listening ->
                    listOf(speaking, call.isRunning, draft.listening, listening)
                }.distinctUntilChanged().collect { refreshCommandListener() }
            }
            linkScope.launch {
                combine(manager.state, client.currentSessionKey, client.connectionState, client.gatewaySelection) { _, _, _, _ -> Unit }
                    .collect {
                        localChoices.discardIfStale()
                        publishDarkControls(manager, force = true)
                    }
            }
            linkScope.launch {
                val audio = combine(tts.enabled, tts.speaking, dictation, continuousListening, commandMic) { _, _, _, _, _ -> Unit }
                combine(audio, quietDeadline, client.agentActivity, talk.state, extensionAudio) { _, _, _, _, _ -> Unit }
                    .collect { publishDarkControls(manager) }
            }
            linkScope.launch {
                manager.state.collect { ready ->
                    if (replySlot.current?.ready !== ready) replySlot.current = null
                    if (ready !is HudLinkState.Ready) {
                        forgetSpokenDisplay()
                        setManualHudDark(false)
                    }
                    if (noticeDelivery.glassesNotice?.let { it.manager === manager && it.ready !== ready } == true) {
                        noticeDelivery.clearGlassesNotice()
                    }
                }
            }
            linkScope.launch {
                MapsNavigationListener.hudNotices.collect { notice ->
                    if (notice.clearsAll && noticeDelivery.glassesNotice?.manager === manager) noticeDelivery.clearGlassesNotice()
                }
            }
            linkScope.launch {
                noticeStore.settings.collect { preferences ->
                    val pending = noticeDelivery.glassesNotice ?: return@collect
                    if (!preferences.enabled || !preferences.preview) noticeDelivery.replacedNotices.clear()
                    if (pending.manager === manager &&
                        (!preferences.enabled || (pending.containsPreview && !preferences.preview))
                    ) {
                        noticeDelivery.clearGlassesNotice(removeFromHud = true)
                    }
                }
            }
            linkScope.launch {
                val screenOff =
                    object : BroadcastReceiver() {
                        override fun onReceive(
                            context: Context,
                            intent: Intent,
                        ) {
                            if (intent.action == Intent.ACTION_SCREEN_OFF && noticeDelivery.glassesNotice?.manager === manager) {
                                noticeDelivery.clearGlassesNotice(removeFromHud = true)
                            }
                        }
                    }
                ContextCompat.registerReceiver(
                    context,
                    screenOff,
                    IntentFilter(Intent.ACTION_SCREEN_OFF),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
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
                                notice(
                                    if (result.forgotten) {
                                        hudText(com.jsos.phone.R.string.hint_ring_done)
                                    } else {
                                        hudText(com.jsos.phone.R.string.hint_ring_fail)
                                    },
                                )
                            }
                        }
                }
            }
            // A glasses app that (re)connects gets the ring's tap actions again.
            linkScope.launch {
                peerSessions.distinctUntilChanged().collect { peer ->
                    if (peer != null) {
                        sendRingActions(quiet = true)
                        sendQuiet()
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

    private suspend fun requestWatchPulse(
        requestId: String,
        start: Boolean,
    ): Boolean = withContext(Dispatchers.Main.immediate) { watchPulsePort.request(requestId, start) }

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
        log("HUD notice")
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

    private val replySlot = ReplySlot()

    private fun incomingReply(
        displayName: String,
        app: String?,
        conversation: Any?,
        key: String? = null,
        selection: String = client.selectionStamp,
    ) {
        val label = displayName.filterNot(Char::isISOControl).trim().take(REPLY_LABEL_CHARS)
        if (label.isEmpty()) return
        linkScope.launch {
            if (!replyAllowed(selection, key)) return@launch
            val manager = glasses
            replyWakeRetry?.cancel()
            replySlot.current = null
            replyWakeRetry = linkScope.launch waitForHud@{
                val id = UUID.randomUUID().toString()
                val deadline = android.os.SystemClock.elapsedRealtime() + REPLY_HUD_RETRY_WINDOW_MS
                val initial = manager.state.value as? HudLinkState.Ready
                repeat(2) { attempt ->
                    if (attempt != 0) delay(REPLY_HUD_RETRY_DELAY_MS)
                    val remaining = deadline - android.os.SystemClock.elapsedRealtime()
                    val ready = withTimeoutOrNull(remaining) {
                        manager.state.first { it is HudLinkState.Ready } as HudLinkState.Ready
                    } ?: return@repeat
                    if (initial != null && ready !== initial || !replyAllowed(selection, key)) return@repeat
                    val window = hudProjection?.replyWindow(ready.peerSession, app)
                    val request = PendingReply(id, ready, label, selection, key, app, conversation, window, deadline)
                    replySlot.current = request
                    if (sendHudCommand(HudCommandKinds.REPLY_CHECK, id, quiet = true)) {
                        delay((deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                        if (replySlot.current === request) {
                            replySlot.current = null
                            // Older HUDs can show the hint but cannot confirm safe navigation.
                            if (manager.state.value === ready && replyAllowed(selection, key)) {
                                sendHudCommand(HudCommandKinds.REPLY_NOTICE, label, quiet = true)
                            }
                        }
                        return@waitForHud
                    }
                    if (replySlot.current === request) replySlot.current = null
                }
            }
        }
    }

    private fun replyAllowed(selection: String, key: String?): Boolean =
        wakeState.value && !isQuiet() && !manualHudDark && !spokenDisplay.requested &&
            selection == client.selectionStamp &&
            (key == null || hiddenSessions.value.none { client.sameReplySession(key, it) })

    private fun replyVisibility(id: String, mayOpen: Boolean) {
        val now = android.os.SystemClock.elapsedRealtime()
        val manager = glasses
        val request = replySlot.claim(id, manager.state.value as? HudLinkState.Ready, client.selectionStamp, now) ?: return
        val ready = request.ready
        if (!replyAllowed(request.selection, request.key)) return
        val safe = mayOpen && request.window != null && !manager.hasManagedHudCamera && micOwner == null &&
            !talk.isActive && !continuousListening.value && !dictation.value.listening &&
            dictation.value.text.isBlank() && extensionDictation == null && !arRecording.value &&
            !phoneDictationPreview.capturing() && !phonePhotoDrafts.busy() &&
            waitingPhotos().isEmpty() && noticeDelivery.glassesNotice == null
        val opened = safe && hudProjection?.openReply(
            ready.peerSession, checkNotNull(request.window), request.selection, request.key, request.app, request.conversation,
        ) == true
        val command = if (opened) HudCommandKinds.REPLY_ROUTED else HudCommandKinds.REPLY_NOTICE
        if (!sendHudCommand(command, request.label, quiet = true) || !opened) return
        if (ready.carrier != CarrierKind.HI_ROKID) {
            manager.wakeDisplay()
            return
        }
        val apps = manager.apps ?: return
        val last = lastReplyHudStartAt
        if (last == null || now - last >= REPLY_HUD_START_GAP_MS) {
            lastReplyHudStartAt = now
            apps.startHud { accepted -> log("reply HUD open=$accepted") }
        }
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
                peer =
                    watch.state.map {
                        (it as? LinkState.Ready)
                            ?.peer
                            ?.takeUnless { peer ->
                                peer.watchControls
                            }?.session
                    },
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
            watch = watch,
            client = client,
            displayed = displayedSessions,
            channels = watchChannels,
            hiddenSessions = hiddenSessions,
            hiddenModels = hiddenModels,
            talk = talk.state,
            spoken = spokenLines,
            liveOutput = talkOutput,
            ttsOutput =
                ttsSettings.map { it.output }.stateIn(
                    linkScope,
                    SharingStarted.Eagerly,
                    ttsSettings.value.output,
                ),
            hud = glasses.state,
            hudReported = observedHudDark,
            darkVoice = darkHudVoiceState,
            uiLanguage = uiLanguage,
            setUiLanguage = ::setUiLanguage,
            resolvedUiLanguage = resolvedUiLanguage,
            setOutput = { output -> saveTtsSettings(ttsSettings.value.copy(output = output)) },
            setLive = { start ->
                if (start && !talk.isActive) {
                    startLiveTalk()
                } else if (!start && talk.isActive) {
                    stopLiveTalk()
                }
                talk.isActive == start
            },
            setDark = { dark ->
                sendHudCommand(HudCommandKinds.MANUAL_DARK_SET, if (dark) "on" else "off", quiet = true)
            },
            scope = linkScope,
        ).start()
    }

    /** The ring as the glasses last reported it (`RingStatus`). */
    private val ringStatus = MutableStateFlow("")
    private var pendingRingForget: String? = null

    /** 2.x "Wake on Stream" and the glasses brightness (direct link), as the wearer set them. */
    private val wakeState = MutableStateFlow(displayStore.wakeOnStream)
    private val observedHudDark = MutableStateFlow<Pair<String, Boolean>?>(null)
    private val spokenDisplay = SpokenDisplay()
    private var displayAck: Job? = null
    private var commandJob: Job? = null
    private val commandSpeech by lazy {
        ChosenSpeechRecognition(
            phone = AndroidSpeechRecognizer(context, log),
            transcribers = ::transcribers,
            choice = { recognitionState.value.choice },
            capture = AndroidPcmCapture(glassesOnly = { true }, glassesInput = { route.glassesInput() }),
            vocabulary = ::vocabulary,
            scope = scope,
            log = log,
        )
    }
    private val darkHudVoiceState = MutableStateFlow(displayStore.darkHudVoice)

    private var currentDark: com.jsos.core.protocol.DarkControls? = null
    private var darkSelection: String? = null
    private var darkRun: String? = null

    private fun modernHud(manager: GlassesLinkManager): Boolean =
        (manager.state.value as? HudLinkState.Ready)?.hudActionsV2 == true

    private fun publishDarkControls(manager: GlassesLinkManager, force: Boolean = false) {
        val link = manager.state.value as? HudLinkState.Ready
        if (!manualHudDark || link?.hudActionsV2 != true) {
            currentDark = null
            return
        }
        val run = client.stoppableRunId
        val selection = client.selectionStamp
        val snapshot = com.jsos.core.protocol.DarkControls(
            currentDark?.token.orEmpty(), link.peerSession, continuousListening.value, tts.enabled.value,
            tts.speaking.value || (run != null && hudProjection?.openApp == null), isQuiet(),
            dictation.value.listening || commandMic.value || talk.state.value.isRunning || extensionAudio.value,
        )
        if (!force && snapshot == currentDark && darkSelection == selection && darkRun == run) return
        val updated = snapshot.copy(token = UUID.randomUUID().toString())
        darkRun = run
        darkSelection = selection
        currentDark = updated
        sendHudCommand(HudCommandKinds.DARK_CONTROLS,
            ProtocolJson.codec.encodeToString(com.jsos.core.protocol.DarkControls.serializer(), updated), quiet = true)
    }

    private fun darkChoice(manager: GlassesLinkManager, projection: HudProjection, choice: com.jsos.core.protocol.DarkChoice) {
        val shown = currentDark ?: return
        val peer = manager.state.value as? HudLinkState.Ready ?: return
        if (!manualHudDark || !peer.hudActionsV2 || peer.peerSession != shown.peer ||
            darkSelection != client.selectionStamp || !shown.permits(choice)
        ) return
        currentDark = null
        when (choice.action) {
            com.jsos.core.protocol.DarkAction.LIGHT -> Unit
            com.jsos.core.protocol.DarkAction.LISTEN -> if (continuousListening.value == shown.listening) {
                toggleContinuousListening(manager, projection)
            }
            com.jsos.core.protocol.DarkAction.READ -> {
                if (shown.reading) tts.stop()
                if (!shown.reading && ttsSettings.value.output == TtsOutput.OFF) {
                    saveTtsSettings(ttsSettings.value.copy(output = TtsOutput.GLASSES))
                }
                tts.setEnabled(!shown.reading)
            }
            com.jsos.core.protocol.DarkAction.STOP -> {
                val target = darkRun
                if (tts.speaking.value) tts.stop()
                else if (target != null && projection.openApp == null && !projection.showingPrompt()) {
                    val session = client.currentSessionKey.value
                    val gateway = client.currentGatewayFingerprint
                    val stamp = client.selectionStamp
                    linkScope.launch { client.stopCurrentRun(gateway, session, stamp, target) }
                }
            }
            com.jsos.core.protocol.DarkAction.QUIET -> setQuietMode(if (shown.quiet) 0 else HudQuiet.FOREVER)
        }
        publishDarkControls(manager, force = true)
    }

    @Volatile
    private var manualHudDark = false

    private fun setManualHudDark(dark: Boolean) {
        val modern = dark && (hudLink.value as? HudLinkState.Ready)?.hudActionsV2 == true
        val active = dark && (modern || darkHudVoiceState.value || spokenDisplay.confirmed)
        tts.setForcedEnabled(active && darkHudVoiceState.value && !spokenDisplay.confirmed && !modern)
        if (manualHudDark == active) return
        manualHudDark = active
        if (active) replyWakeRetry?.cancel()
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

            override val quietUntil: StateFlow<Long> get() = quietDeadline

            override fun setQuiet(minutes: Int) = setQuietMode(minutes)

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
                if (!on && !spokenDisplay.confirmed && !modernHud(glasses)) setManualHudDark(false)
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

    private fun waitingPhotos(
        owner: AttachmentOwner? = photoOwner(),
        shelf: List<StagedPhoto> = photos.photos.value,
    ): List<StagedPhoto> = if (owner == null) emptyList() else shelf.filter { it.owner == owner }

    private val hudRecovery = HudSendRecovery()

    override fun captureChatGlassesPhoto(
        stage: (StagedPhoto) -> Boolean,
        result: (Boolean, String) -> Unit,
    ) = takeGlassesPhoto(glasses, result, stage)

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
        if (commandJob != null && output == null) return
        when (output) {
            TtsOutput.GLASSES -> route.apply()
            TtsOutput.PHONE -> route.applySpeaker()
            TtsOutput.OFF -> Unit
            null -> route.clear()
        }
    }

    private fun forgetSpokenDisplay() {
        displayAck?.cancel()
        displayAck = null
        spokenDisplay.request(false)
        stopCommandListener()
    }

    private fun requestDisplay(dark: Boolean) {
        val manager = glasses
        val peer =
            (manager.state.value as? HudLinkState.Ready)?.peerSession
                ?: return notice(hudText(com.jsos.phone.R.string.hud_prompt_offline))
        if (dark && !talk.isActive && (micOwner != null || !hasMicrophoneFor("Sprachsteuerung") || !speech.available)) {
            notice(hudText(com.jsos.phone.R.string.hint_dark_need))
            return
        }
        val value = HudCommandKinds.voiceDisplayValue(dark, manager.localSession, peer)
        if (!sendHudCommand(HudCommandKinds.VOICE_DARK_SET, value)) return
        spokenDisplay.request(dark)
        if (!dark) stopCommandListener()
        displayAck?.cancel()
        displayAck =
            linkScope.launch {
                delay(3_000)
                if ((manager.state.value as? HudLinkState.Ready)?.peerSession != peer) return@launch
                // No acknowledgement: fail visibly, never leave an unconfirmed blank screen.
                spokenDisplay.request(false)
                sendHudCommand(
                    HudCommandKinds.VOICE_DARK_SET,
                    HudCommandKinds.voiceDisplayValue(false, manager.localSession, peer),
                    quiet = true,
                )
                notice(hudText(com.jsos.phone.R.string.hint_dark_ack))
            }
    }

    private fun commandListeningNeeded(): Boolean =
        spokenDisplay.needsListener(
            conversation = continuousListening.value,
            reading = tts.speaking.value,
            recording = continuousRecording || dictation.value.listening,
            busy = talk.isActive || micOwner != null,
            ) && hudProjection?.showingPrompt() != true

    private fun stopCommandListener() {
        val old = commandJob ?: return
        commandJob = null
        old.cancel()
    }

    /** Standby while blank or reading aloud. This recognizer never owns a chat draft. */
    private fun refreshCommandListener() {
        if (!commandListeningNeeded()) {
            stopCommandListener()
            return
        }
        if (commandJob?.isActive == true) return
        val peer = (glasses.state.value as? HudLinkState.Ready)?.peerSession ?: return
        val job =
            linkScope.launch(start = CoroutineStart.LAZY) {
                fun current() =
                    commandListeningNeeded() &&
                        (glasses.state.value as? HudLinkState.Ready)?.peerSession == peer

                fun failed() {
                    if (spokenDisplay.confirmed) requestDisplay(false)
                    notice(hudText(com.jsos.phone.R.string.hint_mic_check))
                }
                try {
                    if (!commandSpeech.available || !hasMicrophoneFor("Sprachsteuerung") || !route.apply().glasses) {
                        failed()
                        return@launch
                    }
                    listenForHudControls(
                        eligible = ::current,
                        listen = {
                            commandMic.value = true
                            try {
                                withTimeoutOrNull<SpeechResult>(60_000L) {
                                    suspendCancellableCoroutine<SpeechResult> { result ->
                                        result.invokeOnCancellation { commandSpeech.stop() }
                                        commandSpeech.listen(speechLanguage) { heard ->
                                            if (result.isActive) result.resume(heard)
                                        }
                                    }
                                } ?: SpeechResult.Error("Timeout")
                            } finally {
                                commandMic.value = false
                            }
                        },
                        execute = { mode ->
                            // Do not let a spoken example in the current answer start a new capture or repeat itself.
                            val echoRisk =
                                tts.speaking.value && mode in setOf(HudVoiceMode.Start, HudVoiceMode.ReadLast)
                            if (current() && !echoRisk) applyHudVoiceMode(mode)
                        },
                        failed = ::failed,
                    )
                } catch (failure: RuntimeException) {
                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                    if (current()) failed()
                } finally {
                    if (commandJob === kotlin.coroutines.coroutineContext[Job]) commandJob = null
                    if (commandJob == null &&
                        !dictation.value.listening &&
                        !talk.isActive &&
                        micOwner == null &&
                        !tts.speaking.value
                    ) {
                        route.clear()
                    }
                }
            }
        commandJob = job
        job.start()
    }

    private fun readLastOnGlasses(surface: HudProjection) {
        val app = surface.openApp
        val text =
            if (app != null) {
                if (!app.view.value.conversationControls) {
                    null
                } else {
                    app.view.value.entries
                        .lastOrNull {
                            !it.own &&
                                !it.streaming &&
                                it.label !in setOf("JSOS", "ERR", "ROOM") &&
                                it.text.isNotBlank()
                        }?.text
                }
            } else {
                val active = client.localReplyInProgress
                client.messages.value
                    .lastOrNull {
                        it.role == Role.Assistant && it.id != active && !it.truncated &&
                            (it.content.isNotBlank() || it.images.isNotEmpty())
                    }?.presentedText()
            }
        val source =
            if (app != null) {
                HudReadingSource.Extension(app.id)
            } else {
                HudReadingSource.Chat(client.currentSessionKey.value ?: OpenClawClient.MAIN_SESSION)
            }
        if (text == null ||
            !tts.readOnceOnGlasses(
                source,
                com.jsos.design.phone.components.MarkdownLite
                    .plainText(text),
            )
        ) {
            notice(hudText(com.jsos.phone.R.string.hud_prompt_nothing))
        }
    }

    private fun applyHudVoiceMode(mode: HudVoiceMode) {
        val surface = hudProjection ?: return
        if (glasses.state.value !is HudLinkState.Ready) return

        fun enableVoice() {
            if (ttsSettings.value.output !=
                TtsOutput.GLASSES
            ) {
                saveTtsSettings(ttsSettings.value.copy(output = TtsOutput.GLASSES))
            }
            tts.setEnabled(true)
        }

        fun showText() {
            if (manualHudDark || spokenDisplay.requested) requestDisplay(false)
            surface.revealChatPanel()
        }
        when (mode) {
            HudVoiceMode.QuietOn -> setQuietMode(HudQuiet.FOREVER)
            HudVoiceMode.QuietOff -> setQuietMode(0)
            HudVoiceMode.Hide -> requestDisplay(true)
            HudVoiceMode.Reveal -> requestDisplay(false)
            HudVoiceMode.ShowChat -> {
                requestDisplay(false)
                surface.revealChatPanel()
            }
            HudVoiceMode.AudioOnly -> {
                enableVoice()
                requestDisplay(true)
            }
            HudVoiceMode.Speak -> {
                enableVoice()
                showText()
                notice(hudText(com.jsos.phone.R.string.hud_prompt_voice))
            }
            HudVoiceMode.Text -> {
                tts.stop()
                tts.setForcedEnabled(false)
                tts.setEnabled(false)
                showText()
                notice(hudText(com.jsos.phone.R.string.hud_prompt_text))
            }
            HudVoiceMode.ReadLast -> readLastOnGlasses(surface)
            HudVoiceMode.Start -> {
                enableVoice()
                if (!continuousListening.value) toggleContinuousListening(glasses, surface)
                if (continuousListening.value) notice(hudText(com.jsos.phone.R.string.hud_prompt_continuous))
            }
            HudVoiceMode.End -> {
                if (talk.isActive && liveStartedFromGlasses) stopLiveTalk()
                stopContinuousListening()
                tts.stop()
                if (manualHudDark || spokenDisplay.requested) requestDisplay(false)
                notice(hudText(com.jsos.phone.R.string.hud_prompt_finished))
            }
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
    private var currentPrompts: HudPrompts? = null
    private val continuousListening = MutableStateFlow(false)
    private var continuousJob: Job? = null
    private var continuousRecording = false
    private val commandMic = MutableStateFlow(false)

    private fun toggleContinuousListening(
        manager: GlassesLinkManager,
        projection: HudProjection,
    ) {
        if (continuousListening.value) {
            stopContinuousListening()
            return
        }
        val peer = (manager.state.value as? HudLinkState.Ready) ?: return
        val app = projection.openApp
        val appChat = app?.photoAnalysisContext
        if (app != null && (!app.view.value.conversationControls || appChat == null)) {
            notice(hudText(com.jsos.phone.R.string.hint_unavailable))
            return
        }
        val owner = client.currentChatOwner()
        if (app == null && owner == null) return notice(hudText(com.jsos.phone.R.string.hint_connect))
        val gateway = client.gatewaySelection.value
        val initialSelection = client.selectionStamp
        fun gate(): ListeningGate {
            val current = manager.state.value as? HudLinkState.Ready
            val signedIn = client.connectionState.value is ConnectionState.Connected
            val same = hudProjection === projection && projection.openApp === app &&
                client.gatewaySelection.value == gateway &&
                (if (app == null) !signedIn || client.currentChatOwner() == owner else app.photoAnalysisContext == appChat) &&
                (peer.hudActionsV2 || (current?.peerSession == peer.peerSession && client.selectionStamp == initialSelection)) &&
                (current == null || current.hudActionsV2 == peer.hudActionsV2)
            return listeningGate(same, current != null && (app != null || signedIn), projection.showingPrompt())
        }
        fun stillCurrent() = gate() == ListeningGate.OPEN
        if (!stillCurrent() || (manualHudDark && !spokenDisplay.confirmed && !peer.hudActionsV2)) return
        if (micOwner != null || talk.isActive || dictation.value.listening) {
            notice(hudText(com.jsos.phone.R.string.hint_mic_busy))
            return
        }
        if (dictation.value.text.isNotBlank() || waitingPhotos().isNotEmpty() || currentHudRetry() != null) {
            notice(hudText(com.jsos.phone.R.string.hint_draft))
            return
        }
        stopCommandListener()
        projection.toContent()
        val controller = checkNotNull(currentPrompts)
        continuousListening.value = true
        val job =
            linkScope.launch(start = CoroutineStart.LAZY) {
                try {
                    val gates = combine(manager.state, client.connectionState, client.currentSessionKey,
                        client.gatewaySelection, controller.showing) { _, _, _, _, _ -> gate() }
                    guardListening(gates, ::stopContinuousListening) {
                        val selection = client.selectionStamp
                        var reason = ListeningEnd.MIC
                        fun validTurn() = stillCurrent() && selection == client.selectionStamp && continuousListening.value
                        runHudContinuousConversation(
                            stillCurrent = ::validTurn,
                            control = { words ->
                                val mode = HudVoiceMode.parse(words)
                                if (mode != null) applyHudVoiceMode(mode)
                                mode != null
                            },
                            listen = {
                                if (app == null) {
                                    client.agentActivity.first { it == AgentActivity.Ready }
                                } else {
                                    app.view.first { !it.busy && it.awaitingReply != true }
                                }
                                tts.speaking.first { !it }
                                if (!validTurn() || projection.showingPrompt()) null else captureContinuousSpeech()
                            },
                            ask = { text ->
                                // In a blank HUD the display command must also work during a text-only turn.
                                refreshCommandListener()
                                if (app ==
                                    null
                                ) {
                                    askDuringContinuousListening(client, tts, checkNotNull(owner), selection, text, ::validTurn)
                                } else {
                                    askExtensionConversation(tts, app, text, ::validTurn)
                                }
                            },
                            draft = { text ->
                                reason = ListeningEnd.DRAFT
                                if (validTurn()) {
                                    val draft = HudDictation(text)
                                    dictation.value = draft
                                    projection.focusSend(draft)
                                }
                            },
                            reportError = { reason = if (reason == ListeningEnd.DRAFT) ListeningEnd.FAILED else ListeningEnd.MIC },
                        )
                        if (validTurn()) stopContinuousListening(reason)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (continuousJob === kotlin.coroutines.coroutineContext[Job]) stopContinuousListening(ListeningEnd.FAILED)
                } finally {
                    // A late completion after STOP must not end a newer session.
                    if (continuousJob === kotlin.coroutines.coroutineContext[Job]) stopContinuousListening(ListeningEnd.FAILED)
                }
            }
        continuousJob = job
        job.start()
    }

    private fun stopContinuousListening(reason: ListeningEnd = ListeningEnd.STOP) {
        val job = continuousJob ?: return
        continuousJob = null
        continuousListening.value = false
        pauseContinuousCapture()
        job.cancel()
        log("continuous ended: ${reason.name}")
        notice(hudText(when (reason) {
            ListeningEnd.STOP -> com.jsos.phone.R.string.listen_stop
            ListeningEnd.CHANGED -> com.jsos.phone.R.string.listen_changed
            ListeningEnd.CLOSED -> com.jsos.phone.R.string.listen_closed
            ListeningEnd.LINK -> com.jsos.phone.R.string.listen_link
            ListeningEnd.MIC -> com.jsos.phone.R.string.listen_mic
            ListeningEnd.DRAFT -> com.jsos.phone.R.string.listen_draft
            ListeningEnd.FAILED -> com.jsos.phone.R.string.listen_failed
            ListeningEnd.OTHER_AUDIO -> com.jsos.phone.R.string.listen_audio
        }))
    }

    private fun pauseContinuousCapture() {
        if (!continuousRecording) return
        continuousRecording = false
        cancelDictation()
    }

    private suspend fun captureContinuousSpeech(): SpeechResult =
        try {
            suspendCancellableCoroutine { result ->
                continuousRecording = true
                val started =
                    startDictation(onTurn = { heard ->
                        linkScope.launch {
                            if (result.isActive) {
                                continuousRecording = false
                                result.resume(heard)
                            }
                        }
                    })
                if (!started) {
                    continuousRecording = false
                    result.resume(SpeechResult.Error(hudText(com.jsos.phone.R.string.listen_mic)))
                }
            }
        } finally {
            pauseContinuousCapture()
        }

    /**
     * The glasses' voice button (hold, MIC, the ring's double tap in the conversation), as 2.x's
     * `GlassesVoiceButtonMode`: a running call ends; LIVE starts one; COMMAND dictates into the
     * input row, and pressing again while listening stops.
     */
    private fun voiceFromGlasses() {
        if (continuousListening.value) {
            notice(hudText(com.jsos.phone.R.string.hint_stop_menu))
            return
        }
        if (micTaken()) return
        when {
            talk.isActive -> stopLiveTalk()
            // An extension's view takes dictated words; a call would talk to the gateway.
            _glassesVoiceMode.value == GlassesVoiceMode.LIVE && hudProjection?.openApp == null ->
                startLiveTalk(
                    fromGlasses = true,
                )
            dictation.value.listening -> {
                val draft = dictation.value.text
                if (!hudDictationCapture.finishDraft()) {
                    cancelDictation()
                    if (draft.isNotBlank()) {
                        dictation.value = HudDictation(draft)
                        hudProjection?.focusSend(dictation.value)
                    }
                }
            }
            else -> startDictation()
        }
    }

    /** Text dictated before this turn; what is heard now is added to it. */
    private var dictatedBefore = ""

    /** Voice actions from a companion can explain a missing grant, but only the phone can request it. */
    private fun hasMicrophoneFor(action: String): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return true
        }
        notice(hudText(com.jsos.phone.R.string.hint_allow_mic) + " ($action)")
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
                hudProjection === screen &&
                glasses === manager &&
                manager.localSession == localSession &&
                (manager.state.value as? HudLinkState.Ready)?.peerSession == peer &&
                screen.extensionDictationWindow(appId, peer) == window
        }
    }

    private suspend fun dictateOnGlasses(
        appId: String,
        onLevel: (Float) -> Unit,
    ): ExtensionDictationResult =
        withContext(Dispatchers.Main.immediate) {
            val ownsView =
                currentGlassesView(appId)
                    ?: return@withContext ExtensionDictationResult.Unavailable(hudText(com.jsos.phone.R.string.hint_unavailable))
            if (micOwner != null || dictation.value.listening || talk.isActive) {
                return@withContext ExtensionDictationResult.Unavailable(
                    hudText(com.jsos.phone.R.string.hint_mic_busy),
                )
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
                        val reply =
                            when {
                                !ownsView() ->
                                    ExtensionDictationResult.Unavailable(
                                        hudText(com.jsos.phone.R.string.hint_changed),
                                    )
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
                val started =
                    try {
                        startDictation(questionReply = replyToExtension, onQuestionLevel = levelToExtension)
                    } catch (failure: RuntimeException) {
                        log("extension dictation start failed: ${failure.javaClass.simpleName}")
                        cancelDictation()
                        false
                    }
                if (!started) {
                    finishExtensionDictation(
                        result,
                        ExtensionDictationResult.Unavailable(hudText(com.jsos.phone.R.string.listen_mic)),
                    )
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
        val outcome =
            when (result) {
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
            notice(problem ?: hudText(com.jsos.phone.R.string.hint_speech_missing))
            return false
        }
        stopCommandListener()
        tts.stop()
        // As 2.x: the glasses become the phone's communication device, so their microphone listens.
        // Without them the phone's own microphone would, far from the mouth: then nothing is recorded.
        if (!route.apply().glasses) {
            if (!talk.isActive) route.clear()
            notice(hudText(com.jsos.phone.R.string.hint_audio_link))
            if (spokenDisplay.confirmed) requestDisplay(false)
            log("dictation refused: the glasses are no audio device")
            return false
        }
        val peer = (glasses.state.value as? HudLinkState.Ready)?.peerSession
        val selection = client.selectionStamp
        val currentApp = hudProjection?.openApp
        val chat = currentApp?.photoAnalysisContext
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
                    val words =
                        if (heard ==
                            com.jsos.phone.voice.UtteranceRecognition.HEARING
                        ) {
                            dictatedBefore
                        } else {
                            joined(dictatedBefore, heard)
                        }
                    dictation.value = HudDictation(words, listening = true, heard = heard.isNotBlank())
                },
                onFinished = {
                    if (!talk.isActive) route.clear()
                    dictation.value = HudDictation(dictatedBefore)
                },
                onChatResult = { result ->
                    if (onTurn != null) {
                        onTurn(result)
                    } else {
                        when (result) {
                            is SpeechResult.Text -> {
                                val mode =
                                    if (result.requiresConfirmation) {
                                        null
                                    } else {
                                        HudVoiceMode.parse(
                                            result.text,
                                            addressed = dictatedBefore.isNotBlank() || waitingPhotos().isNotEmpty(),
                                        )
                                    }
                                if (mode == null) {
                                    dictated(result)
                                } else {
                                    linkScope.launch {
                                        if (peer != null &&
                                            peer == (glasses.state.value as? HudLinkState.Ready)?.peerSession &&
                                            selection == client.selectionStamp &&
                                            currentApp === hudProjection?.openApp &&
                                            chat == currentApp?.photoAnalysisContext
                                        ) {
                                            applyHudVoiceMode(mode)
                                        }
                                    }
                                }
                            }
                            SpeechResult.Empty -> notice(hudText(com.jsos.phone.R.string.hud_prompt_unheard))
                            is SpeechResult.Error -> notice(hudText(com.jsos.phone.R.string.hint_speech_fail))
                        }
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
        pauseContinuousCapture()
        if (micOwner != null || talk.isActive) return false
        if (dictation.value.listening) cancelDictation()
        return startDictation(questionReply = reply)
    }

    private fun cancelDictation() {
        hudDictationCapture.stop()
        if (!talk.isActive) route.clear()
        dictation.value = HudDictation(dictatedBefore)
        extensionDictation?.let {
            finishExtensionDictation(it, ExtensionDictationResult.Unavailable(hudText(com.jsos.phone.R.string.listen_stop)))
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
        if (hudProjection?.openApp != null ||
            dictation.value.listening ||
            dictation.value.text.isNotBlank() ||
            waitingPhotos().isNotEmpty()
        ) {
            return null
        }
        return client.currentChatOwner()?.let { hudRecovery.failed.value[it] }
    }

    private fun clearDictation() {
        currentHudRetry()?.let { hudRecovery.edit(it) }
        if (extensionDictation != null) {
            cancelDictation()
        } else if (dictation.value.listening) {
            hudDictationCapture.stop()
        }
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
        if (retry == null && waitingPhotos().isEmpty()) {
            HudVoiceMode.parse(liveText)?.let {
                dictation.value = HudDictation()
                dictatedBefore = ""
                applyHudVoiceMode(it)
                return
            }
        }
        // Local extension commands can run offline and do not consume photos from the current stage.
        val withPhotos = waitingPhotos().isNotEmpty()
        if (retry == null &&
            liveText.isNotEmpty() &&
            (app == null || !withPhotos) &&
            commandHandled(liveText, withPhotos, inApp = app != null)
        ) {
            dictation.value = HudDictation()
            dictatedBefore = ""
            return
        }
        if (app == null && (owner == null || !hudRecovery.begin(owner, retry))) {
            if (liveText.isNotBlank()) dictation.value = HudDictation(liveText)
            val reason =
                when {
                    owner == null -> hudText(com.jsos.phone.R.string.hint_connect)
                    hudRecovery.failed.value.containsKey(
                        owner,
                    ) ->
                    hudText(com.jsos.phone.R.string.hint_retry_draft)
                    else -> hudText(com.jsos.phone.R.string.hint_sending)
                }
            notice(reason)
            return
        }
        val text = retry?.text ?: liveText
        val stageOwner = photoOwner()
        val waiting = retry?.photos ?: photos.takeAll { stageOwner != null && it.owner == stageOwner }
        val turn =
            if (app == null &&
                owner != null &&
                text.isNotEmpty() &&
                HudLayouts.isRokidConversation(hudDisplay.value.layout)
            ) {
                phoneDictationPreview.begin(owner)
            } else {
                null
            }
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
            val previousHint = noticeTimer
            val sent = jpegs.size == waiting.size && runCatching { app.onSend(text, jpegs) }.getOrDefault(false)
            log("staged input to view ${app.id} sent=$sent, ${text.length} chars, ${jpegs.size} photo(s)")
            if (!sent) {
                photos.restore(waiting)
                dictation.value = HudDictation(text)
                if (noticeTimer === previousHint) notice(hudText(com.jsos.phone.R.string.hint_send_retry))
            }
            return
        }
        val draft = retry ?: HudSendDraft(checkNotNull(owner), text, waiting)
        val mode = client.composerQueueMode()
        val selection = client.selectionStamp
        val messageText = waiting.photoMessageText(text)
        scope.launch {
            val sent =
                runCatching {
                    client.sendMessage(
                        messageText,
                        waiting.map { it.image },
                        expectedGateway = draft.owner.gateway,
                        expectedSession = draft.owner.session,
                        localMessageId = localId,
                        expectedSelection = selection,
                        queueMode = mode,
                        requestId = draft.requestId,
                    )
                }.getOrDefault(false)
            log("staged input sent=$sent, ${text.length} chars, ${waiting.size} photo(s)")
            hudRecovery.finish(draft, sent)
            if (sent && client.currentChatOwner() == draft.owner) notePhotos(messageText, waiting.map { it.preview })
            if (!sent) {
                notice(
                    hudText(com.jsos.phone.R.string.hint_send_saved),
                )
            }
            phoneDictationPreview.end(turn)
        }
    }

    private fun analyzePhotoInGlassesChat(manager: GlassesLinkManager) {
        stopContinuousListening(ListeningEnd.OTHER_AUDIO)
        val projection = hudProjection
        val app = projection?.openApp
        val owner = client.currentChatOwner()
        val peer = (manager.state.value as? HudLinkState.Ready)?.peerSession
        val appContext = app?.photoAnalysisContext
        val appWindow = if (app != null && peer != null) projection.extensionDictationWindow(app.id, peer) else null
        val chatReady =
            if (app != null) {
                appContext != null && appWindow != null
            } else {
                owner != null && client.connectionState.value is ConnectionState.Connected
            }
        if (peer.isNullOrBlank() || !chatReady) {
            notice(hudText(com.jsos.phone.R.string.hint_connect_photo))
            return
        }
        val selection = client.selectionStamp

        fun stillCurrent(): Boolean {
            if ((manager.state.value as? HudLinkState.Ready)?.peerSession != peer ||
                hudProjection !== projection
            ) {
                return false
            }
            return if (app != null) {
                projection.openApp === app &&
                    appContext == app.photoAnalysisContext &&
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
                    val sent =
                        client.sendMessage(
                            PHOTO_ANALYSIS_PROMPT,
                            listOf(photo.image),
                            expectedGateway = chat.gateway,
                            expectedSession = chat.session,
                            localMessageId = null,
                            expectedSelection = selection,
                        )
                    if (sent && stillCurrent()) notePhotos(PHOTO_ANALYSIS_PROMPT, listOf(photo.preview))
                    sent
                }
            },
            report = { outcome ->
                notice(
                    when (outcome) {
                        HudPhotoAnalysis.Outcome.Capturing -> hudText(com.jsos.phone.R.string.hint_taking)
                        HudPhotoAnalysis.Outcome.Busy -> hudText(com.jsos.phone.R.string.hint_busy)
                        HudPhotoAnalysis.Outcome.CaptureFailed -> hudText(com.jsos.phone.R.string.hint_capture_fail)
                        HudPhotoAnalysis.Outcome.ChatChanged -> hudText(com.jsos.phone.R.string.hint_photo_changed)
                        HudPhotoAnalysis.Outcome.SendFailed -> hudText(com.jsos.phone.R.string.hint_photo_fail)
                        HudPhotoAnalysis.Outcome.Sent -> hudText(com.jsos.phone.R.string.hint_sent)
                    },
                )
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
            onResult(false, hudText(com.jsos.phone.R.string.hint_connect))
            return
        }
        val camera = manager.camera
        if (camera == null) {
            log("photo: the glasses link cannot take pictures")
            onResult(false, hudText(com.jsos.phone.R.string.hud_prompt_offline))
            return
        }
        camera.takePhoto { bytes, error ->
            if (bytes == null) {
                log("photo failed: ${error ?: "unknown"}")
                onResult(false, error ?: hudText(com.jsos.phone.R.string.hint_capture_fail))
                return@takePhoto
            }
            scope.launch {
                val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
                val image = StagedPhoto(ImageAttachment(encoded, "glasses-photo.jpg"), preview(bytes))
                withContext(Dispatchers.Main.immediate) {
                    val staged =
                        chatStage?.invoke(image) ?: photos.stage(image.copy(owner = checkNotNull(captureOwner)))
                    log("photo staged=$staged, ${bytes.size / 1024} KiB, ${photos.photos.value.size} waiting")
                    if (staged) {
                        onResult(true, hudText(com.jsos.phone.R.string.hint_ready))
                    } else if (chatStage != null) {
                        onResult(false, hudText(com.jsos.phone.R.string.hint_photo_unstaged))
                    } else {
                        notice(hudText(com.jsos.phone.R.string.hint_full))
                        onResult(false, hudText(com.jsos.phone.R.string.hint_full))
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
                if (connection is ConnectionState.Connected) {
                    client.currentGatewayFingerprint?.let {
                        AttachmentOwner(it, session ?: OpenClawClient.MAIN_SESSION)
                    }
                } else {
                    null
                }
            }.distinctUntilChanged().collect { phoneDictationPreview.invalidateUnless(it) }
        }
        // A failed call says why on the glasses; a new call wipes the old word.
        scope.launch {
            talk.state.collect { state ->
                if (!state.isRunning && state !is TalkState.Connecting) {
                    withContext(Dispatchers.Main.immediate) {
                        if (talk.state.value === state && !talk.isActive) releaseLiveRoute()
                    }
                }
                when {
                    state is TalkState.Error -> notice(hudText(com.jsos.phone.R.string.hint_live_fail))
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
        val device = identity?.deviceId.orEmpty().take(DEVICE_ID_LOG_CHARS)
        log("core $clientVersion started, device $device, configured=${settings.value.isConfigured}")
        scheduleQuietEnd()
        if (tts.enabled.value) log("tts enabled (${tts.provider})")
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            client.replySignals.collect { event ->
                val key = event.key
                if (key in hiddenSessions.value) return@collect
                val session = client.sessions.value.firstOrNull { it.key == key } ?: SessionInfo(key)
                incomingReply(
                    namedSession(session, settings.value.useChatAlias).name, null, null, key, event.selection,
                )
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
                    override val quietUntil: StateFlow<Long> get() = quietDeadline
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

            override val glasses: ExtensionGlasses =
                RokidExtensionGlasses(
                    { this@CoreContainer.glasses },
                    scope,
                    onTarget = { label, app, conversation -> incomingReply(label, app, conversation) },
                    onIncomingReply = { label -> incomingReply(label, null, null) },
                )

            override val liveAudio: ExtensionLiveAudio =
                object : ExtensionLiveAudio {
                    override fun take(owner: String): Boolean = acquire(owner, glassesMic = false)

                    override fun takeGlasses(owner: String): Boolean = acquire(owner, glassesMic = true)

                    override fun glassesInput(owner: String): AudioDeviceInfo? =
                        if (micOwner == owner) route.glassesInput() else null

                    private fun acquire(
                        owner: String,
                        glassesMic: Boolean,
                    ): Boolean {
                        if (micOwner?.let { it != owner } == true) return false
                        if (!hasMicrophoneFor(owner)) return false
                        if (talk.isActive) stopLiveTalk()
                        stopContinuousListening(ListeningEnd.OTHER_AUDIO)
                        if (dictation.value.listening) cancelDictation()
                        micOwner = owner
                        stopCommandListener()
                        tts.stop()
                        if (glassesMic) {
                            if (!runCatching { route.apply().glasses }.getOrDefault(false)) {
                                release(owner)
                                notice(hudText(com.jsos.phone.R.string.hint_audio_link))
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
                        linkScope.launch { refreshCommandListener() }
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
                    override fun chooseOnGlasses(title: String, labels: List<String>, onSelected: (Int) -> Unit): Boolean {
                        val manager = this@CoreContainer.glasses
                        val link = manager.state.value as? HudLinkState.Ready ?: return false
                        val selection = client.selectionStamp
                        return localChoices.show(title, labels, {
                            manager.state.value === link && client.selectionStamp == selection &&
                                approvals.approvals.value.isEmpty() && approvals.questions.value.isEmpty() &&
                                !manualHudDark && !spokenDisplay.requested
                        }, onSelected)
                    }

                    override fun currentGlassesView(appId: String): (() -> Boolean)? =
                        this@CoreContainer.currentGlassesView(appId)

                    override suspend fun dictateOnGlasses(
                        appId: String,
                        onLevel: (Float) -> Unit,
                    ): ExtensionDictationResult = this@CoreContainer.dictateOnGlasses(appId, onLevel)

                    override fun changeGlassesBrightness(step: Int): Pair<Boolean, String> {
                        if (step != 1 && step != -1) return false to hudText(com.jsos.phone.R.string.hint_brightness) + " · " + hudText(com.jsos.phone.R.string.hint_missing)
                        val ready =
                            this@CoreContainer.glasses.state.value as? HudLinkState.Ready
                                ?: return false to hudText(com.jsos.phone.R.string.hud_prompt_offline)
                        if (ready.carrier == CarrierKind.DIRECT) {
                            val next =
                                (brightnessState.value + step).coerceIn(
                                    GlassesDisplay.MIN_BRIGHTNESS,
                                    GlassesDisplay.MAX_BRIGHTNESS,
                                )
                            val applied = applyDirectBrightness(next)
                            if (manualHudDark) return true to hudText(com.jsos.phone.R.string.hint_brightness) + " $next/15 · " + hudText(com.jsos.phone.R.string.hint_saved)
                            return if (applied) {
                                true to hudText(com.jsos.phone.R.string.hint_brightness) + " $next/15 · " + hudText(com.jsos.phone.R.string.hint_applied)
                            } else {
                                false to hudText(com.jsos.phone.R.string.hint_saved_error)
                            }
                        }
                        val queued = sendHudCommand(HudCommandKinds.BRIGHTNESS_STEP, step.toString(), quiet = true)
                        return if (queued) {
                            true to hudText(com.jsos.phone.R.string.hint_applied)
                        } else {
                            false to hudText(com.jsos.phone.R.string.hint_send_retry)
                        }
                    }

                    override fun takeGlassesPhoto(): Pair<Boolean, String> {
                        val manager = this@CoreContainer.glasses
                        if (manager.camera == null) return false to hudText(com.jsos.phone.R.string.hint_cam_off)
                        if (photos.photos.value.size >= PhotoStage.MAX) return false to hudText(com.jsos.phone.R.string.hint_full)
                        val owner = client.currentChatOwner()
                        val view = hudProjection?.openApp?.id
                        // Queue the device request after the immediate acknowledgement. Some drivers
                        // report a failure synchronously; that outcome must stay visible.
                        linkScope.launch(Dispatchers.Main) {
                            if (owner != client.currentChatOwner() || view != hudProjection?.openApp?.id) {
                                notice(hudText(com.jsos.phone.R.string.hint_photo_changed))
                                return@launch
                            }
                            this@CoreContainer.takeGlassesPhoto(manager, onResult = { ok, _ ->
                notice(if (ok) hudText(com.jsos.phone.R.string.hint_ready) else hudText(com.jsos.phone.R.string.hint_capture_fail))
                            }, chatStage = { photo ->
                                owner == client.currentChatOwner() &&
                                    view == hudProjection?.openApp?.id &&
                                    photoOwner(view)?.let { photos.stage(photo.copy(owner = it)) } == true
                            })
                        }
                        return true to hudText(com.jsos.phone.R.string.hint_requested)
                    }

                    private fun withVoiceHud(
                        action: (HudProjection, HudLinkState.Ready) -> Pair<Boolean, String>,
                    ): Pair<Boolean, String> {
                        val peer =
                            this@CoreContainer.glasses.state.value as? HudLinkState.Ready
                                ?: return false to hudText(com.jsos.phone.R.string.hud_prompt_offline)
                        val surface = hudProjection ?: return false to hudText(com.jsos.phone.R.string.hint_hud_wait)
                        if (surface.showingPrompt()) return false to hudText(com.jsos.phone.R.string.hint_card)
                        return action(surface, peer)
                    }

                    override fun openGlassesSession(name: String) =
                        withVoiceHud { surface, _ ->
                            surface.openVoiceSession(
                                name,
                                hiddenSessions.value,
                            ) { namedSession(it, settings.value.useChatAlias).name }
                        }

                    override fun selectGlassesAppSlot(
                        appName: String,
                        slotName: String,
                    ) = withVoiceHud { surface, _ ->
                        if (appName.isBlank() || slotName.isBlank()) {
                            false to hudText(com.jsos.phone.R.string.hint_slot)
                        } else {
                            surface.selectVoiceSlot(appName.trim(), slotName.trim())
                        }
                    }

                    override fun setVisibleGlassesChatPin(pinned: Boolean) =
                        withVoiceHud { surface, peer ->
                            val local = this@CoreContainer.glasses.localSession
                            val window = surface.visiblePinWindow(peer.peerSession)
                            if (manualHudDark ||
                                observedHudDark.value == (peer.peerSession to true) ||
                                waitingPhotos().isNotEmpty() ||
                                local.isBlank() ||
                                peer.peerSession.isBlank() ||
                                window == null
                            ) {
                                false to hudText(com.jsos.phone.R.string.hint_no_panel)
                            } else {
                                val pin = HudChatPinCommand(local, peer.peerSession, window, pinned)
                                if (sendHudCommand(HudCommandKinds.CHAT_PIN_SET, quiet = true, chatPin = pin)) {
                                    true to
                                        if (pinned) {
                                            hudText(com.jsos.phone.R.string.hint_pin)
                                        } else {
                                            hudText(com.jsos.phone.R.string.hint_unpin)
                                        }
                                } else {
                                    false to hudText(com.jsos.phone.R.string.hud_prompt_offline)
                                }
                            }
                        }

                    override fun openGlassesApp(name: String): Pair<Boolean, String> =
                        withVoiceHud { surface, _ ->
                            val label = name.trim()
                            if (label.isEmpty() ||
                                label.length > 100
                            ) {
                                return@withVoiceHud false to hudText(com.jsos.phone.R.string.hint_app_name)
                            }
                            when (surface.openNamedView(label)) {
                                true -> true to hudText(com.jsos.phone.R.string.hint_view) + " · $label"
                                false -> false to hudText(com.jsos.phone.R.string.hint_name_conflict)
                                null ->
                                    if (sendHudCommand(HudCommandKinds.OPEN_APP, label, quiet = true)) {
                                        true to hudText(com.jsos.phone.R.string.hint_app_start)
                                    } else {
                                        false to hudText(com.jsos.phone.R.string.hud_prompt_offline)
                                    }
                            }
                        }

                    override fun setGlassesAppLive(
                        id: String,
                        on: Boolean,
                    ): Pair<Boolean, String> {
                        if (on &&
                            this@CoreContainer.glasses.state.value !is HudLinkState.Ready
                        ) {
                            return false to
                                hudText(com.jsos.phone.R.string.hud_prompt_offline)
                        }
                        val app =
                            hudApps.value.singleOrNull { it.id == id }
                                ?: return false to hudText(com.jsos.phone.R.string.hint_unavailable)
                        val result = app.setLive(on) ?: return false to hudText(com.jsos.phone.R.string.hint_unavailable)
                        if (on && result.first) hudProjection?.openApp(app.id)
                        return result
                    }

                    override fun runAddressedLiveCommand(text: String) =
                        this@CoreContainer.runAddressedLiveCommand(text, fromGlasses = true)

                    override fun stopSpeaking(): String {
                        tts.stop()
                        return hudText(com.jsos.phone.R.string.hint_end_read)
                    }

                    override fun closeGlasses(): String =
                        if (exitGlasses()) {
                            hudText(com.jsos.phone.R.string.hint_closed)
                        } else {
                            hudText(com.jsos.phone.R.string.hud_prompt_offline)
                        }

                    override fun liveTalk(on: Boolean?): String {
                        val start = on ?: !talk.isActive
                        if (start == talk.isActive) return if (start) hudText(com.jsos.phone.R.string.hint_live_on) else hudText(com.jsos.phone.R.string.hint_live_off)
                        if (start) startLiveTalk() else stopLiveTalk()
                        return if (start) "Live Talk" else hudText(com.jsos.phone.R.string.hint_live_off)
                    }

                    override fun cycleSession(step: Int): String {
                        val skip = hiddenSessions.value
                        val sessions =
                            client.sessions.value.filter {
                                SessionNames.shouldShowInPicker(it) &&
                                    it.key !in skip
                            }
                        if (sessions.isEmpty()) return hudText(com.jsos.phone.R.string.hint_no_sessions)
                        val index = sessions.indexOfFirst { it.key == client.currentSessionKey.value }
                        val next = sessions[(index + step).mod(sessions.size)]
                        client.switchSession(next.key)
                        return next.name
                    }

                    override fun cycleModel(step: Int): String {
                        val models = client.modelOptions.value
                        val hidden = hiddenModels.value
                        val options = models.options.filterNot { it.ref.trim().lowercase() in hidden }
                        if (options.isEmpty()) return hudText(com.jsos.phone.R.string.hint_no_models)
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
                    ): Boolean = noticeDelivery.publishGlassesAppNotice(appId, title, preview, onOpen)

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
                        return hudText(com.jsos.phone.R.string.hint_gateway)
                    }
                }

            override fun gateway(): ExtensionGateway? =
                settingsStore.settings.value
                    .takeIf { it.isConfigured }
                    ?.let { ExtensionGateway(it.host.trim(), it.token.trim()) }

            override fun log(message: String) = this@CoreContainer.log(message)
        }

    /** An extension's live session holds the microphone; Core's own listening waits (ExtensionLiveAudio). */
    @Volatile
    private var micOwner: String? = null
        set(value) {
            field = value
            extensionAudio.value = value != null
        }
    private val extensionAudio = MutableStateFlow(false)

    internal val needsCpu by lazy {
        val speech = combine(talk.state, dictation, continuousListening, extensionAudio, tts.speaking) { call, draft, continuous, external, reading ->
            call.isRunning || draft.listening || continuous || external || reading
        }
        combine(speech, client.agentActivity, client.connectionState, hudLink) { audio, agent, gateway, link ->
            audio || agent != AgentActivity.Ready || gateway is ConnectionState.Connecting ||
                gateway is ConnectionState.Authenticating || link is HudLinkState.Connecting
        }.distinctUntilChanged()
    }

    /** True (and said on the surfaces) while an extension holds the microphone. */
    private fun micTaken(): Boolean {
        val owner = micOwner ?: return false
        notice(hudText(com.jsos.phone.R.string.hint_mic_busy) + " ($owner)")
        return true
    }

    private val extensions: List<CoreExtension> by lazy {
        runCatching { CoreExtensions.load() }.getOrElse { emptyList() }
    }

    private fun runAddressedLiveCommand(
        text: String,
        fromGlasses: Boolean,
    ): Boolean {
        if (fromGlasses) {
            HudVoiceMode.parse(text, addressed = true)?.let { mode ->
                linkScope.launch { applyHudVoiceMode(mode) }
                return true
            }
        }
        return extensions.any { extension ->
            runCatching { extension.handleLiveCommand(text, fromGlasses) }
                .onFailure { log("live command failed (${it.javaClass.simpleName})") }
                .getOrDefault(false)
        }
    }

    private fun commandHandled(
        text: String,
        withPhotos: Boolean,
        inApp: Boolean,
    ): Boolean =
        extensions.any { extension ->
            runCatching {
                if (inApp) {
                    extension.handleHudAppCommand(
                        text,
                        withPhotos,
                    )
                } else {
                    extension.handleCommand(text, withPhotos)
                }
            }.onFailure { log("extension ${extension.id} command failed (${it.javaClass.simpleName})") }
                .getOrDefault(false)
        }

    /** The extensions' glasses views, once they started. */
    private val watchChannels = MutableStateFlow<List<ExtensionWatchChannel>>(emptyList())
    private val hudApps = MutableStateFlow<List<ExtensionHudApp>>(emptyList())

    override val voiceOptions: List<com.jsos.extension.phone.VoiceOptionSwitch>
        get() = extensions.flatMap { it.voiceOptions() }

    override val extensionScreens: List<ExtensionScreen> by lazy {
        extensions.flatMap { extension -> runCatching { extension.screens() }.getOrElse { emptyList() } }
    }

    private fun startExtensions() {
        // A refused handshake goes to whoever put the gateway behind a login proxy.
        scope.launch {
            client.handshakeRejections.collect { rejection ->
                gatewayAccess().forEach {
                    runCatching {
                        it.onRejected(
                            rejection.originUrl,
                            rejection.httpCode,
                            rejection.selection,
                        )
                    }
                }
            }
        }
        extensions.forEach { extension ->
            val host =
                object : ExtensionHost by extensionHost {
                    override val speech =
                        object : ExtensionSpeech by extensionHost.speech {
                            override fun speak(
                                text: String,
                                voice: String?,
                                onDone: (Boolean) -> Unit,
                            ) = tts.readFor(HudReadingSource.Extension(extension.id), text, voice, onDone)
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
        if (choice.triple == RingTapAction.EXTENSION &&
            hudProjection != null &&
            glasses.state.value is HudLinkState.Ready
        ) {
            sendRingActions(quiet = true)
        }
        watchChannels.value =
            extensions
                .flatMap { it.watchChannels() }
                .filter { it.id.isNotBlank() && it.id != "core" && it.label.isNotBlank() }
                .groupBy { it.id }
                .values
                .mapNotNull { it.singleOrNull() }
        hudApps.value =
            extensions.flatMap { extension -> runCatching { extension.hudApps() }.getOrElse { emptyList() } }
        extensionTranscribers.value =
            extensions
                .flatMap { extension -> runCatching { extension.recognizers() }.getOrElse { emptyList() } }
                .map(::ExtensionTranscriber)
    }

    override fun setRecognitionLocale(id: String) = settingsStore.setRecognitionLocale(id)

    override fun saveSettings(settings: GatewaySettings) = settingsStore.save(settings)

    override fun connect() {
        val current = settings.value
        if (!current.isConfigured) return
        val config = current.toConfig(clientVersion)
        val slot = extensions.firstNotNullOfOrNull { it.personalLoginSlot(context, config.webSocketUrl) }
        client.connect(config.copy(personalLoginSlot = slot))
    }

    override fun disconnect() = client.disconnect()

    override fun startLiveTalk() = startLiveTalk(fromGlasses = false)

    private fun startLiveTalk(fromGlasses: Boolean) {
        if (micTaken()) return
        stopContinuousListening(ListeningEnd.OTHER_AUDIO)
        stopCommandListener()
        if (!hasMicrophoneFor("Live Talk")) return
        tts.stop()
        val chosen = runCatching { route.apply() }.getOrNull()
        if (chosen == null || (fromGlasses && !chosen.glasses)) {
            runCatching { route.clear() }
            notice(hudText(com.jsos.phone.R.string.hint_audio_link))
            return
        }
        liveRouteOwned.set(true)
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

    private fun releaseLiveRoute() {
        if (!liveRouteOwned.compareAndSet(true, false)) return
        liveStartedFromGlasses = false
        liveCompanionOwner.value = null
        if (micOwner == null && !dictation.value.listening && !tts.speaking.value) runCatching { route.clear() }
    }

    override fun stopLiveTalk() {
        talk.stop()
        releaseLiveRoute()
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
