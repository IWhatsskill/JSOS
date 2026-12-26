package com.jsos.glasses

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.jsos.core.protocol.HudCommandBody
import com.jsos.core.protocol.HudCommandKinds
import com.jsos.core.protocol.HudInputKinds
import com.jsos.core.protocol.HudInputSources
import com.jsos.core.protocol.HudQuiet
import com.jsos.core.protocol.HudRingForgetResult
import com.jsos.core.protocol.HudRingMeasure
import com.jsos.core.protocol.HudStatusBody
import com.jsos.core.protocol.HudTalkFrame
import com.jsos.core.protocol.LinkState
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.RingStatus
import com.jsos.core.protocol.RingTapAction
import com.jsos.design.localization.UiLanguages
import com.jsos.extension.hud.HudCameraListener
import com.jsos.extension.hud.HudCameraProvider
import com.jsos.extension.hud.HudTalkVisual
import com.jsos.glasses.ring.R08BleController
import com.jsos.glasses.ring.RingAccessibilityRecovery
import com.jsos.glasses.ring.RingActionSettings
import com.jsos.glasses.ring.RingCommands
import com.jsos.glasses.ring.RingMeasureBridge
import com.jsos.glasses.ring.RingMetric
import com.jsos.glasses.ring.RingReading
import com.jsos.glasses.ring.result
import com.jsos.glasses.ring.RingOwner
import com.jsos.glasses.ring.RingOwnershipMonitor
import com.jsos.glasses.ring.RingOwnershipPolicy
import com.jsos.glasses.ring.RokidSceneSender
import com.jsos.glasses.ring.currentRingOwner
import com.jsos.glasses.ring.ringInputStatus
import com.jsos.glasses.ring.showRingOwner
import com.jsos.transport.rokid.hud.CxrSCarrier
import com.jsos.transport.rokid.hud.HudLink
import com.jsos.transport.rokid.hud.RokidScenes
import java.util.ServiceConfigurationError
import java.util.ServiceLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement

/**
 * Owns the one link of this process. The activity may be recreated (Hi Rokid relaunches the HUD
 * when its session opens, the display sleeps and wakes); the link and its CXR bridge stay.
 * Commands from Core (Rokid AR capture, the ring) are carried out here, whether or not the screen
 * is up. The ring bridge runs in its own `:ring` process, which starts this class too: there only
 * the recovery runs, never a second link.
 */
class HudApplication : Application() {
    private val log: (String) -> Unit = { Log.i(TAG, it) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Pairs the ring from the HUD process while the bridge is off (2.x fallback); JSOS then reads it in front. */
    private var fallbackRing: R08BleController? = null
    private var ringOwnership: RingOwnershipMonitor? = null
    private val ringInputListener =
        object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = refreshRegularRingStatus()

            override fun onInputDeviceRemoved(deviceId: Int) = refreshRegularRingStatus()

            override fun onInputDeviceChanged(deviceId: Int) = refreshRegularRingStatus()
        }

    internal val talkVisual: HudTalkVisual? by lazy {
        try {
            ServiceLoader.load(HudTalkVisual::class.java, classLoader).firstOrNull()
        } catch (failure: ServiceConfigurationError) {
            log("talk visual unavailable: " + failure.javaClass.simpleName)
            null
        } catch (failure: LinkageError) {
            log("talk visual unavailable: " + failure.javaClass.simpleName)
            null
        }
    }
    internal val talkDisplay = HudTalkDisplay(scope, SystemClock::elapsedRealtime)
    val link: HudLink by lazy {
        HudLink(BuildConfig.VERSION_NAME, scope, { CxrSCarrier(log) }, log, talkVisual = talkVisual?.label, watchDisplayControl = true, appNotices = true, ringMetrics = true, microphoneLevel = true, hudActionsV2 = true)
    }

    private val ringMeasurements: RingMeasureBridge by lazy { RingMeasureBridge(scope, ::dispatchMeasurement) { link.sendRingResult(it) } }

