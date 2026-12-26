package com.jsos.transport.rokid

import com.jsos.core.protocol.HelloBody
import com.jsos.core.protocol.HudMediaAssembler
import com.jsos.core.protocol.HudMediaCarrier
import com.jsos.core.protocol.HudMediaCommand
import com.jsos.core.protocol.HudMediaFrame
import com.jsos.core.protocol.HudMediaPacket
import com.jsos.core.protocol.HudMediaProtocol
import com.jsos.core.protocol.HudMediaState
import com.jsos.core.protocol.HudMediaStatus
import com.jsos.core.protocol.LinkCarrier
import com.jsos.core.protocol.LinkSession
import com.jsos.core.protocol.LinkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlin.math.min
import kotlin.math.pow

sealed interface HudLinkState {
    /** Not paired, or stopped by the user. */
    data object Off : HudLinkState

    data class Connecting(
        val carrier: CarrierKind,
        val attempt: Int,
    ) : HudLinkState

    data class Ready(
        val carrier: CarrierKind,
        val peerApp: String,
        /** Changes when the surface app restarts, so Core knows it has to send its picture again. */
        val peerSession: String = "",
        val talkVisual: String? = null,
        val watchDisplayControl: Boolean = false,
        val appNotices: Boolean = false,
        val ringMetrics: Boolean = false,
        val microphoneLevel: Boolean = false,
        val hudActionsV2: Boolean = false,
    ) : HudLinkState

    /** The selected link dropped; the next attempt is scheduled. */
    data class Waiting(
        val carrier: CarrierKind,
        val attempt: Int,
        val retryInMs: Long,
    ) : HudLinkState

    data class Failed(
        val carrier: CarrierKind,
        val message: String,
    ) : HudLinkState
}

/**
 * Core's side of the glasses link: picks the carrier, runs one [LinkSession] over it and brings
 * either link back on its own (JSOS 2.x timings: 1 s increasing by 1.5 up to 60 s). A direct
 * attempt with no link within 10 s counts as failed; Hi Rokid retains its own service timeout
 * and reuses the authorization already supplied by the app. Terminal authorization and safety
 * failures stop. Call it from one thread; the scope should be single-threaded (main).
 */
