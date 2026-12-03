package com.jsos.glasses

import com.jsos.core.protocol.HudMediaCommand
import com.jsos.core.protocol.HudMediaFrame
import com.jsos.core.protocol.HudMediaMetadata
import com.jsos.core.protocol.HudMediaState
import com.jsos.core.protocol.HudMediaStatus
import com.jsos.core.protocol.LinkState
import com.jsos.extension.hud.HudCameraFrame
import com.jsos.extension.hud.HudCameraListener
import com.jsos.extension.hud.HudCameraRequest
import com.jsos.extension.hud.HudCameraSession
import com.jsos.transport.rokid.hud.ReadyHudCameraCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One camera session owned by the current Core and the resumed HUD activity. Runs on main. */
internal class HudCameraController(
    private val scope: CoroutineScope,
    private val readyLink: () -> LinkState.Ready?,
    private val findCamera: () -> ((HudCameraListener) -> HudCameraSession)?,
    private val sendStatus: (LinkState.Ready, HudMediaStatus) -> Boolean,
    private val sendFrame: suspend (LinkState.Ready, HudMediaFrame, Boolean) -> Boolean,
    private val trace: (String) -> Unit = {},
) {
    interface Owner {
        fun isInteractive(): Boolean

        fun hasCameraPermission(): Boolean

        fun requestCameraPermission(result: (Boolean) -> Unit): Boolean
    }

    data class Presentation(
        val active: Boolean = false,
        val dark: Boolean = false,
    )

    private data class SubmittedFrame(
        val requestId: Int,
        val sceneRevision: Int,
    )

    private class Capture(
        val ready: LinkState.Ready,
        val streamId: String,
        val fast: Boolean,
        val owner: Owner,
        val factory: (HudCameraListener) -> HudCameraSession,
    ) {
        var session: HudCameraSession? = null
        var permissionGranted = false
        var started = false
        var sceneRevision = 0
        var sceneStable = false
        var sceneKnown = false
        var lastRequestId = 0
        var request: HudCameraRequest? = null
        var submitted: SubmittedFrame? = null
        var startup: Job? = null
        var contactWatchdog: Job? = null
        var transfer: Job? = null
    }

    private val _presentation = MutableStateFlow(Presentation())
    val presentation = _presentation.asStateFlow()
    private var owner: Owner? = null
    private var resumed = false
    private var capture: Capture? = null
    private var peer: LinkState.Ready? = null
    private var lastSequence = -1L
    private val retired = LinkedHashSet<String>()

    fun resume(owner: Owner) {
        if (this.owner !== owner) {
            finish(HudMediaState.STOPPED)
            this.owner = owner
        }
        resumed = true
        capture?.let(::openIfAllowed)
    }

    fun pause(owner: Owner) {
        if (this.owner !== owner) return
        resumed = false
        // The permission dialog can pause the activity. Only a still pending permission may wait.
        if (capture?.session != null) finish(HudMediaState.STOPPED)
    }

    fun detach(owner: Owner) {
        if (this.owner !== owner) return
        resumed = false
        this.owner = null
        finish(HudMediaState.STOPPED)
    }

    fun screenOff(owner: Owner) {
        if (this.owner === owner) finish(HudMediaState.STOPPED)
    }

    fun reveal(): Boolean {
        val current = _presentation.value
        if (!current.dark) return false
        _presentation.value = current.copy(dark = false)
        return true
    }

    fun onLinkChanged() {
        val ready = readyLink()
        if (peer === ready) return
        finish(HudMediaState.STOPPED, notify = false)
        peer = ready
        lastSequence = -1L
        retired.clear()
    }

    fun handle(message: ReadyHudCameraCommand) {
        onLinkChanged()
        if (peer !== message.ready || message.sequence <= lastSequence) return
        lastSequence = message.sequence
        when (val command = message.command) {
            is HudMediaCommand.Start -> start(message.ready, command)
            is HudMediaCommand.Frame -> requestFrame(command)
            is HudMediaCommand.Stop -> {
                retire(command.streamId)
                if (capture?.streamId == command.streamId) {
                    finish(HudMediaState.STOPPED)
                } else {
                    sendStatus(message.ready, HudMediaStatus(command.streamId, HudMediaState.STOPPED))
                }
            }
            is HudMediaCommand.Dark -> {
                val current = capture ?: return
                if (current.streamId == command.streamId && current.started && current.ready === message.ready) {
                    refreshContact(current)
                    _presentation.value = Presentation(active = true, dark = command.dark)
                }
            }
        }
    }

    private fun start(
        ready: LinkState.Ready,
        command: HudMediaCommand.Start,
    ) {
        val current = capture
        if (current != null && current.streamId == command.streamId) {
            if (current.started && isCurrent(current)) refreshContact(current)
            return
        }
        if (command.streamId in retired) return
        finish(HudMediaState.STOPPED)
        val activeOwner = owner
        val factory = if (resumed && activeOwner?.isInteractive() == true) runCatching(findCamera).getOrNull() else null
        if (activeOwner == null || factory == null) {
            retire(command.streamId)
            sendStatus(ready, HudMediaStatus(command.streamId, HudMediaState.UNAVAILABLE))
            return
        }

        val next = Capture(ready, command.streamId, command.fast, activeOwner, factory)
        capture = next
        if (activeOwner.hasCameraPermission()) {
            next.permissionGranted = true
            openIfAllowed(next)
        } else {
            val requested =
                activeOwner.requestCameraPermission { granted ->
                    if (isCurrent(next)) {
                        if (granted) {
                            next.permissionGranted = true
                            openIfAllowed(next)
                        } else {
                            finish(HudMediaState.PERMISSION_DENIED)
                        }
                    }
                }
            if (!requested && isCurrent(next)) finish(HudMediaState.PERMISSION_DENIED)
        }
    }

    private fun openIfAllowed(current: Capture) {
        if (!isCurrent(current) || !resumed || !current.owner.isInteractive() ||
            !current.permissionGranted || current.session != null
        ) return
        if (!current.owner.hasCameraPermission()) {
            finish(HudMediaState.PERMISSION_DENIED)
            return
        }
        val session = runCatching { current.factory(listener(current)) }.getOrNull()
        if (session == null) {
            if (isCurrent(current)) finish(HudMediaState.UNAVAILABLE)
            return
        }
        if (!isCurrent(current)) {
            runCatching { session.close() }
            return
        }
        current.session = session
        _presentation.value = Presentation(active = true)
        current.startup =
            scope.launch {
                delay(START_TIMEOUT_MS)
                if (isCurrent(current) && !current.started) finish(HudMediaState.UNAVAILABLE)
            }
        runCatching { session.start(current.fast) }
            .onFailure { if (isCurrent(current)) finish(HudMediaState.UNAVAILABLE) }
    }

    private fun requestFrame(command: HudMediaCommand.Frame) {
        val current = capture ?: return
        if (!isCurrent(current) || current.streamId != command.streamId ||
            command.requestId <= current.lastRequestId
        ) return
        current.lastRequestId = command.requestId
        current.request = null
        current.submitted = null
        current.transfer?.cancel()
        val session = current.session
        if (!current.started || session == null) {
            report(current, HudMediaState.FRAME_FAILED, requestId = command.requestId)
            return
        }
        refreshContact(current)
        val request = HudCameraRequest(command.requestId, command.detail, command.preferBinary)
        current.request = request
        trace("frame requested detail=${request.detail} binary=${request.preferBinary}")
        runCatching { session.requestFrame(request) }
            .onFailure {
                if (isCurrent(current) && current.request === request) {
                    current.request = null
                    report(current, HudMediaState.FRAME_FAILED, requestId = request.requestId)
                }
            }
    }

    private fun listener(current: Capture): HudCameraListener =
        object : HudCameraListener {
            override fun onReady() {
                if (!isCurrent(current) || current.session == null || current.started) return
                current.started = true
                current.startup?.cancel()
                current.startup = null
                refreshContact(current)
                trace("stable preview ready; reporting STARTED")
                report(current, HudMediaState.STARTED)
                if (current.sceneKnown) report(current, HudMediaState.SCENE)
            }

            override fun onSceneChanged(revision: Int, stable: Boolean) {
                if (!isCurrent(current) || revision < current.sceneRevision) return
                // A request still on the camera can capture the next settled scene. A submitted
                // JPEG cannot, even if its native send already returned before this callback.
                val submitted = current.submitted
                val stale =
                    submitted?.takeIf {
                        it.requestId == current.lastRequestId && (revision > it.sceneRevision || !stable)
                    }
                if (stale != null) {
                    current.submitted = null
                    current.transfer?.cancel()
                }
                current.sceneRevision = revision
                current.sceneStable = stable
                current.sceneKnown = true
                if (current.started) {
                    report(current, HudMediaState.SCENE)
                    if (stale != null && stale.requestId == current.lastRequestId) {
                        report(current, HudMediaState.FRAME_FAILED, requestId = stale.requestId)
                    }
                }
            }

            override fun onFrame(requestId: Int, frame: HudCameraFrame?) = deliver(current, requestId, frame)

            override fun onFailure() {
                if (isCurrent(current)) finish(HudMediaState.UNAVAILABLE)
            }
        }

    private fun deliver(
        current: Capture,
        requestId: Int,
        frame: HudCameraFrame?,
    ) {
        if (!isCurrent(current) || !current.started) return
        val request = current.request?.takeIf { it.requestId == requestId } ?: return
        current.request = null
        if (frame == null) {
            trace("frame callback empty detail=${request.detail}")
        } else {
            val sceneDelta = frame.sceneRevision - current.sceneRevision
            trace(
                "frame callback jpeg bytes=${frame.jpeg.size} ageMs=${frame.ageAtSendMs} " +
                    "sceneDelta=$sceneDelta stable=${current.sceneStable} detail=${frame.detail}",
            )
        }
        if (frame == null || frame.detail != request.detail || frame.sceneRevision < current.sceneRevision ||
            (current.sceneKnown && !current.sceneStable && frame.sceneRevision == current.sceneRevision)
        ) {
            report(current, HudMediaState.FRAME_FAILED, requestId = requestId)
            return
        }
        if (frame.sceneRevision > current.sceneRevision) {
            current.sceneRevision = frame.sceneRevision
            current.sceneStable = true
            current.sceneKnown = true
        }
        val payload =
            HudMediaFrame(
                HudMediaMetadata(
                    current.streamId,
                    requestId,
                    frame.sceneRevision,
                    frame.captureTimeNs,
                    frame.ageAtSendMs,
                    frame.detail,
                    frame.upright,
                    capturedAfterRequest = frame.capturedAfterRequest,
                ),
                frame.jpeg,
            )
        val submitted = SubmittedFrame(requestId, frame.sceneRevision)
        current.submitted = submitted
        current.transfer =
            scope.launch {
                if (!isCurrent(current) || current.submitted !== submitted) return@launch
                val sent = sendFrame(current.ready, payload, request.preferBinary)
                trace("frame send accepted=$sent")
                if (!sent && isCurrent(current) && current.submitted === submitted) {
                    current.submitted = null
                    report(current, HudMediaState.FRAME_FAILED, requestId = requestId)
                }
            }
    }

    private fun refreshContact(current: Capture) {
        current.contactWatchdog?.cancel()
        current.contactWatchdog =
            scope.launch {
                delay(CONTACT_TIMEOUT_MS)
                if (isCurrent(current)) {
                    trace("camera contact expired; reporting STOPPED")
                    finish(HudMediaState.STOPPED)
                }
            }
    }

    private fun finish(
        state: HudMediaState,
        notify: Boolean = true,
    ) {
        val current = capture ?: return
        capture = null
        retire(current.streamId)
        current.startup?.cancel()
        current.contactWatchdog?.cancel()
        current.transfer?.cancel()
        _presentation.value = Presentation()
        runCatching { current.session?.close() }
        if (notify) report(current, state)
    }

    private fun retire(streamId: String) {
        retired += streamId
        if (retired.size > MAX_RETIRED_STREAMS) retired.remove(retired.first())
    }

    private fun isCurrent(current: Capture): Boolean = capture === current && readyLink() === current.ready

    private fun report(
        current: Capture,
        state: HudMediaState,
        requestId: Int = 0,
    ) {
        if (readyLink() === current.ready) {
            sendStatus(
                current.ready,
                HudMediaStatus(current.streamId, state, requestId, current.sceneRevision, current.sceneStable),
            )
        }
    }

    private companion object {
        const val MAX_RETIRED_STREAMS = 64
        const val START_TIMEOUT_MS = 30_000L
        const val CONTACT_TIMEOUT_MS = 9_000L
    }
}