    private fun dispatchMeasurement(request: HudRingMeasure) {
        if (request.stop) {
            fallbackRing?.stopMeasurement(request.requestId)
            RingCommands.measure(this, request)
            return
        }
        if (currentRingOwner(this) != RingOwner.V2) {
            ringMeasurements.report(request.result(RingReading("unavailable")))
        } else if (RingAccessibilityRecovery.isEnabled(this)) {
            RingCommands.measure(this, request)
        } else {
            val metric = RingMetric.entries.firstOrNull { it.key == request.metric } ?: return
            val active = fallbackRing ?: R08BleController(this, log).also { fallbackRing = it }
            active.measure(request.requestId, metric, allowBondedStartup = true) { reading ->
                ringMeasurements.report(request.result(reading))
            }
        }
    }

    internal val camera: HudCameraController by lazy {
        HudCameraController(
            scope = scope,
            readyLink = { link.state.value as? LinkState.Ready },
            findCamera = {
                ServiceLoader.load(HudCameraProvider::class.java, classLoader).firstOrNull()?.let { provider ->
                    { listener: HudCameraListener -> provider.create(this, listener) }
                }
            },
            sendStatus = link::sendCameraStatus,
            sendFrame = { ready, frame, preferBinary -> link.sendHudMediaFrame(frame, preferBinary, ready) },
            trace = { message -> Log.w("JsosHudMedia", message) },
        )
    }

    private val _uiLanguage: MutableStateFlow<String> by lazy { MutableStateFlow(HudPrefs.uiLanguage(this)) }
    internal val uiLanguage: StateFlow<String> by lazy { _uiLanguage.asStateFlow() }

    internal val promptWake = HudPromptWake()
    private val _quiet = MutableStateFlow(false)
    internal val quiet = _quiet.asStateFlow()
    private var quietTimer: kotlinx.coroutines.Job? = null

    private fun setQuietUntil(until: Long) {
        quietTimer?.cancel()
        val now = System.currentTimeMillis()
        val active = HudQuiet.active(until, now)
        _quiet.value = active
        HudPrefs.setQuietUntil(this, if (active) until else HudQuiet.OFF)
        if (active) {
            _replyWakeNotice.value = null
            routedUntil = 0L
            if (until != HudQuiet.ALWAYS) {
                quietTimer = scope.launch {
                    delay((until - now).coerceAtMost(7_200_000L))
                    setQuietUntil(HudQuiet.OFF)
                }
            }
        }
    }

    internal var darkTools = false
        private set
    private val _darkControls = MutableStateFlow<com.jsos.core.protocol.DarkControls?>(null)
    internal val darkControls = _darkControls.asStateFlow()

    private val _manualDark = MutableStateFlow(false)
    internal val manualDark = _manualDark.asStateFlow()

    private val _spokenDark = MutableStateFlow(false)
    internal val spokenDark = _spokenDark.asStateFlow()

    internal fun setSpokenDark(active: Boolean) =
        applyManualDark(active, reportCurrent = true, spoken = true)

    internal fun setManualDark(active: Boolean) = applyManualDark(active, reportCurrent = false)

    private fun applyManualDark(active: Boolean, reportCurrent: Boolean, spoken: Boolean = false) {
        val allowed = !active || spoken || HudPrefs.darkVoiceEnabled(this) || darkTools
        val actual = manualDisplayReport(_manualDark.value, active, allowed, reportCurrent) ?: return
        if (spoken || !actual) _spokenDark.value = actual && spoken
        if (_manualDark.value != actual) {
            _manualDark.value = actual
            if (actual) _replyWakeNotice.value = null
        }
        if (!actual) _darkControls.value = null
        publishManualDark()
    }

    private fun publishManualDark() {
        val active = manualDark.value
        val kind = if (active) HudInputKinds.MANUAL_DARK_ON else HudInputKinds.MANUAL_DARK_OFF
        val sent = link.sendInput(kind, HudInputSources.HUD)
        log("hud manual dark=$active sent=$sent")
    }

    // A resumed activity can veto a change (pin, history, menu, live input).
    internal var replyVisibility: (() -> Boolean)? = null
    private var routedUntil = 0L

    internal fun replyOwnsLaunch(): Boolean = SystemClock.elapsedRealtime() < routedUntil

    private fun answerVisibility(id: String) {
        if (quiet.value || id.length != 36 || manualDark.value || camera.presentation.value.dark ||
            !HudPrefs.wakeOnStream(this) || link.state.value !is LinkState.Ready
        ) return
        val open = !camera.presentation.value.active && (replyVisibility?.invoke() ?: true)
        val kind = if (open) HudInputKinds.REPLY_OPEN else HudInputKinds.REPLY_STAY
        if (open) routedUntil = SystemClock.elapsedRealtime() + REPLY_WAKE_LIFETIME_MS
        link.sendInput(kind, HudInputSources.HUD, noticeId = id)
    }