class GlassesLinkManager(
    self: HelloBody,
    private val scope: CoroutineScope,
    private val factory: CarrierFactory,
    private val store: GlassesStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
    private val baseDelayMs: Long = RECONNECT_BASE_DELAY_MS,
    private val maxDelayMs: Long = RECONNECT_MAX_DELAY_MS,
    private val attemptTimeoutMs: Long = ATTEMPT_TIMEOUT_MS,
    private val hudStartDelayMs: Long = HUD_START_DELAY_MS,
    private val allowAutomaticStart: () -> Boolean = { true },
) {
    private val session = LinkSession(self, scope, clock, log)
    private val _state = MutableStateFlow<HudLinkState>(HudLinkState.Off)
    val state: StateFlow<HudLinkState> = _state.asStateFlow()

    /** Surface envelopes from the HUD (`hud.input`, …). */
    val incoming = session.incoming
    val localSession: String get() = session.localSession
    val unacknowledged = session.unacknowledged

    /** Whether this stream's peer has demonstrated binary delivery. */
    private val _hudMediaBinaryReady = MutableStateFlow(false)
    val hudMediaBinaryReady: StateFlow<Boolean> = _hudMediaBinaryReady.asStateFlow()

    /** Last complete frame from the current stream; cleared together with its binding. */
    private val _hudMediaFrames = MutableStateFlow<HudMediaFrame?>(null)
    val hudMediaFrames: StateFlow<HudMediaFrame?> = _hudMediaFrames.asStateFlow()

    /** Last camera status accepted for the current stream, or its terminal failure. */
    private val _hudMediaStatus = MutableStateFlow<HudMediaStatus?>(null)
    val hudMediaStatus: StateFlow<HudMediaStatus?> = _hudMediaStatus.asStateFlow()

    /** Durable readiness of the current camera stream, even after its STARTED status is replaced. */
    private val _hudMediaReadyStream = MutableStateFlow<String?>(null)
    val hudMediaReadyStream: StateFlow<String?> = _hudMediaReadyStream.asStateFlow()

    private data class HudCameraStop(
        val linkReady: LinkState.Ready,
        val acknowledgment: Job,
        val retry: Job,
    ) {
        fun cancel() {
            acknowledgment.cancel()
            retry.cancel()
        }
    }

    private data class HudCameraRequest(
        val id: Int,
        val detail: Boolean,
        val preferBinary: Boolean,
    )

    private class HudMediaSession(
        val carrier: HudMediaCarrier,
        val linkReady: LinkState.Ready,
        val streamId: String,
        val managedCamera: Boolean,
        val assembler: HudMediaAssembler = HudMediaAssembler(),
    ) {
        var awaitingProbe = true
        var highestRequestId = 0
        var discardThroughRequestId = 0
        var cameraStarted = false
        var lastCameraRequestId = 0
        var cameraRequest: HudCameraRequest? = null
        var sceneRevision: Int? = null
        var sceneStable = false
    }

    private data class IncomingHudMedia(
        val owner: HudMediaSession,
        val packet: HudMediaPacket,
    )

    // Vendor callbacks may run off Main. Bound their backlog and assemble only on the link scope.
    private val hudMediaIncoming = Channel<IncomingHudMedia>(HUD_MEDIA_QUEUE_CAPACITY, BufferOverflow.DROP_OLDEST)
    private var hudMediaSession: HudMediaSession? = null

    /** Read on the link dispatcher, including camera starts that are still awaiting confirmation. */
    val hasManagedHudCamera: Boolean get() = hudMediaSession?.managedCamera == true
    private var hudMediaProbeTimeout: Job? = null
    private var hudCameraStatusJob: Job? = null
    private var hudCameraStartLink: LinkState.Ready? = null
    private val startedHudCameraStreams = mutableSetOf<String>()
    private val hudCameraStops = mutableMapOf<String, HudCameraStop>()

    private var current: CarrierKind? = null
    private var carrier: LinkCarrier? = null
    private var lastWakeAt: Long? = null
    private var startJob: Job? = null
    private var hudStarted = false
    private var pairing: DirectPairing? = null
    private var hiRokidToken: String? = null
    private var attempt = 0
    private var stopped = true
    private var retryJob: Job? = null
    private var timeoutJob: Job? = null

    init {
        scope.launch { session.state.collect(::onSessionState) }
        scope.launch {
            for (incoming in hudMediaIncoming) handleHudMedia(incoming)
        }
    }

    /** Pairs or re-pairs the direct link with a scanned device or the saved identifiers. */
    fun connectDirect(pairing: DirectPairing) {
        hiRokidToken = null
        store.preferredCarrier = CarrierKind.DIRECT
        this.pairing = pairing
        begin()
        attachDirect()
    }

    /** Direct link with the saved identifiers; false when nothing is saved. */
    fun reconnect(): Boolean {
        val saved = store.savedGlasses ?: return false
        connectDirect(DirectPairing.Saved(saved))
        return true
    }

    /** Hi Rokid with an existing authorization; retries never open an authorization screen. */
    fun connectHiRokid(token: String) {
        store.preferredCarrier = CarrierKind.HI_ROKID
        hiRokidToken = token.takeIf { it.isNotBlank() }
        pairing = null
        begin()
        attachHiRokid()
    }

    /** User stop: no automatic reconnect until the next connect call. */
    fun disconnect() {
        clearHudMedia()
        cancelHudCameraStopsExcept(null)
        stopped = true
        current = null
        hiRokidToken = null
        pairing = null
        retryJob?.cancel()
        retryJob = null
        timeoutJob?.cancel()
        timeoutJob = null
        startJob?.cancel()
        startJob = null
        session.detach()
        carrier = null
        _state.value = HudLinkState.Off
    }

    fun send(
        type: String,
        body: JsonElement,
    ): Boolean = session.send(type, body)

    /**
     * Binds a new media stream on the already ready HUD link and sends a binary probe.
     * Callers choose a fresh stream ID for each open/re-probe and can use text while unconfirmed.
     */
    fun requestHudMediaProbe(streamId: String): Boolean {
        if (HudMediaProtocol.probeRequest(streamId) == null) return false
        val owner = bindHudMedia(streamId, managedCamera = false) ?: return false
        return probeHudMedia(owner)
    }

    /**
     * Queues START for a fresh stream. Wait for this ID in [hudMediaReadyStream] before requesting frames.
     * The separate binary probe can finish later; frames can travel as text in the meantime.
     */
    fun startHudMedia(
        streamId: String,
        fast: Boolean = true,
    ): Boolean {
        val body = HudMediaProtocol.encodeCommand(HudMediaCommand.Start(streamId, fast)) ?: return false
        val link = session.state.value as? LinkState.Ready ?: return false
        if (hudCameraStartLink !== link) {
            hudCameraStartLink = link
            startedHudCameraStreams.clear()
        }
        if (streamId in startedHudCameraStreams) return false
        val owner = bindHudMedia(streamId, managedCamera = true) ?: return false
        startedHudCameraStreams.add(streamId)
        hudCameraStatusJob =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                incoming.collect { envelope ->
                    if (envelope.type == HudMediaProtocol.CAMERA_STATUS) {
                        HudMediaProtocol.readStatus(envelope.body)?.let { handleHudMediaStatus(owner, it) }
                    }
                }
            }
        probeHudMedia(owner)
        if (send(HudMediaProtocol.CAMERA_COMMAND, body)) return true
        clearHudMedia()
        return false
    }

    /** One outstanding frame at a time. The request ID must increase within the camera stream. */
    fun requestHudMediaFrame(
        streamId: String,
        requestId: Int,
        detail: Boolean,
    ): Boolean {
        val owner = currentHudCamera(streamId)?.takeIf { it.cameraStarted } ?: return false
        if (requestId <= owner.lastCameraRequestId || requestId <= owner.discardThroughRequestId) return false
        val binary = _hudMediaBinaryReady.value
        val frame = HudMediaCommand.Frame(streamId, requestId, detail, binary)
        val body = HudMediaProtocol.encodeCommand(frame) ?: return false
        owner.lastCameraRequestId = requestId
        owner.cameraRequest = HudCameraRequest(requestId, detail, binary)
        owner.assembler.clear()
        if (send(HudMediaProtocol.CAMERA_COMMAND, body)) return true
        owner.cameraRequest = null
        return false
    }

    /** Changes the appearance without ending the camera stream. */
    fun setHudMediaDark(
        streamId: String,
        dark: Boolean,
    ): Boolean {
        if (currentHudCamera(streamId)?.cameraStarted != true) return false
        val body = HudMediaProtocol.encodeCommand(HudMediaCommand.Dark(streamId, dark)) ?: return false
        return send(HudMediaProtocol.CAMERA_COMMAND, body)
    }

    /** Retires the local stream immediately; the result only reports whether the first STOP queued. */
    fun stopHudMedia(streamId: String): Boolean {
        val owner = hudMediaSession?.takeIf { it.managedCamera && it.streamId == streamId } ?: return false
        val link = owner.linkReady.takeIf { isCurrentHudMedia(owner) }
        val body = HudMediaProtocol.encodeCommand(HudMediaCommand.Stop(streamId))
        clearHudMedia()
        if (link == null || body == null || session.state.value !== link) return false
        return sendHudCameraStop(streamId, link, body)
    }

    private fun sendHudCameraStop(
        streamId: String,
        link: LinkState.Ready,
        body: JsonElement,
    ): Boolean {
        val acknowledgment =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                incoming.first { envelope ->
                    if (session.state.value !== link || envelope.type != HudMediaProtocol.CAMERA_STATUS) {
                        return@first false
                    }
                    val status = HudMediaProtocol.readStatus(envelope.body) ?: return@first false
                    status.streamId == streamId && status.state == HudMediaState.STOPPED
                }
            }
        val retry =
            scope.launch(start = CoroutineStart.LAZY) {
                try {
                    repeat(HUD_CAMERA_STOP_RETRIES) {
                        val received =
                            withTimeoutOrNull(HUD_CAMERA_STOP_RETRY_MS) {
                                acknowledgment.join()
                                true
                            }
                        if (received == true || session.state.value !== link) return@launch
                        send(HudMediaProtocol.CAMERA_COMMAND, body)
                    }
                    withTimeoutOrNull(HUD_CAMERA_STOP_RETRY_MS) { acknowledgment.join() }
                } finally {
                    acknowledgment.cancel()
                    if (hudCameraStops[streamId]?.acknowledgment === acknowledgment) hudCameraStops.remove(streamId)
                }
            }
        hudCameraStops.put(streamId, HudCameraStop(link, acknowledgment, retry))?.cancel()
        val sent = send(HudMediaProtocol.CAMERA_COMMAND, body)
        retry.start()
        return sent
    }

    private fun cancelHudCameraStopsExcept(link: LinkState.Ready?) {
        val stale = hudCameraStops.filterValues { it.linkReady !== link }
        for ((streamId, stop) in stale) {
            hudCameraStops.remove(streamId)
            stop.cancel()
        }
    }

    private fun currentHudCamera(streamId: String): HudMediaSession? =
        hudMediaSession?.takeIf { it.managedCamera && it.streamId == streamId && isCurrentHudMedia(it) }

    private fun bindHudMedia(
        streamId: String,
        managedCamera: Boolean,
    ): HudMediaSession? {
        val link = session.state.value as? LinkState.Ready ?: return null
        val ready = _state.value as? HudLinkState.Ready ?: return null
        val media = carrier as? HudMediaCarrier ?: return null
        if (ready.peerSession != link.peer.session ||
            hudMediaSession?.let { it.managedCamera || it.streamId == streamId } == true
        ) return null

        clearHudMedia()
        val owner = HudMediaSession(media, link, streamId, managedCamera)
        hudMediaSession = owner
        media.setHudMediaListener { text, binary ->
            HudMediaProtocol.decode(text, binary)?.let { packet ->
                hudMediaIncoming.trySend(IncomingHudMedia(owner, packet))
            }
        }
        return owner
    }

    private fun probeHudMedia(owner: HudMediaSession): Boolean {
        val body = HudMediaProtocol.probeRequest(owner.streamId) ?: return false
        if (!send(HudMediaProtocol.PROBE_REQUEST, body)) {
            useTextMedia(owner)
            return false
        }
        hudMediaProbeTimeout =
            scope.launch {
                delay(HUD_MEDIA_PROBE_TIMEOUT_MS)
                if (isCurrentHudMedia(owner) && owner.awaitingProbe) useTextMedia(owner)
            }
        return true
    }

    /**
     * Returns the current stream to text after a transfer failure. An owner that timed out
     * before receiving its first part can retire the failed request ID explicitly.
     */
    fun fallBackHudMediaToText(
        streamId: String,
        throughRequestId: Int? = null,
    ): Boolean {
        val owner = hudMediaSession?.takeIf { it.streamId == streamId && isCurrentHudMedia(it) } ?: return false
        val latest = maxOf(owner.highestRequestId, owner.cameraRequest?.id ?: 0)
        if (throughRequestId != null && throughRequestId < latest) return false
        owner.discardThroughRequestId = maxOf(owner.discardThroughRequestId, throughRequestId ?: latest)
        owner.cameraRequest = null
        useTextMedia(owner)
        owner.assembler.clear()
        _hudMediaFrames.value = null
        return true
    }

    /** Removes the listener and releases the assembled/pending frames for this stream. */
    fun closeHudMedia(streamId: String) {
        val owner = hudMediaSession?.takeIf { it.streamId == streamId } ?: return
        if (owner.managedCamera) stopHudMedia(streamId) else clearHudMedia()
    }

    private fun isCurrentHudMedia(owner: HudMediaSession): Boolean =
        hudMediaSession === owner && (carrier as? HudMediaCarrier) === owner.carrier &&
            session.state.value === owner.linkReady

    private fun handleHudMedia(incoming: IncomingHudMedia) {
        val owner = incoming.owner
        if (!isCurrentHudMedia(owner)) return
        when (val packet = incoming.packet) {
            is HudMediaPacket.ProbeAck -> {
                if (packet.streamId != owner.streamId || !owner.awaitingProbe) return
                owner.awaitingProbe = false
                hudMediaProbeTimeout?.cancel()
                hudMediaProbeTimeout = null
                _hudMediaBinaryReady.value = true
            }
            is HudMediaPacket.Part -> {
                val requestId = packet.metadata.requestId
                if (packet.metadata.streamId != owner.streamId ||
                    requestId <= owner.discardThroughRequestId || requestId < owner.highestRequestId
                ) return
                if (packet.binary && !_hudMediaBinaryReady.value) return
                val requested = owner.cameraRequest
                if (owner.managedCamera) {
                    if (!owner.cameraStarted || requested == null || requestId != requested.id ||
                        packet.metadata.detail != requested.detail || (packet.binary && !requested.preferBinary)
                    ) return
                    // The HUD sends frame parts only for a settled view, even if SCENE arrives later.
                    if (!updateHudMediaScene(owner, packet.metadata.sceneRevision, stable = true)) return
                }
                if (!packet.binary && _hudMediaBinaryReady.value && requested?.preferBinary != false) {
                    useTextMedia(owner)
                }

                owner.highestRequestId = requestId
                val frame = owner.assembler.accept(packet) ?: return
                owner.discardThroughRequestId = requestId
                owner.cameraRequest = null
                _hudMediaFrames.value = frame
            }
        }
    }

    private fun handleHudMediaStatus(
        owner: HudMediaSession,
        status: HudMediaStatus,
    ) {
        if (!isCurrentHudMedia(owner) || !owner.managedCamera || status.streamId != owner.streamId) return
        when (status.state) {
            HudMediaState.STARTED -> {
                if (owner.cameraStarted) return
                owner.cameraStarted = true
                _hudMediaReadyStream.value = owner.streamId
            }

            HudMediaState.SCENE -> if (!updateHudMediaScene(owner, status.sceneRevision, status.stable)) return

            HudMediaState.FRAME_FAILED -> {
                if (owner.cameraRequest?.id != status.requestId) return
                owner.cameraRequest = null
                owner.discardThroughRequestId = maxOf(owner.discardThroughRequestId, status.requestId)
                owner.assembler.clear()
            }

            HudMediaState.STOPPED, HudMediaState.PERMISSION_DENIED, HudMediaState.UNAVAILABLE -> clearHudMedia()
        }
        _hudMediaStatus.value = status
    }

    private fun updateHudMediaScene(
        owner: HudMediaSession,
        revision: Int,
        stable: Boolean,
    ): Boolean {
        val previous = owner.sceneRevision
        if (previous != null && revision < previous) return false
        if (revision == previous && owner.sceneStable && !stable) return false
        if (previous != revision || !stable) {
            owner.assembler.clear()
            _hudMediaFrames.value = null
        }
        owner.sceneRevision = revision
        owner.sceneStable = stable
        return true
    }

    private fun useTextMedia(owner: HudMediaSession) {
        owner.awaitingProbe = false
        hudMediaProbeTimeout?.cancel()
        hudMediaProbeTimeout = null
        _hudMediaBinaryReady.value = false
        // A binary frame can continue as text with the same metadata; the assembler checks that.
    }

    private fun clearHudMedia() {
        val owner = hudMediaSession
        hudMediaSession = null
        hudCameraStatusJob?.cancel()
        hudCameraStatusJob = null
        owner?.carrier?.setHudMediaListener(null)
        owner?.assembler?.clear()
        hudMediaProbeTimeout?.cancel()
        hudMediaProbeTimeout = null
        _hudMediaBinaryReady.value = false
        _hudMediaFrames.value = null
        _hudMediaStatus.value = null
        _hudMediaReadyStream.value = null
    }

    /** App control on the glasses; null on a carrier that cannot (the direct link). */
    val apps: GlassesApps? get() = carrier as? GlassesApps

    /** The glasses camera; both carriers can, but only while the link is up. */
    val camera: GlassesCamera? get() = carrier as? GlassesCamera

    /** Apply an explicit setting even if the previous automatic wake was just sent. */
    fun refreshDisplaySettings(): Boolean {
        lastWakeAt = null
        return wakeDisplay()
    }

    /**
     * Lights the glasses display from the phone before new content arrives. Only the direct
     * carrier can do this; over Hi Rokid the glasses app wakes itself, so this returns false.
     * Rate-limited like JSOS 2.x, because every call crosses the Bluetooth link.
     */
    fun wakeDisplay(): Boolean {
        val display = carrier as? GlassesDisplay ?: return false
        val now = clock()
        val last = lastWakeAt
        if (last != null && now - last < WAKE_INTERVAL_MS) return true
        lastWakeAt = now
        return display.wakeDisplay()
    }

    private fun begin() {
        clearHudMedia()
        cancelHudCameraStopsExcept(null)
        stopped = false
        attempt = 0
        retryJob?.cancel()
        retryJob = null
        timeoutJob?.cancel()
        timeoutJob = null
        startJob?.cancel()
        startJob = null
    }

    private fun attachDirect() {
        val target = pairing ?: return
        attempt += 1
        current = CarrierKind.DIRECT
        _state.value = HudLinkState.Connecting(CarrierKind.DIRECT, attempt)
        armTimeout()
        val fresh = factory.direct(target, attempt)
        carrier = fresh
        hudStarted = false
        session.attach(fresh)
    }

    private fun attachHiRokid() {
        val kind = CarrierKind.HI_ROKID
        current = kind
        val token = hiRokidToken
        if (token == null) {
            session.detach()
            carrier = null
            _state.value = HudLinkState.Failed(kind, "Hi Rokid authorization missing")
            return
        }
        attempt += 1
        _state.value = HudLinkState.Connecting(kind, attempt)
        // The carrier owns its 25 s service timeout; a HUD may greet later than a direct peer.
        timeoutJob?.cancel()
        timeoutJob = null
        val fresh = factory.hiRokid(token)
        carrier = fresh
        hudStarted = false
        session.attach(fresh)
    }

    private fun armTimeout() {
        timeoutJob?.cancel()
        timeoutJob =
            scope.launch {
                delay(attemptTimeoutMs)
                if (session.state.value !is LinkState.Ready) onLost("no link within ${attemptTimeoutMs / 1_000} s")
            }
    }

    private fun onSessionState(state: LinkState) {
        cancelHudCameraStopsExcept(session.state.value as? LinkState.Ready)
        val kind = current ?: return
        when (state) {
            is LinkState.Ready -> {
                if (hudMediaSession?.let { !isCurrentHudMedia(it) } == true) clearHudMedia()
                timeoutJob?.cancel()
                startJob?.cancel()
                attempt = 0
                _state.value = HudLinkState.Ready(
                    kind, state.peer.app, state.peer.session,
                    state.peer.talkVisual?.takeIf { it.isNotBlank() && it.length <= 32 && it.none(Char::isISOControl) },
                    state.peer.watchDisplayControl,
                    state.peer.appNotices,
                    state.peer.ringMetrics,
                    state.peer.microphoneLevel,
                    state.peer.hudActionsV2,
                )
            }
            is LinkState.Handshaking -> {
                clearHudMedia()
                armHudStart()
            }
            is LinkState.Down -> onLost(state.reason ?: "link dropped")
            is LinkState.Failed ->
                onLost(
                    state.message,
                    retryable =
                        kind == CarrierKind.DIRECT || (carrier as? CarrierFailurePolicy)?.retryableFailure == true,
                )
            is LinkState.Connecting, LinkState.Idle -> Unit
        }
    }

    /**
     * The glasses may sit at their own launcher with the HUD not running, and then nobody answers
     * the hello. Hi Rokid can start it; once per link, so a HUD that keeps crashing is not looped.
     */
    private fun armHudStart() {
        val control = apps ?: return
        if (hudStarted) return
        startJob?.cancel()
        startJob =
            scope.launch {
                delay(hudStartDelayMs)
                if (session.state.value !is LinkState.Handshaking || !allowAutomaticStart()) return@launch
                hudStarted = true
                log("hud link: no HUD on the glasses yet, starting it")
                control.startHud { ok -> log("hud link: HUD start ${if (ok) "accepted" else "refused"}") }
            }
    }

    private fun onLost(
        reason: String,
        retryable: Boolean = true,
    ) {
        if (stopped) return
        val kind = current ?: return
        if (_state.value is HudLinkState.Waiting) return
        clearHudMedia()
        cancelHudCameraStopsExcept(null)
        timeoutJob?.cancel()
        timeoutJob = null
        startJob?.cancel()
        startJob = null
        session.detach()
        carrier = null
        val label = kind.label
        if (!retryable || (kind == CarrierKind.HI_ROKID && hiRokidToken == null)) {
            _state.value = HudLinkState.Failed(kind, reason)
            log("hud link $label: $reason")
            return
        }
        // A link that was ready starts the backoff afresh: the drop counts as attempt one.
        if (attempt == 0) attempt = 1
        val wait = min((baseDelayMs * RECONNECT_MULTIPLIER.pow(attempt - 1)).toLong(), maxDelayMs)
        val nextAttempt = attempt + 1
        log("hud link $label: $reason, retry $nextAttempt in $wait ms")
        _state.value = HudLinkState.Waiting(kind, attempt, wait)
        retryJob?.cancel()
        retryJob =
            scope.launch {
                delay(wait)
                if (stopped || current != kind || store.preferredCarrier != kind) return@launch
                when (kind) {
                    CarrierKind.DIRECT -> attachDirect()
                    CarrierKind.HI_ROKID -> attachHiRokid()
                }
            }
    }

    /** Bluetooth recovered during a wait. Never restart a manually stopped link. */
    fun bluetoothReady() {
        val waiting = state.value as? HudLinkState.Waiting ?: return
        if (stopped || current != waiting.carrier || store.preferredCarrier != current) return
        retryJob?.cancel()
        retryJob = null
        attempt = 0
        when (waiting.carrier) {
            CarrierKind.DIRECT -> attachDirect()
            CarrierKind.HI_ROKID -> attachHiRokid()
        }
    }

    companion object {
        private const val HUD_MEDIA_QUEUE_CAPACITY = 128
        private const val HUD_MEDIA_PROBE_TIMEOUT_MS = 1_500L
        private const val HUD_CAMERA_STOP_RETRIES = 3
        private const val HUD_CAMERA_STOP_RETRY_MS = 650L

        const val RECONNECT_BASE_DELAY_MS = 1_000L
        const val RECONNECT_MAX_DELAY_MS = 60_000L
        const val RECONNECT_MULTIPLIER = 1.5
        const val ATTEMPT_TIMEOUT_MS = 10_000L

        /** JSOS 2.x keep-alive interval: one hardware wake every five seconds is enough. */
        const val WAKE_INTERVAL_MS = 5_000L

        /** How long the peer gets to greet before Core starts the HUD on the glasses itself. */
        const val HUD_START_DELAY_MS = 6_000L
    }
}
