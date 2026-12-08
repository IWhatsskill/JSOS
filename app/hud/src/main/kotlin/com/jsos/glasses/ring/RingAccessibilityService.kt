package com.jsos.glasses.ring

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.jsos.core.protocol.RingKeys
import com.jsos.core.protocol.RingStatus
import com.jsos.core.protocol.RingTapAction
import com.jsos.transport.rokid.hud.RingGesture
import com.jsos.transport.rokid.hud.RingTaps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * The R08 ring outside JSOS (JSOS 2.x `JsosRingAccessibilityService`): keeps the ring paired and in
 * media-key mode, and turns its keys into navigation of Rokid's own screens - swipe moves, tap
 * opens, double tap goes back, three and four taps run the actions Core chose. While the JSOS HUD
 * is in front the keys pass through untouched: the HUD reads the ring itself. Runs in its own
 * process (`:ring`), so a restart of the HUD process never takes the ring with it.
 */
class RingAccessibilityService : AccessibilityService() {
    private val log: (String) -> Unit = { Log.i(TAG, it) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: R08BleController? = null
    private var rokidAssist: RokidAssistClient? = null
    private var navigator: RingNavigator? = null
    private var taps: RingTaps? = null
    private val nativeInput = NativeRingInput()
    private var triple = RingTapAction.TRIPLE_DEFAULT
    private var quadruple = RingTapAction.QUADRUPLE_DEFAULT
    private var suppressNativeAiUntil = 0L
    private var receiverRegistered = false
    private var ownership: RingOwnershipMonitor? = null
    private val handoff = RingOwnerHandoff(::startController, ::stopController, ::ownerChanged)

    private val commands =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                when (intent.getStringExtra(RingCommands.EXTRA_COMMAND)) {
                    RingCommands.MEASURE -> {
                        val request = RingCommands.request(intent) ?: return
                        if (request.stop) {
                            controller?.stopMeasurement(request.requestId)
                            return
                        }
                        ownership?.refresh()
                        val active = controller?.takeIf { handoff.owner == RingOwner.V2 }
                        val metric = RingMetric.entries.firstOrNull { it.key == request.metric } ?: return
                        if (active == null) {
                            RingCommands.result(this@RingAccessibilityService, request.result(RingReading("unavailable")))
                        } else active.measure(request.requestId, metric) {
                            RingCommands.result(this@RingAccessibilityService, request.result(it))
                        }
                    }
                    RingCommands.RECONNECT -> {
                        if (deferRingControl()) return
                        (
                            controller ?: R08BleController(
                                this@RingAccessibilityService,
                                log,
                                ::reportRing,
                            ).also { controller = it }
                        ).restart()
                        log("ring command reconnect")
                    }
                    RingCommands.FORGET -> {
                        val service = this@RingAccessibilityService
                        val id = intent.getStringExtra(RingCommands.EXTRA_FORGET_ID).orEmpty()
                        if (deferRingControl()) {
                            RingCommands.forgetResult(service, id, false)
                            return
                        }
                        (controller ?: R08BleController(service, log, ::reportRing)).forgetBondedRing { forgotten ->
                            RingCommands.forgetResult(service, id, forgotten)
                        }
                    }
                    RingCommands.SUPPRESS_NATIVE_AI_ONCE -> {
                        suppressNativeAiUntil = SystemClock.uptimeMillis() + NATIVE_AI_SUPPRESSION_MS
                        if (!closeNativeAi()) log("ring armed one-shot native AI suppression")
                    }
                    RingCommands.SYNC_ACTIONS -> {
                        triple = RingTapAction.fromId(intent.getStringExtra(RingCommands.EXTRA_TRIPLE), triple)
                        quadruple = RingTapAction.fromId(intent.getStringExtra(RingCommands.EXTRA_QUADRUPLE), quadruple)
                        log("ring actions triple=${triple.id} quadruple=${quadruple.id}")
                    }
                }
            }
        }

    override fun onServiceConnected() {
        super.onServiceConnected()
        taps?.cancel()
        navigator?.release()
        nativeInput.reset()
        navigator = RingNavigator(this, log)
        triple = RingActionSettings.triple(this)
        quadruple = RingActionSettings.quadruple(this)
        taps = RingTaps(scope, onSequenceStart = nativeInput::beginSequence, onGesture = ::onGesture)
        serviceInfo =
            (serviceInfo ?: AccessibilityServiceInfo()).apply {
                eventTypes = AccessibilityEvent.TYPES_ALL_MASK
                feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
                notificationTimeout = 40L
                flags = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                    AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS or
                    AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            }
        ownership?.stop()
        ownership = RingOwnershipMonitor(this, handoff::update)
        ownership?.start()
        if (!receiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                commands,
                IntentFilter(RingCommands.ACTION),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
        log("ring bridge connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val nav = navigator ?: return
        event ?: return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val window = NativeRingWindow.from(event.windowId, event.packageName?.toString())
                val className = event.className?.toString()
                if (window != null && !className.isNullOrBlank()) nativeInput.notePage(window, className)
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> Unit
            else -> return
        }
        if (!ownsGlobalInput(syncNativeWindow(nav))) clearNativeInput()
        if (SystemClock.uptimeMillis() <= suppressNativeAiUntil) closeNativeAi()
    }

    override fun onInterrupt() = log("ring bridge interrupted")

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val nav = navigator ?: return false
        val reader = taps ?: return false
        if (!isRing(event.device) || !isRingKey(event.keyCode)) return false
        // Every JSOS HUD owns its keys. Outside the HUD, act only in a known active window.
        if (!ownsGlobalInput(syncNativeWindow(nav))) {
            clearNativeInput()
            return false
        }
        val down = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        if (down && isPlayPause(event.keyCode) && nav.isMusicPageActive()) nav.noteMusicPagePlayPauseKeyDown()
        // On Rokid's music page the skip keys belong to the player.
        if (isSkip(event.keyCode) && nav.isMusicPageActive()) {
            reader.cancel()
            nativeInput.cancelSequence()
            return false
        }
        if (down) reader.onKeyDown(event.keyCode, event.eventTime)
        return true
    }

    private fun startController() {
        stopController()
        val fresh =
            R08BleController(this, log) { connected ->
                if (handoff.owner == RingOwner.V2) reportRing(connected)
            }
        controller = fresh
        fresh.start()
        rokidAssist = RokidAssistClient(this, log).also { it.start() }
    }

    private fun stopController() {
        clearNativeInput()
        controller?.stop()
        controller = null
        rokidAssist?.release()
        rokidAssist = null
    }

    private fun ownerChanged(owner: RingOwner) {
        clearNativeInput()
        when (owner) {
            RingOwner.V2 -> reportRing(connected = false)
            RingOwner.REGULAR -> RingCommands.status(this, ringInputStatus(this))
            RingOwner.UNKNOWN -> RingCommands.status(this, RingStatus.OFF)
        }
        log("ring owner $owner")
    }

    private fun syncNativeWindow(nav: RingNavigator): NativeRingWindow? {
        val window = nav.activeWindow()
        if (nativeInput.updateWindow(window)) clearNativeInput()
        nav.setCurrentWindow(window?.packageName.orEmpty(), nativeInput.activePage)
        return window
    }

    private fun clearNativeInput() {
        taps?.cancel()
        nativeInput.cancelSequence()
        navigator?.clearPendingInput()
    }

    private fun ownsGlobalInput(window: NativeRingWindow?): Boolean {
        ownership?.refresh()
        return window != null && RingOwnershipPolicy.handlesGlobalInput(handoff.owner, window.packageName)
    }

    private fun deferRingControl(): Boolean {
        ownership?.refresh(force = true)
        if (RingOwnershipPolicy.mayControlRing(handoff.owner)) return false
        showRingOwner(this, handoff.owner)
        ownerChanged(handoff.owner)
        return true
    }

    /** The ring's state for the HUD process, which tells Core (2.x RING TOOLS status). */
    private fun reportRing(connected: Boolean) =
        RingCommands.status(this, if (connected) RingStatus.CONNECTED else RingStatus.SEARCHING)

    override fun onDestroy() {
        ownership?.stop()
        ownership = null
        val status = if (currentRingOwner(this) == RingOwner.REGULAR) ringInputStatus(this) else RingStatus.OFF
        RingCommands.status(this, status)
        stopController()
        navigator?.release()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(commands) }
            receiverRegistered = false
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun onGesture(gesture: RingGesture) {
        val nav = navigator ?: return
        val window = syncNativeWindow(nav)
        if (!ownsGlobalInput(window) || !nativeInput.mayDispatch(window)) return
        when (gesture) {
            RingGesture.SWIPE_FORWARD -> nav.moveForward()
            RingGesture.SWIPE_BACKWARD -> nav.moveBackward()
            RingGesture.TAP -> nav.activate()
            RingGesture.DOUBLE_TAP, RingGesture.TAP_SWIPE_FORWARD -> nav.back()
            RingGesture.TAP_SWIPE_BACKWARD -> {
                if (!RingActionSettings.execute(this, RingTapAction.ROKID_AI, log, nativeAssist = rokidAssist)) {
                    log("ring combo Rokid AI failed")
                }
            }
            RingGesture.TRIPLE_TAP -> runAction(triple, 3)
            RingGesture.QUADRUPLE_TAP -> runAction(quadruple, 4)
        }
    }

    private fun runAction(
        action: RingTapAction,
        taps: Int,
    ) {
        if (!RingActionSettings.execute(this, action, log, nativeAssist = rokidAssist)) {
            log("ring action ${action.id} after $taps taps failed")
        }
    }

    /** The temple-key hold for JSOS may still open Rokid's assistant; close it once (2.x safety net). */
    private fun closeNativeAi(): Boolean {
        val nav = navigator ?: return false
        if (!nav.isNativeAssistantDialogActive()) return false
        suppressNativeAiUntil = 0L
        nav.back()
        log("ring closed Rokid's assistant opened by the JSOS voice hold")
        return true
    }

    private fun isRing(device: InputDevice?): Boolean = device?.name?.uppercase()?.contains("R08") == true

    private fun isRingKey(keyCode: Int): Boolean = isSkip(keyCode) || isPlayPause(keyCode)

    private fun isSkip(keyCode: Int): Boolean = keyCode == RingKeys.KEY_PREVIOUS || keyCode == RingKeys.KEY_NEXT

    private fun isPlayPause(keyCode: Int): Boolean =
        keyCode == RingKeys.KEY_PLAY ||
            keyCode == RingKeys.KEY_PAUSE ||
            keyCode == RingKeys.KEY_PLAY_PAUSE ||
            keyCode == RingKeys.KEY_HEADSET_HOOK

    private companion object {
        const val TAG = "JsosRing"
        const val NATIVE_AI_SUPPRESSION_MS = 2_000L
    }
}