    internal class ReplyWakeNotice(
        val label: String,
        val peer: LinkState.Ready,
        val expiresAt: Long,
        val routed: Boolean,
    )

    private val replyWakeDisplay by lazy { HudWake(this, log) }
    private val _replyWakeNotice = MutableStateFlow<ReplyWakeNotice?>(null)
    internal val replyWakeNotice = _replyWakeNotice.asStateFlow()

    /** The pending notice belongs to this peer and may be shown by at most one HUD Activity. */
    internal fun consumeReplyWakeNotice(notice: ReplyWakeNotice): Boolean {
        if (!_replyWakeNotice.compareAndSet(notice, null)) return false
        return link.state.value === notice.peer &&
            SystemClock.elapsedRealtime() <= notice.expiresAt &&
            !quiet.value && !manualDark.value && HudPrefs.wakeOnStream(this) && !camera.presentation.value.dark
    }

    private fun acceptReplyWakeNotice(value: String, routed: Boolean = false) {
        if (quiet.value || manualDark.value) return
        val ready = link.state.value as? LinkState.Ready ?: return
        val label = value.filterNot(Char::isISOControl).trim().take(REPLY_LABEL_CHARS)
        if (label.isEmpty() || !HudPrefs.wakeOnStream(this) || camera.presentation.value.dark) return
        val notice = ReplyWakeNotice(label, ready, SystemClock.elapsedRealtime() + REPLY_WAKE_LIFETIME_MS, routed)
        _replyWakeNotice.value = notice
        log("reply wake command received")
        replyWakeDisplay.nudge()
        scope.launch {
            delay(REPLY_WAKE_LIFETIME_MS)
            _replyWakeNotice.compareAndSet(notice, null)
        }
    }

