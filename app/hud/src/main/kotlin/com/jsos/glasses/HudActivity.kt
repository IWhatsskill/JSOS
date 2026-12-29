package com.jsos.glasses

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudDocumentJson
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudPatchJson
import com.jsos.core.hud.document.HudPrediction
import com.jsos.core.hud.document.HudValidation
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.hud.document.card
import com.jsos.core.hud.document.handoffPanel
import com.jsos.core.hud.document.isVoicePinnableChat
import com.jsos.core.hud.document.offersDirectChatPhoto
import com.jsos.core.hud.document.validate
import com.jsos.core.protocol.Gesture
import com.jsos.core.protocol.GestureRecognizer
import com.jsos.core.protocol.HudChatPinCommand
import com.jsos.core.protocol.HudCommandBody
import com.jsos.core.protocol.HudCommandKinds
import com.jsos.core.protocol.HudInputKinds
import com.jsos.core.protocol.HudInputSources
import com.jsos.core.protocol.HudPhotoTarget
import com.jsos.core.protocol.LinkState
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.HudPromptTarget
import com.jsos.core.protocol.SurfaceTypes
import com.jsos.core.protocol.RingTapAction
import com.jsos.design.hud.render.offersChatPin
import com.jsos.design.hud.render.ChatHeightMode
import com.jsos.design.hud.render.HudConversationScroll
import com.jsos.design.hud.render.HudDocumentScreen
import com.jsos.design.hud.render.HudPromptScroll
import com.jsos.design.hud.render.LocalHudPromptScroll
import com.jsos.design.localization.ProvideUiLanguage
import com.jsos.design.localization.UiResources
import com.jsos.glasses.ring.RingActionSettings
import com.jsos.glasses.ring.RingCommands
import com.jsos.glasses.ring.RokidAssistClient
import com.jsos.transport.rokid.hud.DocumentGate
import com.jsos.transport.rokid.hud.HudLink
import com.jsos.transport.rokid.hud.RingGesture
import com.jsos.transport.rokid.hud.RingTaps
import com.jsos.transport.rokid.hud.lostAfter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * HUD activity: the glasses render whatever Core sends. Until the first document arrives the
 * screen shows the state of the link itself. The link belongs to [HudApplication] and outlives
 * the activity; this screen only renders its documents.
 */
class HudActivity : ComponentActivity() {
    private val log: (String) -> Unit = { Log.i(HudApplication.TAG, it) }
    private val hudApp: HudApplication get() = application as HudApplication
    private val link: HudLink get() = hudApp.link
    private val camera: HudCameraController get() = hudApp.camera
    private var document by mutableStateOf<HudDocument?>(null)
    private val promptScroll = HudPromptScroll()
    private var battery by mutableStateOf(GlassesBattery())
    private var woke by mutableStateOf(false)
    private var wakeLabel by mutableStateOf<String?>(null)
    private var ringSleeping by mutableStateOf(false)
    private val darkMenu by lazy { DarkCarousel(lifecycleScope) }
    private var navigationSleeping by mutableStateOf(false)
    private val navigationIdle by lazy {
        HudNavigationIdle(
            lifecycleScope,
            timeoutMs = { Settings.System.getLong(contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 10_000L) },
            present = { navigationSleeping = it },
        )
    }
    private var visualResumed by mutableStateOf(false)
    private var wokeTimer: Job? = null
    private val pinState by lazy { ViewModelProvider(this)[HudChatPinState::class.java] }
    private val chatPinned: Boolean get() = pinState.pinned
    private var pinSelection: Long? = null
    private var displayedPinTarget: HudDocument? = null
    private var displayedVoicePinTarget: HudDocument? = null
    private val heightEditor by lazy {
        ChatHeightEditor(HudPrefs.chatPanelSize(this)) { HudPrefs.setChatPanelSize(this, it) }
    }
    private var displayedHeightTarget: ChatHeightTarget? = null
    private var ringHeightTarget: ChatHeightTarget? = null
    private var ringHeightMode = ChatHeightMode.CHAT

    private fun updateChatPin(pinned: Boolean) {
        if (chatPinned == pinned) return
        pinState.pinned = pinned
        keepScreenOn(document?.isLive() == true)
        log(if (pinned) "chat pinned on display" else "chat pin released")
    }

    private val power by lazy { getSystemService(PowerManager::class.java) }
    private var permissionResult: ((Boolean) -> Unit)? = null
    private val cameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val result = permissionResult
            permissionResult = null
            result?.invoke(granted)
        }
    private val cameraOwner =
        object : HudCameraController.Owner {
            override fun isInteractive(): Boolean = power.isInteractive && !closing

            override fun hasCameraPermission(): Boolean =
                ContextCompat.checkSelfPermission(
                    this@HudActivity,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED

            override fun requestCameraPermission(result: (Boolean) -> Unit): Boolean {
                if (permissionResult != null) return false
                permissionResult = result
                return runCatching { cameraPermission.launch(Manifest.permission.CAMERA) }
                    .onFailure { permissionResult = null }
                    .isSuccess
            }
        }
    private val deviceEvents =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        heightEditor.cancel()
                        updateChatPin(false)
                        camera.screenOff(cameraOwner)
                    }
                    Intent.ACTION_BATTERY_CHANGED -> updateBattery(intent)
                }
            }
        }

    private fun updateBattery(change: Intent? = null) {
        val report = change ?: ContextCompat.registerReceiver(
            this, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val meter = getSystemService(BatteryManager::class.java)
        battery = glassesBattery(
            level = report?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1,
            scale = report?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1,
            status = report?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
                ?: BatteryManager.BATTERY_STATUS_UNKNOWN,
            plugged = report?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1),
            property = { meter?.getIntProperty(it) },
        )
    }

    /** 2.x WAKE: the strip says why the display lit up, for a moment. */
    private fun showWoke(label: String? = null) {
        if (label != null) wakeLabel = label
        woke = true
        wokeTimer?.cancel()
        wokeTimer =
            lifecycleScope.launch {
                delay(WOKE_MS)
                woke = false
                wakeLabel = null
            }
    }

    private val wake by lazy { HudWake(this, log) }
    private var ringAssist: RokidAssistClient? = null
    private val gate = DocumentGate()
    private val launcherDpad = LauncherDpad()
    private data class RenderedAppNotice(
        val slot: HudAppNoticeSlot,
        val id: String,
        val windowId: Long,
        val owner: String,
        val peer: String,
    )

    private var renderedPrompt: HudPromptTarget? = null
    private var touchPrompt: HudPromptTarget? = null
    private var ringPrompt: HudPromptTarget? = null
    private var ringWindow: HudRingWindow? = null
    private var renderedAppNotice: RenderedAppNotice? = null
    private var ringAppNotice: RenderedAppNotice? = null
    private var displayedChatPhoto: HudPhotoTarget? = null
    private var ringChatPhoto: HudPhotoTarget? = null
    private val touch = GestureRecognizer(lifecycleScope, { touchPrompt = renderedPrompt }) {
        report(it, HudInputSources.TOUCHPAD, touchPrompt)
    }
    private val chatLaunch = HudChatLaunch()
    private val recovery by lazy {
        HudDocumentRecovery(lifecycleScope) {
            chatLaunch.input?.let(::sendChatLaunch)
            link.sendInput(HudInputKinds.SYNC, HudInputSources.HUD)
        }
    }
    private var closing = false
    private var keyWindowCallback: Window.Callback? = null
    private var previousKeyWindowCallback: Window.Callback? = null
    private val ring by lazy {
        RingTaps(lifecycleScope, windowMs = RING_TAP_WINDOW_MS, onSequenceStart = {
            ringPrompt = renderedPrompt
            ringWindow = visibleRingWindow()
            ringAppNotice?.slot?.cancelGesture()
            ringAppNotice = renderedAppNotice?.also { it.slot.beginGesture(it.id) }
            ringChatPhoto = displayedChatPhoto
            ringHeightTarget = displayedHeightTarget
            ringHeightMode = heightEditor.mode
        }, onGesture = ::onRing)
    }

    /** The last document from Core; the screen shows it with the wearer's unanswered inputs guessed on top. */
    private var base: HudDocument? = null
    private var baseOwner: String? = null

    /** The menu as Core last sent it, to open it again without waiting. */
    private var menuSeen: MenuBar? = null
    private var inputs = 0L
    private val unanswered = ArrayDeque<Unanswered>()

    private class Unanswered(
        val n: Long,
        val kind: String,
        val at: Long,
    )

    /**
     * The glasses report what the wearer did; Core decides what it means. Where the document
     * itself tells what a swipe or a double tap does, the screen shows it at once (JSOS 2.x moved
     * the focus on the glasses) and Core's answer confirms it.
     */
    private fun report(
        gesture: Gesture,
        source: String,
        expectedPrompt: HudPromptTarget? = renderedPrompt,
        expectedAppNotice: RenderedAppNotice? = null,
        expectedChatPhoto: HudPhotoTarget? = null,
    ) {
        if (closing) return
        val kind = gesture.toInputKind(source)
        if (hudApp.manualDark.value) {
            if (hudApp.darkTools && !camera.presentation.value.active) {
                when (gesture) {
                    Gesture.SWIPE_FORWARD, Gesture.SWIPE_BACKWARD -> {
                        darkMenu.swipe(gesture == Gesture.SWIPE_FORWARD)
                        return
                    }
                    Gesture.TAP -> {
                        val controls = hudApp.darkControls.value.takeIf { link.state.value is LinkState.Ready }
                        darkMenu.tap(controls) { hudApp.setManualDark(false) }?.let {
                            link.sendInput(HudInputKinds.DARK_CHOICE, HudInputSources.HUD, darkChoice = it)
                        }
                        return
                    }
                    else -> darkMenu.close()
                }
            }
            if (kind == HudInputKinds.VOICE || (source == HudInputSources.RING && kind == HudInputKinds.BACK)) {
                val sent = link.sendInput(HudInputKinds.DARK_VOICE, source)
                log("hud dark voice sent=$sent")
            }
            return
        }
        if (revealHud()) {
            keepScreenOn(document?.isLive() == true)
            return
        }
        if (navigationIdle.onInput()) return
        val shown = document ?: LinkStatusDocument.build(link.state.value, BuildConfig.VERSION_NAME)
        val scopedList = shown.card ?: shown.handoffPanel
        if (scopedList != null && (link.state.value as? LinkState.Ready)?.peer?.scopedPromptInput == false) {
            Toast.makeText(this, uiText(R.string.hud_local_update_core), Toast.LENGTH_SHORT).show()
            return
        }
        if (expectedPrompt != renderedPrompt || (scopedList != null && expectedPrompt == null)) return
        if (expectedPrompt != null && expectedPrompt != shown.promptTarget(link.state.value as? LinkState.Ready)) return
        val ready = link.state.value as? LinkState.Ready
        if (source == HudInputSources.RING && expectedAppNotice != null) {
            val action = when (gesture) {
                Gesture.TAP -> HudInputKinds.APP_NOTICE_OPEN
                Gesture.SWIPE_BACKWARD -> HudInputKinds.APP_NOTICE_DISMISS
                else -> null
            }
            if (action != null) {
                handleAppNotice(expectedAppNotice, shown, ready, action)
                return
            }
        }
        if (gesture == Gesture.TAP && source == HudInputSources.RING && expectedChatPhoto != null) {
            sendDirectChatPhoto(expectedChatPhoto)
            return
        }
        val currentHeight = shown.chatHeightTarget(ready?.peer?.session?.takeIf { it == baseOwner })
        if (source == HudInputSources.RING) {
            // A delayed tap must not pin another chat or a reopened one after its editor closed.
            if (ringHeightMode != ChatHeightMode.CHAT &&
                (currentHeight == null || ringHeightTarget != currentHeight || ringHeightMode != heightEditor.mode)) return
            if (visualResumed && !camera.presentation.value.active && currentHeight != null &&
                displayedHeightTarget == currentHeight) {
                heightEditor.show(currentHeight)
                if (heightEditor.ring(gesture, ringHeightTarget, conversation.atEnd)) {
                    wake.nudge()
                    return
                }
            }
        } else heightEditor.cancel()
        val visible = displayedPinTarget
        if (gesture == Gesture.TAP && visible != null) {
            if (!HudChatPinMenu.sameTapTarget(visible, shown)) return
            if (visible.offersChatPin()) {
                if (!visualResumed || link.state.value !is LinkState.Ready || camera.presentation.value.active) return
                val scroll = conversation
                if (source == HudInputSources.RING && shown.view.directPhotoOnTap && shown.view.chatTools != null) {
                    if (scroll.historyOpen) scroll.followOnOpen()
                    conversationScope?.launch { scroll.toEnd() }
                } else if (scroll.atEnd) updateChatPin(!chatPinned)
                else conversationScope?.launch { scroll.toEnd() }
                wake.nudge()
                return
            }
        }
        if (HudExitMenu.activatedBy(gesture, shown)) {
            closeHud(source)
            return
        }
        val pinTap = gesture == Gesture.TAP && HudChatPinMenu.isSelected(shown)
        if (pinTap) {
            if (visible == null || !HudChatPinMenu.isSelected(visible)) return
            if (pinSelection != null || (!chatPinned && (link.state.value !is LinkState.Ready || !visualResumed))) return
            updateChatPin(!chatPinned)
        }
        val readPrompt = scopedList != null && when (kind) {
            HudInputKinds.NEWER -> promptScroll.move(forward = true)
            HudInputKinds.OLDER -> promptScroll.move(forward = false)
            else -> false
        }
        if (readPrompt || scrollHere(kind)) {
            log("$source $gesture scrolled here")
            wake.nudge()
            return
        }
        val n = ++inputs
        val sent = link.sendInput(kind, source, n, expectedPrompt)
        log("$source $gesture${if (sent) "" else " (not sent, link down)"}")
        wake.nudge()
        if (!sent || base == null) {
            if (pinTap) updateChatPin(false)
            return
        }
        if (pinTap) pinSelection = n
        unanswered.addLast(Unanswered(n, kind, SystemClock.uptimeMillis()))
        showGuess()
    }

    private fun revealHud(): Boolean {
        if (!camera.reveal() && !ringSleeping) return false
        ringSleeping = false
        wake.nudge()
        return true
    }

    /** Leaving the surface never depends on a phone round trip or stops the separate ring service. */
    private fun closeHud(source: String? = null) {
        if (closing) return
        closing = true
        heightEditor.show(null)
        updateChatPin(false)
        camera.detach(cameraOwner)
        touch.cancel()
        ring.cancel()
        voiceHold?.cancel()
        voiceHold = null
        wokeTimer?.cancel()
        keepScreenOn(false)
        if (source != null) {
            val sent = link.sendInput(HudInputKinds.EXIT, source)
            log("hud exit selected from $source, core queued=$sent")
        }
        runCatching {
            startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { log("launcher unavailable while closing (" + it.javaClass.simpleName + ")") }
        finishAffinity()
    }

    /** Core's document with every unanswered input guessed on top, as far as the document tells. */
    private fun showGuess() {
        val now = SystemClock.uptimeMillis()
        while (unanswered.isNotEmpty() && now - unanswered.first().at > GUESS_LIFETIME_MS) unanswered.removeFirst()
        var shown = base ?: return
        for (input in unanswered) {
            shown =
                when (input.kind) {
                    HudInputKinds.OLDER -> HudPrediction.swipe(shown, -1, menuSeen)
                    HudInputKinds.NEWER -> HudPrediction.swipe(shown, 1, menuSeen)
                    HudInputKinds.MENU -> HudPrediction.toggle(shown, menuSeen)
                    HudInputKinds.BACK -> HudPrediction.back(shown)
                    else -> null
                } ?: break
        }
        document = shown
        clearStaleRingSequence()
    }

    /**
     * The ring inside JSOS, read as JSOS 2.x reads it: taps are counted first, so a double tap is
     * never also a tap (which would run a menu box before going back); three and four taps run the
     * actions Core chose, as outside JSOS.
     */
    private fun handleAppNotice(
        target: RenderedAppNotice,
        shown: HudDocument,
        ready: LinkState.Ready?,
        action: String,
    ) {
        if (target.slot !== renderedAppNotice?.slot || target.windowId != shown.view.windowId ||
            ready?.peer?.session != target.owner || link.localSession != target.peer ||
            !showsActionableAppNotice(shown) || !power.isInteractive || !visualResumed ||
            camera.presentation.value.active || heightEditor.mode != ChatHeightMode.CHAT ||
            !target.slot.canFinish(target.id)
        ) return
        if (link.sendInput(action, HudInputSources.RING, noticeId = target.id)) {
            target.slot.consume(target.id, slideAway = action == HudInputKinds.APP_NOTICE_DISMISS)
            wake.nudge()
        }
    }

    private fun showsActionableAppNotice(document: HudDocument): Boolean =
        document.view.windowId > 0L && document.view.noticeApp == null &&
            document.card == null && HudPrediction.inConversation(document)

    private fun visibleRingWindow(): HudRingWindow {
        val ready = link.state.value as? LinkState.Ready
        return document.ringWindow(ready?.peer?.session, link.localSession)
    }

    private fun clearStaleRingSequence() {
        val started = ringWindow ?: return
        if (started != visibleRingWindow()) {
            ring.cancel()
            ringAppNotice?.slot?.cancelGesture()
            ringAppNotice = null
            ringWindow = null
        }
    }

    private fun onRing(gesture: RingGesture) {
        try {
            finishRing(gesture)
        } finally {
            ringAppNotice?.slot?.cancelGesture()
            ringAppNotice = null
        }
    }

    private fun finishRing(gesture: RingGesture) {
        if (closing || !visualResumed || ringWindow != visibleRingWindow()) return
        when (gesture) {
            RingGesture.SWIPE_FORWARD -> report(Gesture.SWIPE_FORWARD, HudInputSources.RING, ringPrompt)
            RingGesture.SWIPE_BACKWARD -> report(Gesture.SWIPE_BACKWARD, HudInputSources.RING, ringPrompt, ringAppNotice)
            RingGesture.TAP -> report(Gesture.TAP, HudInputSources.RING, ringPrompt, ringAppNotice, ringChatPhoto)
            RingGesture.DOUBLE_TAP -> report(Gesture.DOUBLE_TAP, HudInputSources.RING, ringPrompt)
            RingGesture.TAP_SWIPE_FORWARD -> enterRingSleep()
            RingGesture.TAP_SWIPE_BACKWARD -> {
                heightEditor.cancel()
                if (!hudApp.manualDark.value && !RingActionSettings.execute(this, RingTapAction.ROKID_AI, log)) {
                    log("ring combo Rokid AI failed")
                }
            }
            RingGesture.TRIPLE_TAP -> runTapAction(RingActionSettings.triple(this), 3)
            RingGesture.QUADRUPLE_TAP -> runTapAction(RingActionSettings.quadruple(this), 4)
        }
    }

    private fun enterRingSleep() {
        heightEditor.cancel()
        if (hudApp.darkTools || hudApp.spokenDark.value || HudPrefs.darkVoiceEnabled(this)) {
            ringSleeping = false
            hudApp.setManualDark(!hudApp.manualDark.value)
        } else {
            if (document?.card != null) return
            // Blank the HUD without pausing the activity or stopping an active camera session.
            link.sendInput(HudInputKinds.HUD_HIDDEN, HudInputSources.HUD)
            ringSleeping = true
            updateChatPin(false)
            log("hud ring sleep; camera active=${camera.presentation.value.active}")
        }
        wokeTimer?.cancel()
        woke = false
        wakeLabel = null
        keepScreenOn(document?.isLive() == true)
    }

    private fun runTapAction(
        action: RingTapAction,
        taps: Int,
    ) {
        heightEditor.cancel()
        val manuallyDark = hudApp.manualDark.value
        if (manuallyDark) {
            if (action != RingTapAction.EXTENSION) return
        } else if (revealHud() && action != RingTapAction.EXTENSION) {
            return
        }
        val assistant =
            if (action == RingTapAction.ROKID_AI) {
                ringAssist ?: RokidAssistClient(this, log).also { ringAssist = it }
            } else {
                null
            }
        if (!RingActionSettings.execute(this, action, log, nativeAssist = assistant)) {
            log("ring action ${action.id} after $taps taps failed")
        }
        if (!manuallyDark) wake.nudge()
    }

    /**
     * The temple touchpad arrives as touch or as hover events, depending on how the glasses are
     * worn (JSOS 2.x saw both), so both are normalised here.
     */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_MOUSE) && super.dispatchTouchEvent(event)) return true
        feedTouch(event.action, event)
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val action =
            when (event.action) {
                MotionEvent.ACTION_HOVER_ENTER -> MotionEvent.ACTION_DOWN
                MotionEvent.ACTION_HOVER_MOVE -> MotionEvent.ACTION_MOVE
                MotionEvent.ACTION_HOVER_EXIT -> MotionEvent.ACTION_UP
                else -> return super.dispatchGenericMotionEvent(event)
            }
        feedTouch(action, event)
        return true
    }

    private fun sendDirectChatPhoto(target: HudPhotoTarget) {
        val shown = document ?: return
        val ready = link.state.value as? LinkState.Ready ?: return
        if (closing || !visualResumed || !power.isInteractive || hudApp.manualDark.value || ringSleeping ||
            camera.presentation.value.active || displayedChatPhoto != target || renderedPrompt != null ||
            ready.peer.session != target.coreSession || baseOwner != target.coreSession ||
            shown.view.windowId != target.windowId || !shown.offersDirectChatPhoto() ||
            heightEditor.mode != ChatHeightMode.CHAT || conversation.historyOpen
        ) return
        val sent = link.sendInput(HudInputKinds.PHOTO_ANALYSIS, HudInputSources.RING, ++inputs, photoTarget = target)
        log("hud direct photo sent=$sent")
        if (sent) wake.nudge()
    }

    private fun feedTouch(
        action: Int,
        event: MotionEvent,
    ) {
        when (action) {
            MotionEvent.ACTION_DOWN -> touch.down(
                event.x, event.y, event.eventTime,
                rightAdvances = document?.let(HudPrediction::menuOf)?.launcher == true,
            )
            MotionEvent.ACTION_UP -> touch.up(event.x, event.y, event.eventTime)
            MotionEvent.ACTION_CANCEL -> touch.cancel()
        }
    }

    /** Window.Callback is the public pre-view input boundary, including native ring media keys. */
    private fun installKeyDispatcher() {
        val previous = window.callback ?: return
        if (previous === keyWindowCallback) return
        previousKeyWindowCallback = previous
        val callback =
            object : Window.Callback by previous {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    if (closing) return true
                    if (HudKeyDispatch.handles(event.keyCode)) {
                        log(
                            "dispatch " + KeyEvent.keyCodeToString(event.keyCode) +
                                " action=" + event.action + " repeat=" + event.repeatCount + " source=" + event.source,
                        )
                    }
                    return HudKeyDispatch.dispatch(
                        keyCode = event.keyCode,
                        action = event.action,
                        repeatCount = event.repeatCount,
                        onFirstDown = { onKeyDown(event.keyCode, event) },
                        fallback = { previous.dispatchKeyEvent(event) },
                    )
                }
            }
        keyWindowCallback = callback
        window.callback = callback
        log("hud key dispatcher installed")
    }

    private fun localBack(eventTime: Long) {
        if (eventTime - templeKeyAt <= BACK_AFTER_TEMPLE_MS) {
            log("hud back protected after temple key")
            return
        }
        report(Gesture.DOUBLE_TAP, HudInputSources.KEY)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (closing) return true
        // How long the key took to get here (the ring bridge sees every key first).
        if (event.repeatCount == 0) {
            log(
                "key ${KeyEvent.keyCodeToString(
                    keyCode,
                )} ($keyCode) +${SystemClock.uptimeMillis() - event.eventTime} ms",
            )
        }
        if (event.repeatCount == 0) {
            clearStaleRingSequence()
            if (ring.onKeyDown(keyCode, event.eventTime)) return true
        }
        cancelVoiceHold(keyCode)
        if (document?.let(HudPrediction::menuOf)?.launcher == true &&
            launcherDpad.handle(keyCode, event.repeatCount, event.eventTime) { report(it, HudInputSources.KEY) }
        ) return true
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> report(Gesture.SWIPE_FORWARD, HudInputSources.KEY).let { true }
            KeyEvent.KEYCODE_DPAD_DOWN -> report(Gesture.SWIPE_BACKWARD, HudInputSources.KEY).let { true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER ->
                report(Gesture.TAP, HudInputSources.KEY).let { true }
            // The glasses' back gesture leaves the HUD locally; ring media keys were handled above.
            // The BACK right after the temple key is not the wearer's (E5), so keep its guard.
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                if (event.repeatCount == 0) localBack(event.eventTime)
                true
            }
            // The Rokid hardware key arrives as a notification key. A short press belongs to
            // Rokid's own assistant; only a hold is ours, and during that hold the glasses' AI
            // start is blocked (JSOS 2.x: 1.3 s, ACTION_AI_START aborted).
            KeyEvent.KEYCODE_NOTIFICATION -> {
                if (event.repeatCount == 0) armVoiceHold()
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    /** A document from Core, whole or patched: it replaces the last one, the guesses go on top. */
    private fun show(incoming: HudDocument): Boolean {
        if (closing) return false
        if (!gate.accept(incoming.revision)) {
            log("document r${incoming.revision} dropped as a late frame")
            return false
        }
        pinSelection?.let { if (incoming.input >= it || !HudChatPinMenu.isSelected(incoming)) pinSelection = null }
        if (HudPrediction.menuOf(incoming)?.launcher == true && base?.let(HudPrediction::menuOf)?.launcher != true) {
            chatConversation.followOnOpen()
        }
        val owner = (link.state.value as? LinkState.Ready)?.peer?.session ?: return false
        val previous = base
        // Approvals temporarily take the whole field. A changed chat opens on its own newest reply.
        if (incoming.card == null && previous != null) {
            val sameChat = owner == baseOwner && incoming.view.windowId == previous.view.windowId
            if (sameChat && (previous.view.historyDepth > 0 || incoming.view.historyDepth > 0)) {
                chatConversation.changeHistoryPage(previous.view.historyDepth, incoming.view.historyDepth)
            } else if (previous.view.historyDepth > 0 || (previous.view.focusLatestReply &&
                (!incoming.view.focusLatestReply || !sameChat))) {
                chatConversation.followOnOpen()
            }
        }
        if (incoming.view.noticeApp != null && (owner != baseOwner || incoming.view.noticeApp != base?.view?.noticeApp)) {
            noticeConversation = HudConversationScroll()
        }
        if (displayedHeightTarget != incoming.chatHeightTarget(owner)) heightEditor.show(null)
        val newCard = hudApp.promptWake.accept(owner, incoming.view.windowId.takeIf { incoming.card != null }, hudApp.manualDark.value)
        baseOwner = owner
        base = incoming
        if (HudPrediction.menuOf(incoming)?.launcher != true) launcherDpad.reset()
        if (incoming.windowKey == "home") updateChatPin(false)
        if (incoming.view.menuStyle != document?.view?.menuStyle) menuSeen = null
        HudPrediction.menuOf(incoming)?.takeUnless { it.launcher }?.let { menuSeen = it }
        unanswered.removeAll { it.n <= incoming.input }
        showGuess()
        keepScreenOn(incoming.isLive())
        // Reply notifications come from the live gateway event. Rendering snapshots (including
        // weather, route, history and recovery) has no power side effect.
        if (newCard && !hudApp.quiet.value) {
            ringSleeping = false
            camera.reveal()
            val wasDark = !power.isInteractive
            wake.nudge()
            if (wasDark) showWoke()
        }
        log("document r${incoming.revision} rendered")
        return true
    }

    private fun HudDocument.promptTarget(ready: LinkState.Ready?): HudPromptTarget? {
        val panel = card ?: handoffPanel ?: return null
        val peer = ready?.peer ?: return null
        if (!peer.scopedPromptInput || peer.session.isBlank() || peer.session != baseOwner || view.windowId <= 0) return null
        return HudPromptTarget(peer.session, view.windowId, panel.rows.indexOfFirst { it.selected })
    }

    /** The temporary view never scrolls or resizes the underlying chat. */
    private var chatConversation by mutableStateOf(HudConversationScroll())
    private var noticeConversation = HudConversationScroll()
    private val conversation: HudConversationScroll
        get() = if (document?.view?.noticeApp != null) noticeConversation else chatConversation
    private var conversationScope: CoroutineScope? = null

    /**
     * In the conversation the glasses scroll themselves, as 2.x did; only at its ends does a
     * swipe go on to Core (older history at the top, the input row or the menu below the end).
     */
    private fun scrollHere(kind: String): Boolean {
        val shown = document ?: return false
        if (shown.view.voiceOnly || !HudPrediction.inConversation(shown)) return false
        val scope = conversationScope ?: return false
        val scroll = conversation
        when (kind) {
            HudInputKinds.OLDER -> {
                if (scroll.atTop) {
                    if (shown.view.focusLatestReply) scroll.openHistory()
                    return false
                }
                scope.launch { scroll.older() }
            }
            HudInputKinds.NEWER -> {
                if (scroll.atEnd) {
                    if (shown.view.historyDepth > 0) return false
                    if (!shown.view.focusLatestReply || !scroll.historyOpen) return false
                    scroll.followOnOpen()
                    scope.launch { scroll.toEnd() }
                } else scope.launch { scroll.newer() }
            }
            HudInputKinds.NEWEST -> {
                if (shown.view.historyDepth > 0) return false
                if (shown.view.focusLatestReply && scroll.historyOpen) scroll.followOnOpen()
                scope.launch { scroll.toEnd() }
            }
            else -> return false
        }
        return true
    }

    private var voiceHold: Job? = null

    /** When the temple key went down last; the glasses follow it with a BACK of their own. */
    private var templeKeyAt = 0L

    /**
     * The Rokid assistant starts on a short press of the temple key. Where the key reaches this
     * app at all - the direct link - JSOS takes it only when it is held, and blocks the glasses'
     * own AI start for that window, as JSOS 2.x does. Over Hi Rokid the key never arrives here;
     * there the touchpad hold starts the call and the temple key stays Rokid's.
     */
    private fun armVoiceHold() {
        templeKeyAt = SystemClock.uptimeMillis()
        // Should Rokid's assistant open anyway, the ring bridge closes it once (JSOS 2.x safety net).
        RingCommands.send(this, RingCommands.SUPPRESS_NATIVE_AI_ONCE)
        voiceHold?.cancel()
        val expected = renderedPrompt
        voiceHold =
            lifecycleScope.launch {
                delay(VOICE_HOLD_MS)
                voiceHold = null
                RingCommands.send(this@HudActivity, RingCommands.SUPPRESS_NATIVE_AI_ONCE)
                log("hardware hold -> JSOS voice")
                report(Gesture.LONG_PRESS, HudInputSources.KEY, expected)
            }
    }

    private fun cancelVoiceHold(keyCode: Int) {
        if (keyCode == KeyEvent.KEYCODE_NOTIFICATION) return
        if (keyCode !in NAVIGATION_KEYS) return
        voiceHold?.cancel()
        voiceHold = null
    }

    /** Blocks the glasses' own assistant while the wearer is holding the key for JSOS. */
    private val aiStartBlocker =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                if (intent?.action != ACTION_ROKID_AI_START) return
                if (voiceHold?.isActive != true) return
                if (!isOrderedBroadcast) {
                    log("Rokid AI start was not ordered; cannot block it")
                    return
                }
                abortBroadcast()
                log("blocked the Rokid assistant for this hold")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.isLauncherEntry() && !hudApp.replyOwnsLaunch()) chatLaunch.request()
        ContextCompat.registerReceiver(
            this,
            deviceEvents,
            IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_BATTERY_CHANGED) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        lifecycleScope.launch {
            camera.presentation.collect {
                keepScreenOn(document?.isLive() == true)
            }
        }
        lifecycleScope.launch {
            var wasDark = hudApp.manualDark.value
            hudApp.manualDark.collect { dark ->
                darkMenu.close()
                if (dark) {
                    heightEditor.cancel()
                    updateChatPin(false)
                }
                keepScreenOn(document?.isLive() == true)
                if (wasDark && !dark && !closing) {
                    ringSleeping = false
                    camera.reveal()
                    wake.nudge()
                }
                wasDark = dark
            }
        }
        installKeyDispatcher()
        onBackPressedDispatcher.addCallback(this) {
            log("hud system back callback")
            localBack(SystemClock.uptimeMillis())
        }
        // A reconnected Core numbers its documents from one again; follow its session.
        lifecycleScope.launch {
            link.state.collect { state ->
                darkMenu.close()
                val session = (state as? LinkState.Ready)?.peer?.session
                if (session != displayedHeightTarget?.peer) heightEditor.show(null)
                if (session != null) gate.onPeer(session)
                chatLaunch.onLink(session, link.localSession)
                recovery.onPeer(session)
            }
        }
        // After a longer drop Core's last picture must not look live: show the link state instead.
        // Core sends the picture again when the link is back.
        lifecycleScope.launch {
            link.state.lostAfter().collect { lost ->
                if (!lost || document == null) return@collect
                updateChatPin(false)
                pinSelection = null
                document = null
                base = null
                unanswered.clear()
                keepScreenOn(false)
                if (!hudApp.quiet.value && !hudApp.manualDark.value) wake.nudge()
                log("phone link lost, link state updated")
            }
        }
        lifecycleScope.launch {
            link.displayUpdates.collect { frame ->
                val owner = (link.state.value as? LinkState.Ready)?.peer?.session ?: return@collect
                gate.onPeer(owner)
                chatLaunch.onLink(owner, link.localSession)
                recovery.onPeer(owner)
                if (frame.type == SurfaceTypes.HUD_DOCUMENT) {
                    val full = runCatching { HudDocumentJson.decode(frame.body.toString()) }.getOrNull()
                    if (full == null || full.validate() != HudValidation.Valid) recovery.requestWhole()
                    else if (recovery.canAccept(owner, full.revision)) receiveWhole(owner, full)
                    return@collect
                }
                val patch = runCatching { HudPatchJson.decode(frame.body.toString()) }.getOrNull()
                if (recovery.waiting) return@collect
                if (patch != null && baseOwner == owner && patch.revision <= (base?.revision ?: 0L)) return@collect
                val next = patch?.let { change -> base?.let(change::applyTo) }?.takeIf { it.validate() == HudValidation.Valid }
                if (next == null) recovery.requestWhole(patch?.revision ?: 0L) else show(next)
            }
        }
        // 2.x exit: the wearer confirmed in the menu, Core says so, JSOS closes on the glasses.
        lifecycleScope.launch {
            link.commands.collect { envelope ->
                val command =
                    runCatching {
                        ProtocolJson.codec.decodeFromJsonElement(HudCommandBody.serializer(), envelope.body)
                    }.getOrNull() ?: return@collect
                when (command.kind) {
                    HudCommandKinds.EXIT -> {
                        log("exit confirmed, closing")
                        closeHud()
                    }
                    HudCommandKinds.VOICE_DARK_SET -> {
                        val ready = link.state.value as? LinkState.Ready ?: return@collect
                        val dark = HudCommandKinds.voiceDisplayTarget(
                            command.value, ready.peer.session, link.localSession,
                        ) ?: return@collect
                        if (dark && (!visualResumed || closing || !power.isInteractive)) {
                            hudApp.setSpokenDark(false)
                            return@collect
                        }
                        if (!dark) {
                            ringSleeping = false
                            navigationIdle.onInput()
                            wake.nudge()
                        }
                        hudApp.setSpokenDark(dark)
                    }
                    HudCommandKinds.OPEN_APP -> openLauncherApp(command.value)
                    HudCommandKinds.CHAT_PIN_SET -> command.chatPin?.let(::setVisibleChatPin)
                    HudCommandKinds.BRIGHTNESS_STEP -> {
                        val step = command.value.toIntOrNull() ?: return@collect
                        if (step != 1 && step != -1) return@collect
                        val level = HudBrightness.adjust(this@HudActivity, window, step)
                        if (visualResumed && !hudApp.manualDark.value && !ringSleeping) {
                            val message = level?.let { uiText(R.string.hud_local_brightness, it, HudBrightness.STEPS) }
                                ?: uiText(R.string.hud_local_brightness_unavailable)
                            Toast.makeText(this@HudActivity, message, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                hudApp.replyWakeNotice.collect { notice ->
                    if (notice != null && !closing && hudApp.consumeReplyWakeNotice(notice)) {
                        ringSleeping = false
                        if (notice.routed) {
                            chatConversation.followOnOpen()
                            conversationScope?.launch { chatConversation.toEnd() }
                        }
                        showWoke(notice.label)
                        log("reply wake notice shown")
                    }
                }
            }
        }
        // Without traffic the Bluetooth link dozes off, and the first swipe after a pause waited up
        // to half a second for the new picture. While the display is on, keep it awake.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    if (power.isInteractive) link.ping()
                    delay(KEEP_AWAKE_MS)
                }
            }
        }
        ContextCompat.registerReceiver(
            this,
            aiStartBlocker,
            IntentFilter(ACTION_ROKID_AI_START).apply { priority = AI_START_PRIORITY },
            ContextCompat.RECEIVER_EXPORTED,
        )
        setContent {
            val language by hudApp.uiLanguage.collectAsStateWithLifecycle()
            val uiConfiguration = androidx.compose.ui.platform.LocalConfiguration.current
            val resources = remember(language, uiConfiguration) { UiResources(this, language) }
            ProvideUiLanguage(language) {
                val scrollScope = rememberCoroutineScope()
                DisposableEffect(scrollScope) {
                    conversationScope = scrollScope
                    onDispose {
                        if (conversationScope === scrollScope) conversationScope = null
                    }
                }
                val state by link.state.collectAsStateWithLifecycle()
                val cameraView by camera.presentation.collectAsStateWithLifecycle()
                val manuallyDark by hudApp.manualDark.collectAsStateWithLifecycle()
                val quiet by hudApp.quiet.collectAsStateWithLifecycle()
            val spokenDark by hudApp.spokenDark.collectAsStateWithLifecycle()
                val dark = manuallyDark || ringSleeping || cameraView.dark || navigationSleeping
                if (dark) {
                    if (manuallyDark && hudApp.darkTools) {
                        val controls by hudApp.darkControls.collectAsStateWithLifecycle()
                        Box(Modifier.fillMaxSize().background(Color.Black)) {
                            DarkMenu(darkMenu.focus, controls.takeIf { state is LinkState.Ready }) { resources.text(it) }
                        }
                    } else {
                        val route = document?.takeIf {
                            !spokenDark && state is LinkState.Ready && it.view.hasActiveNavigation && !cameraView.active && !cameraView.dark
                        }
                        if (route != null) HudDocumentScreen(route, navigationOnly = true)
                        else Box(Modifier.fillMaxSize().background(Color.Black))
                    }
                } else {
                    val current = remember(document, chatPinned, resources) {
                        document?.let { HudChatPinMenu.label(it, chatPinned, resources.text(R.string.hud_local_unpin)) }
                    }
                    val visibleLayout = current?.let { HudLayouts.normalize(it.view.layout) }
                    LaunchedEffect(visibleLayout, visualResumed) {
                        if (visibleLayout != null && visualResumed) log("hud layout applied $visibleLayout")
                    }
                    val visual = hudApp.talkVisual
                    val frames = hudApp.talkDisplay.frames.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
                    // Presence affects the document branch; individual motion samples only redraw the leaf.
                    val ready = state as? LinkState.Ready
                    val coreSession = ready?.peer?.session
                    val localSession = if (ready != null) link.localSession else ""
                    val present by remember(frames, coreSession, localSession) {
                        derivedStateOf {
                            val frame = frames.value
                            frame != null && frame.owner == coreSession && frame.peer == localSession
                        }
                    }
                    val eligible = ready != null && current?.view?.voiceOnly != true &&
                        mayShowTalkVisual(current, visualResumed, dark, cameraView.active, woke)
                    val faceVisible = visual != null && eligible && present
                    val meterTurn = current?.companionMeterTurn(cameraView.active) ?: 0L
                    val playbackMeter = current?.view?.speakerTurn == meterTurn && meterTurn > 0L
                    val level = if (meterTurn > 0L && ready != null && visualResumed && !faceVisible && !closing) {
                        androidx.compose.runtime.key(playbackMeter) { rememberCompanionLevel(link, ready, meterTurn) }
                    } else null
                    val noticeSlot = if (!quiet && ready != null && visualResumed && !faceVisible && !cameraView.active &&
                        current != null && current.card == null && !closing) {
                        rememberAppNotice(link, ready) { power.isInteractive && !hudApp.manualDark.value && !ringSleeping }
                    } else null
                    val displayedNotice = (noticeSlot?.current ?: noticeSlot?.leaving)?.takeUnless {
                        it.actionable && (current == null || !showsActionableAppNotice(current) ||
                            it.windowId != current.view.windowId || heightEditor.mode != ChatHeightMode.CHAT)
                    }
                    val promptTarget = current?.takeIf { visualResumed && !faceVisible }?.promptTarget(ready)
                    DisposableEffect(promptTarget) {
                        renderedPrompt = promptTarget
                        onDispose { renderedPrompt = null }
                    }
                    val allowPin = ready != null && visualResumed && !faceVisible && !cameraView.active
                    val heightTarget = if (allowPin) current?.chatHeightTarget(coreSession) else null
                    DisposableEffect(heightTarget) {
                        displayedHeightTarget = heightTarget
                        heightEditor.show(heightTarget)
                        onDispose {
                            displayedHeightTarget = null
                            heightEditor.show(null)
                        }
                    }
                    // Only consume the tap for the same chat card that actually reached the display.
                    val pinTarget = current?.takeIf {
                        (allowPin && it.offersChatPin()) || (!faceVisible && HudChatPinMenu.isSelected(it))
                    }
                    // The command's own text may still be staged even though the conversation is visible.
                    val voicePinTarget = current?.takeIf { allowPin && it.isVoicePinnableChat() }
                    DisposableEffect(pinTarget, voicePinTarget) {
                        displayedPinTarget = pinTarget
                        displayedVoicePinTarget = voicePinTarget
                        onDispose {
                            displayedPinTarget = null
                            displayedVoicePinTarget = null
                        }
                    }
                    val photoTarget = if (allowPin && coreSession != null && current != null &&
                        current.offersDirectChatPhoto() && current.view.windowId > 0L &&
                        heightEditor.mode == ChatHeightMode.CHAT && !conversation.historyOpen
                    ) HudPhotoTarget(coreSession, current.view.windowId) else null
                    DisposableEffect(photoTarget) {
                        displayedChatPhoto = photoTarget
                        onDispose { displayedChatPhoto = null }
                    }
                    CompositionLocalProvider(LocalHudPromptScroll provides promptScroll) {
                        HudDocumentScreen(
                            current ?: LinkStatusDocument.build(state, BuildConfig.VERSION_NAME, resources),
                            scroll = conversation,
                            chatPinned = chatPinned.takeIf { allowPin && current?.view?.noticeApp == null },
                            chatPanelSize = heightEditor.size,
                            chatHeightMode = heightTarget?.let { heightEditor.mode },
                            microphoneLevel = level.takeUnless { playbackMeter },
                            speakerLevel = level.takeIf { playbackMeter },
                            battery = battery.percent,
                            batteryMark = battery.mark,
                            quiet = quiet,
                            woke = woke,
                            wakeLabel = wakeLabel,
                            appNotice = if (noticeSlot != null && displayedNotice != null && current != null && coreSession != null) {
                                {
                                    val leaving = noticeSlot.leaving === displayedNotice
                                    val target = if (displayedNotice.actionable && !leaving) {
                                        RenderedAppNotice(noticeSlot, displayedNotice.id, current.view.windowId, coreSession, localSession)
                                    } else null
                                    DisposableEffect(target) {
                                        if (target != null) renderedAppNotice = target
                                        onDispose { if (renderedAppNotice === target) renderedAppNotice = null }
                                    }
                                    com.jsos.design.hud.render.HudAppNoticeCard(
                                        displayedNotice.app, displayedNotice.title, displayedNotice.text,
                                        noticeId = displayedNotice.id, actionable = displayedNotice.actionable, leaving = leaving,
                                    )
                                }
                            } else null,
                            contentOverride = if (visual != null && eligible && present) {
                                {
                                    frames.value?.takeIf { it.owner == coreSession && it.peer == localSession }?.let {
                                        // Keep only the displayed face awake; this never wakes a sleeping HUD.
                                        val host = LocalView.current
                                        val reading = (current?.root as? Panel)?.readingVisual == true
                                        DisposableEffect(host, reading) {
                                            val previous = host.keepScreenOn
                                            host.keepScreenOn = true
                                            log(if (reading) "reading face shown" else "live face shown")
                                            onDispose {
                                                host.keepScreenOn = previous
                                                log(if (reading) "reading face hidden" else "live face hidden")
                                            }
                                        }
                                        visual.Render(it, Modifier.fillMaxSize())
                                    }
                                }
                            } else null,
                        )
                    }
                }
            }
        }
    }

    /** Hold the actual display while Maps is active and use a visual sleep state for the HUD. */
    private fun keepScreenOn(live: Boolean) {
        val cameraView = camera.presentation.value
        val manuallyDark = hudApp.manualDark.value
        val route = document?.takeIf { link.state.value is LinkState.Ready && it.view.hasActiveNavigation }
        if (!closing && (live || chatPinned || cameraView.active || manuallyDark || route != null)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        navigationIdle.setEligible(
            !closing && visualResumed && route != null && !live && !chatPinned &&
                !cameraView.active && !cameraView.dark && !manuallyDark && !ringSleeping &&
                route.card == null && (route.windowKey == "home" || HudPrediction.inConversation(route)),
        )
    }

    private fun HudDocument.isLive(): Boolean =
        view.continuousListening ||
        (root as? Panel)
            ?.children
            ?.filterIsInstance<TopStrip>()
            ?.any { it.pulse == Pulse.LIVE || it.pulse == Pulse.LISTEN } == true

    private fun setVisibleChatPin(request: HudChatPinCommand) {
        if (closing || !visualResumed || !hasWindowFocus() || !power.isInteractive || recovery.waiting) return
        val cameraView = camera.presentation.value
        if (hudApp.manualDark.value || ringSleeping || cameraView.dark || cameraView.active) return
        val ready = link.state.value as? LinkState.Ready ?: return
        val coreSession = ready.peer.session
        val hudSession = link.localSession
        if (baseOwner != coreSession) return

        val current = document ?: return
        if (!HudChatPinMenu.acceptsCommand(request, displayedVoicePinTarget, current, coreSession, hudSession)) return
        val face = hudApp.talkDisplay.frames.value
        if (face != null && face.owner == coreSession && face.peer == hudSession &&
            hudApp.talkVisual != null && mayShowTalkVisual(current, visualResumed, dark = false, camera = false, wake = woke)
        ) return

        updateChatPin(request.pinned)
        val message = uiText(if (request.pinned) R.string.hud_local_chat_pinned else R.string.hud_local_chat_unpinned)
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun uiText(id: Int, vararg args: Any): String =
        UiResources(this, hudApp.uiLanguage.value).text(id, *args)

    private fun openLauncherApp(name: String) {
        if (name.isBlank() || name.length > 100 || closing) return
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val result = runCatching {
            val matches = packageManager.queryIntentActivities(launcher, 0).filter {
                it.activityInfo.exported && it.loadLabel(packageManager).toString().trim().equals(name.trim(), true)
            }
            when (matches.size) {
                0 -> uiText(R.string.hud_local_app_missing)
                1 -> {
                    val activity = matches.single().activityInfo
                    startActivity(launcher.setClassName(activity.packageName, activity.name))
                    null
                }
                else -> uiText(R.string.hud_local_app_ambiguous)
            }
        }.getOrElse { uiText(R.string.hud_local_app_open_failed) }
        result?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
    }

    private fun receiveWhole(owner: String, full: HudDocument) {
        if (chatLaunch.pending && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        // The link can outlive this Activity. Seed its command counter from the phone's full view.
        inputs = maxOf(inputs, full.input)
        chatLaunch.prepareInput(inputs)?.let { number ->
            inputs = number
            sendChatLaunch(number)
        }
        val opened = chatLaunch.confirm(full.input)
        if (chatLaunch.pending && full.card == null) return
        if (opened) chatConversation = HudConversationScroll()
        if (show(full) && !chatLaunch.pending) recovery.receivedWhole(owner)
        if (opened) log("hud launcher chat request acknowledged")
    }

    private fun sendChatLaunch(number: Long) {
        link.sendInput(HudInputKinds.OPEN_CHAT, HudInputSources.HUD, number)
    }

    private fun Intent.isLauncherEntry(): Boolean =
        action == Intent.ACTION_MAIN && hasCategory(Intent.CATEGORY_LAUNCHER)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!intent.isLauncherEntry() || hudApp.replyOwnsLaunch()) return
        chatLaunch.request()
        if (document?.card == null) document = null
        recovery.requestWhole()
    }

    override fun onStart() {
        super.onStart()
        recovery.setVisible(true)
    }

    override fun onResume() {
        super.onResume()
        // The shipping glasses can omit the initial sticky callback. Seed the row before the next change.
        updateBattery()
        hudApp.talkDisplay.refresh()
        visualResumed = true
        hudApp.replyVisibility = {
            !closing && !chatPinned && !camera.presentation.value.active && document?.card == null &&
                (ringSleeping || !power.isInteractive)
        }
        keepScreenOn(document?.isLive() == true)
        installKeyDispatcher()
        camera.resume(cameraOwner)
    }

    override fun onPause() {
        darkMenu.close()
        ring.cancel()
        heightEditor.show(null)
        launcherDpad.reset()
        pinSelection = null
        hudApp.replyVisibility = null
        visualResumed = false
        navigationIdle.setEligible(false)
        renderedAppNotice = null
        camera.pause(cameraOwner)
        super.onPause()
    }

    override fun onStop() {
        if (!isChangingConfigurations && hudApp.spokenDark.value) hudApp.setSpokenDark(false)
        if (!isChangingConfigurations && document?.view?.continuousListening == true) {
            link.sendInput(HudInputKinds.HUD_HIDDEN, HudInputSources.HUD)
        }
        recovery.setVisible(false)
        if (!isChangingConfigurations) updateChatPin(false)
        ringAssist?.release()
        ringAssist = null
        camera.detach(cameraOwner)
        touch.cancel()
        ring.cancel()
        voiceHold?.cancel()
        voiceHold = null
        super.onStop()
    }

    override fun onDestroy() {
        camera.detach(cameraOwner)
        permissionResult = null
        runCatching { unregisterReceiver(deviceEvents) }
        if (window.callback === keyWindowCallback) {
            previousKeyWindowCallback?.let { window.callback = it }
        }
        keyWindowCallback = null
        previousKeyWindowCallback = null
        runCatching { unregisterReceiver(aiStartBlocker) }
        super.onDestroy()
    }

    private companion object {
        /** JSOS 2.x hold window, proven on the glasses. */
        const val VOICE_HOLD_MS = 1_300L

        /** The glasses' own BACK after the temple key came some 300 ms later in E5; our margin. */
        const val BACK_AFTER_TEMPLE_MS = 1_000L

        /**
         * Ring taps that belong together (2.x: 650 ms). the user's taps came 140 to 210 ms apart on
         * the glasses (E14), so a shorter wait still counts them and answers a tap sooner.
         */
        const val RING_TAP_WINDOW_MS = 400L

        /** A guess Core has not answered by then is dropped (a Core that does not echo inputs). */
        const val GUESS_LIFETIME_MS = 2_000L

        /** How long the strip says WAKE after the glasses lit up for new content. */
        const val WOKE_MS = 3_000L

        /** The link dozed after about 1.5 s without traffic on the glasses (E13); ping a bit sooner. */
        const val KEEP_AWAKE_MS = 1_000L

        /** The broadcast the glasses send before their assistant starts. */
        const val ACTION_ROKID_AI_START = "com.android.action.ACTION_AI_START"
        const val AI_START_PRIORITY = 999

        /**
         * Keys that mean "the wearer is navigating, not holding". Back is deliberately not in the
         * set: the glasses send one a few hundred milliseconds after the temple key, which would
         * cancel every hold before it completes.
         */
        val NAVIGATION_KEYS =
            setOf(
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
            )
    }
}