    override fun onCreate() {
        super.onCreate()
        log("ring bridge recovery: ${RingAccessibilityRecovery.ensureEnabled(this)}")
        if (getProcessName() != packageName) return
        setQuietUntil(HudPrefs.quietUntil(this))
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            link.cameraCommands.collect { camera.handle(it) }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            link.commands.collect { runCommand(it.body) }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            link.ringMeasurements.collect { frame ->
                val ready = link.state.value as? LinkState.Ready ?: return@collect
                val request = runCatching {
                    ProtocolJson.codec.decodeFromJsonElement(HudRingMeasure.serializer(), frame.body)
                }.getOrNull() ?: return@collect
                ringMeasurements.bind(ready.peer.session, link.localSession)
                ringMeasurements.accept(frame.seq, request)
            }
        }
        if (talkVisual != null) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                link.talkFrames.collect { envelope ->
                    val ready = link.state.value as? LinkState.Ready ?: return@collect
                    val frame = HudTalkFrame.read(envelope.body) ?: return@collect
                    talkDisplay.bind(ready.peer.session, link.localSession)
                    talkDisplay.accept(frame)
                }
            }
        }
        link.start()
        // The ring's state from the bridge, for Core's RING TOOLS (2.x status line); again on every link.
        ringStatus = if (RingAccessibilityRecovery.isEnabled(this)) RingStatus.SEARCHING else RingStatus.OFF
        ContextCompat.registerReceiver(
            this,
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    if (intent.action == RingCommands.MEASURE_RESULT) {
                        val ready = link.state.value as? LinkState.Ready ?: return
                        ringMeasurements.bind(ready.peer.session, link.localSession)
                        RingCommands.result(intent)?.let(ringMeasurements::report)
                        return
                    }
                    if (intent.action == RingCommands.EXTENSION_ACTION) {
                        if (RingActionSettings.triple(context) == RingTapAction.EXTENSION) {
                            val sent = link.sendInput(HudInputKinds.RING_EXTENSION, HudInputSources.RING)
                            log("ring extension forwarded=$sent")
                        }
                        return
                    }
                    RingCommands.forgetResult(intent)?.let { result ->
                        publishRingStatus(forget = result)
                        return
                    }
                    val reported = intent.getStringExtra(RingCommands.EXTRA_STATUS) ?: return
                    publishRingStatus(reported)
                }
            },
            IntentFilter(RingCommands.STATUS_ACTION).apply {
                addAction(RingCommands.EXTENSION_ACTION)
                addAction(RingCommands.MEASURE_RESULT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        ringOwnership =
            RingOwnershipMonitor(this) { owner ->
                val ownServiceEnabled = RingAccessibilityRecovery.isEnabled(this)
                if (!RingOwnershipPolicy.mayUseFallback(owner, ownServiceEnabled)) {
                    fallbackRing?.stop()
                    fallbackRing = null
                }
                val initial = if (ownServiceEnabled) ringInputStatus(this) else RingStatus.OFF
                publishRingStatus(initial)
            }
        ringOwnership?.start()
        getSystemService(InputManager::class.java)?.registerInputDeviceListener(
            ringInputListener,
            Handler(Looper.getMainLooper()),
        )
        scope.launch {
            link.state.collect { state ->
                val ready = state as? LinkState.Ready
                val localSession = if (ready != null) link.localSession else ""
                _darkControls.value = null
                if (ready != null) {
                    darkTools = ready.peer.hudActionsV2
                    if (!darkTools && !HudPrefs.darkVoiceEnabled(this@HudApplication) && !spokenDark.value) setManualDark(false)
                }
                ringMeasurements.bind(ready?.peer?.session.orEmpty(), localSession)
                talkDisplay.bind(ready?.peer?.session.orEmpty(), localSession)
                camera.onLinkChanged()
                // Losing the controller must never strand a wearer with an invisible HUD.
                if (ready == null) routedUntil = 0L
                if (ready == null && spokenDark.value) setSpokenDark(false)
                _replyWakeNotice.value?.takeIf { it.peer !== state }?.let { notice ->
                    _replyWakeNotice.compareAndSet(notice, null)
                }
                if (state is LinkState.Ready) {
                    publishRingStatus()
                    publishManualDark()
                }
            }
        }
    }

    /** The ring as the bridge last said; OFF while the bridge is not enabled. */
    private var ringStatus = RingStatus.OFF

    private fun runCommand(body: JsonElement) {
        val command =
            runCatching { ProtocolJson.codec.decodeFromJsonElement(HudCommandBody.serializer(), body) }
                .getOrElse {
                    log("command malformed")
                    return
                }
        when (command.kind) {
            HudCommandKinds.DARK_CONTROLS -> {
                val ready = link.state.value as? LinkState.Ready ?: return
                if (!ready.peer.hudActionsV2 || !manualDark.value) return
                val controls = runCatching {
                    ProtocolJson.codec.decodeFromString(com.jsos.core.protocol.DarkControls.serializer(), command.value)
                }.getOrNull() ?: return
                if (controls.peer == link.localSession && controls.token.isNotBlank()) _darkControls.value = controls
            }
            HudCommandKinds.MANUAL_DARK_SET -> {
                val active = when (command.value) {
                    "on" -> true
                    "off" -> false
                    else -> return
                }
                applyManualDark(active, reportCurrent = true)
            }
            HudCommandKinds.RING_ACTIONS -> {
                val (triple, quadruple) = RingTapAction.decode(command.value)
                RingActionSettings.save(this, triple, quadruple)
                RingCommands.syncActions(this, triple, quadruple)
                log("ring actions triple=${triple.id} quadruple=${quadruple.id}")
            }
            HudCommandKinds.RING_RECONNECT -> reconnectRing()
            HudCommandKinds.RING_FORGET -> forgetRing(command.value)
            HudCommandKinds.RING_SETUP -> setUpRing()
            // These commands are owned by the activity and its currently displayed window.
            HudCommandKinds.EXIT, HudCommandKinds.OPEN_APP, HudCommandKinds.BRIGHTNESS_STEP,
            HudCommandKinds.VOICE_DARK_SET, HudCommandKinds.CHAT_PIN_SET -> Unit
            HudCommandKinds.QUIET_UNTIL -> HudQuiet.decode(command.value, System.currentTimeMillis())?.let(::setQuietUntil)
            HudCommandKinds.REPLY_CHECK -> answerVisibility(command.value)
            HudCommandKinds.REPLY_ROUTED -> {
                if (quiet.value) return
                routedUntil = SystemClock.elapsedRealtime() + REPLY_WAKE_LIFETIME_MS
                acceptReplyWakeNotice(command.value, routed = true)
            }
            HudCommandKinds.REPLY_NOTICE -> acceptReplyWakeNotice(command.value)
            HudCommandKinds.UI_LANGUAGE -> {
                val tag = UiLanguages.normalizedTag(command.value) ?: return
                if (_uiLanguage.value != tag) {
                    HudPrefs.setUiLanguage(this, tag)
                    _uiLanguage.value = tag
                }
            }
            HudCommandKinds.DARK_VOICE_ENABLED -> {
                if (command.value != "on" && command.value != "off") return
                val enabled = command.value == "on"
                HudPrefs.setDarkVoiceEnabled(this, enabled)
                if (!enabled && !spokenDark.value && !darkTools) setManualDark(false)
            }
            HudCommandKinds.WAKE_ON_STREAM -> {
                HudPrefs.setWakeOnStream(this, command.value != "off")
                log("wake on stream ${command.value}")
            }
            else -> {
                val scene = RokidScenes.forCommand(command.kind)
                if (scene == null) log("command ignored: ${command.kind}") else RokidSceneSender.send(this, scene, log)
            }
        }
    }

    private fun reconnectRing() {
        if (deferRingControl()) return
        if (RingAccessibilityRecovery.isEnabled(this)) {
            RingCommands.send(this, RingCommands.RECONNECT)
            return
        }
        log("ring bridge off: pairing from the HUD process")
        (fallbackRing ?: R08BleController(this, log).also { fallbackRing = it }).restart()
    }

    private fun forgetRing(requestId: String) {
        if (deferRingControl()) {
            publishRingStatus(forget = HudRingForgetResult(requestId, false))
            return
        }
        if (RingAccessibilityRecovery.isEnabled(this)) {
            RingCommands.send(this, RingCommands.FORGET, forgetId = requestId)
        } else {
            (fallbackRing ?: R08BleController(this, log)).forgetBondedRing { forgotten ->
                publishRingStatus(forget = HudRingForgetResult(requestId, forgotten))
            }
        }
    }

    /** Switches the bridge on where JSOS may (ADB grant), otherwise opens Android's accessibility settings. */
    private fun setUpRing() {
        if (deferRingControl()) return
        val result = RingAccessibilityRecovery.ensureEnabled(this)
        log("ring setup: $result")
        if (result == RingAccessibilityRecovery.Result.ENABLED ||
            result == RingAccessibilityRecovery.Result.ALREADY_ENABLED
        ) {
            return
        }
        runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { log("ring setup: accessibility settings unavailable (${it.javaClass.simpleName})") }
    }

    private fun ringOwner(): RingOwner = ringOwnership?.owner ?: currentRingOwner(this)

    private fun publishRingStatus(reported: String = ringStatus, forget: HudRingForgetResult? = null) {
        ringStatus =
            when (ringOwner()) {
                RingOwner.REGULAR -> ringInputStatus(this)
                RingOwner.UNKNOWN -> RingStatus.OFF
                RingOwner.V2 -> if (R08BleController.pairingPaused(this)) "" else reported
            }
        link.sendStatus(HudStatusBody(ring = ringStatus, ringForget = forget))
    }

    private fun refreshRegularRingStatus() {
        if (ringOwner() == RingOwner.REGULAR) publishRingStatus()
    }

    private fun deferRingControl(): Boolean {
        ringOwnership?.refresh(force = true)
        val owner = ringOwner()
        if (RingOwnershipPolicy.mayControlRing(owner)) return false
        fallbackRing?.stop()
        fallbackRing = null
        showRingOwner(this, owner)
        publishRingStatus()
        return true
    }

    override fun onTerminate() {
        ringOwnership?.stop()
        ringOwnership = null
        runCatching {
            getSystemService(InputManager::class.java)?.unregisterInputDeviceListener(ringInputListener)
        }
        fallbackRing?.stop()
        fallbackRing = null
        super.onTerminate()
    }

    companion object {
        const val TAG = "JsosHud"
        private const val REPLY_LABEL_CHARS = 48
        private const val REPLY_WAKE_LIFETIME_MS = 3_000L
    }
}

/** A remote requester needs the actual result even when a preference prevented the change. */
internal fun manualDisplayReport(current: Boolean, requested: Boolean, allowed: Boolean, reportCurrent: Boolean): Boolean? =
    if (allowed && current != requested) requested else current.takeIf { reportCurrent }
