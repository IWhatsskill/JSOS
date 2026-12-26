package com.jsos.transport.rokid.hud

import com.jsos.core.protocol.Envelope
import com.jsos.core.protocol.Gesture
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.SharingStarted
import com.jsos.core.protocol.HudMicrophoneRead
import com.jsos.core.protocol.HudMicrophoneLevel
import com.jsos.core.protocol.HudAppNoticePacket
import com.jsos.core.protocol.HelloBody
import com.jsos.core.protocol.HudPhotoTarget
import com.jsos.core.protocol.HudPromptTarget
import com.jsos.core.protocol.HudInputBody
import com.jsos.core.protocol.HudInputSources
import com.jsos.core.protocol.HudMediaCarrier
import com.jsos.core.protocol.HudMediaCommand
import com.jsos.core.protocol.HudMediaFrame
import com.jsos.core.protocol.HudMediaProtocol
import com.jsos.core.protocol.HudMediaStatus
import com.jsos.core.protocol.HudMediaWire
import com.jsos.core.protocol.HudRingMeasure
import com.jsos.core.protocol.HudRingResult
import com.jsos.core.protocol.HudStatusBody
import com.jsos.core.protocol.LinkCarrier
import com.jsos.core.protocol.LinkSession
import com.jsos.core.protocol.LinkState
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.SurfaceTypes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.yield

data class ReadyHudCameraCommand(
    val ready: LinkState.Ready,
    val sequence: Long,
    val command: HudMediaCommand,
)

/**
 * The HUD's end of the link: one [LinkSession] over the CXR-S carrier (or a fake in tests).
 * Documents arrive as `hud.document` envelopes for the app to decode; glasses-local input goes
 * back as `hud.input`.
 */
class HudLink(
    appVersion: String,
    private val scope: CoroutineScope,
    private val carrier: () -> LinkCarrier,
    log: (String) -> Unit = {},
    talkVisual: String? = null,
    watchDisplayControl: Boolean = false,
    appNotices: Boolean = false,
    ringMetrics: Boolean = false,
    microphoneLevel: Boolean = false,
    hudActionsV2: Boolean = false,
) {
    private val session = LinkSession(
        HelloBody(surface = "hud", app = appVersion, talkVisual = talkVisual, watchDisplayControl = watchDisplayControl, appNotices = appNotices, ringMetrics = ringMetrics, microphoneLevel = microphoneLevel, hudActionsV2 = hudActionsV2),
        scope,
        log = log,
    )

    private data class Probe(
        val ready: LinkState.Ready,
        val streamId: String,
        val sequence: Long,
        val sent: Boolean = false,
    )

    private class MediaConnection(
        val carrier: HudMediaCarrier,
    ) {
        @Volatile
        var probe: Probe? = null
        val sending = Mutex()
    }

    @Volatile
    private var mediaConnection: MediaConnection? = null
    private var mediaJob: Job? = null

    val state: StateFlow<LinkState> = session.state
    val localSession: String get() = session.localSession
    val microphoneLevels: Flow<Envelope> = session.incoming.filter { it.type == HudMicrophoneLevel.TYPE }

    fun readMicrophone(request: HudMicrophoneRead): Boolean = session.send(
        HudMicrophoneRead.TYPE, ProtocolJson.codec.encodeToJsonElement(HudMicrophoneRead.serializer(), request),
    )

    val talkFrames: Flow<Envelope> = session.incoming.filter { it.type == com.jsos.core.protocol.HudTalkFrame.TYPE }

    /** Core's documents, still as envelopes (`body` is the document JSON). */
    val documents: Flow<Envelope> = session.incoming.filter { it.type == SurfaceTypes.HUD_DOCUMENT }

    /** Full documents and patches in carrier order; separate collectors could invert adjacent frames. */
    val displayUpdates: Flow<Envelope> = session.incoming.filter { it.type == SurfaceTypes.HUD_DOCUMENT || it.type == SurfaceTypes.HUD_PATCH }

    /** Documents told as the change from the one before; see `HudPatch`. */
    val patches: Flow<Envelope> = session.incoming.filter { it.type == SurfaceTypes.HUD_PATCH }

    /** Commands from Core for what only the glasses can do (AR capture). */
    val commands: Flow<Envelope> = session.incoming.filter { it.type == SurfaceTypes.HUD_COMMAND }

    val ringMeasurements: Flow<Envelope> = session.incoming.filter { it.type == HudRingMeasure.TYPE }

    fun sendRingResult(result: HudRingResult): Boolean = session.send(
        HudRingResult.TYPE, ProtocolJson.codec.encodeToJsonElement(HudRingResult.serializer(), result),
    )

    private val noticeOrder = HudNoticeOrder()
    val appNotices: Flow<HudAppNoticePacket> = session.incoming
        .filter { it.type == HudAppNoticePacket.TYPE }
        .mapNotNull { frame ->
            val ready = session.state.value as? LinkState.Ready ?: return@mapNotNull null
            val packet = runCatching { ProtocolJson.codec.decodeFromJsonElement(HudAppNoticePacket.serializer(), frame.body) }.getOrNull()
                ?: return@mapNotNull null
            noticeOrder.accept(frame.seq, packet, ready.peer.session, session.localSession, System.currentTimeMillis())
        }
        // Keep the receiver's sequence watermark current while the Activity is dark or paused.
        .shareIn(scope, SharingStarted.Eagerly, replay = 0)

    /** A buffered command retains the Ready link that received it. */
    val cameraCommands: Flow<ReadyHudCameraCommand> =
        session.incoming.mapNotNull { envelope ->
            if (envelope.type != HudMediaProtocol.CAMERA_COMMAND) return@mapNotNull null
            val ready = state.value as? LinkState.Ready ?: return@mapNotNull null
            if (ready.peer.surface != "core") return@mapNotNull null
            HudMediaProtocol.readCommand(envelope.body)?.let { ReadyHudCameraCommand(ready, envelope.seq, it) }
        }

    fun sendCameraStatus(
        expectedReady: LinkState.Ready,
        status: HudMediaStatus,
    ): Boolean {
        if (state.value !== expectedReady || expectedReady.peer.surface != "core") return false
        val body = HudMediaProtocol.encodeStatus(status) ?: return false
        return session.send(HudMediaProtocol.CAMERA_STATUS, body)
    }

    fun start() {
        val next = carrier()
        stop()
        if (next is HudMediaCarrier) {
            val connection = MediaConnection(next)
            mediaConnection = connection
            mediaJob =
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    session.incoming
                        .filter { it.type == HudMediaProtocol.PROBE_REQUEST }
                        .collect { answerMediaProbe(connection, it) }
                }
        }
        session.attach(next)
    }

    fun stop() {
        mediaConnection = null
        mediaJob?.cancel()
        mediaJob = null
        session.detach()
    }

    private suspend fun answerMediaProbe(
        connection: MediaConnection,
        envelope: Envelope,
    ) {
        val ready = state.value as? LinkState.Ready ?: return
        if (ready.peer.surface != "core" || !isCurrentMediaLink(connection, ready)) return
        val streamId = HudMediaProtocol.readProbeRequest(envelope.body) ?: return
        val previous = connection.probe
        if (previous != null && previous.ready === ready &&
            (previous.streamId == streamId || envelope.seq <= previous.sequence)
        ) return
        val reply = HudMediaProtocol.probeReply(streamId) ?: return
        val attempt = Probe(ready, streamId, envelope.seq)
        connection.probe = attempt
        if (connection.carrier.sendHudMedia(reply.text, reply.binary) && isCurrentMediaLink(connection, ready)) {
            connection.probe = attempt.copy(sent = true)
        }
    }

    /** Core requests binary only after accepting this stream's probe. Other requests use text. */
    suspend fun sendHudMediaFrame(
        frame: HudMediaFrame,
        preferBinary: Boolean,
        expectedReady: LinkState.Ready? = null,
    ): Boolean {
        val connection = mediaConnection ?: return false
        val ready = state.value as? LinkState.Ready ?: return false
        if (expectedReady != null && ready !== expectedReady) return false
        if (ready.peer.surface != "core" || !isCurrentMediaLink(connection, ready)) return false
        connection.sending.lock()
        try {
            if (!isCurrentMediaLink(connection, ready)) return false
            val probe = connection.probe
            val binary =
                preferBinary && probe != null && probe.sent &&
                    probe.ready === ready && probe.streamId == frame.metadata.streamId
            val parts = HudMediaProtocol.frameParts(frame, binary) ?: return false
            if (sendMediaParts(connection, ready, parts)) return true
            if (!binary || !isCurrentMediaLink(connection, ready)) return false

            // A text retry starts again at part zero. Later requests on this stream stay on text.
            if (connection.probe === probe) connection.probe = probe.copy(sent = false)
            val fallback = HudMediaProtocol.frameParts(frame, binary = false) ?: return false
            return sendMediaParts(connection, ready, fallback)
        } finally {
            connection.sending.unlock()
        }
    }

    private suspend fun sendMediaParts(
        connection: MediaConnection,
        ready: LinkState.Ready,
        parts: List<HudMediaWire>,
    ): Boolean {
        for ((index, part) in parts.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (!isCurrentMediaLink(connection, ready) ||
                !connection.carrier.sendHudMedia(part.text, part.binary)
            ) return false
            if (index % 4 == 3) yield()
        }
        return isCurrentMediaLink(connection, ready)
    }

    private fun isCurrentMediaLink(
        connection: MediaConnection,
        ready: LinkState.Ready,
    ): Boolean = mediaConnection === connection && state.value === ready && scope.isActive

    /** Keeps the link awake while the wearer may use it; see [com.jsos.core.protocol.LinkTypes.PING]. */
    fun ping(): Boolean = session.ping()

    /** What the wearer did, as an intent Core can act on. */
    fun sendInput(
        kind: String,
        source: String = HudInputSources.TOUCHPAD,
        n: Long = 0,
        prompt: HudPromptTarget? = null,
        noticeId: String? = null,
        photoTarget: HudPhotoTarget? = null,
        darkChoice: com.jsos.core.protocol.DarkChoice? = null,
    ): Boolean =
        session.send(
            SurfaceTypes.HUD_INPUT,
            ProtocolJson.codec.encodeToJsonElement(HudInputBody.serializer(), HudInputBody(kind, source, n, prompt, noticeId, photoTarget, darkChoice)),
        )

    /** What only the glasses know (the ring), for Core's menus. */
    fun sendStatus(status: HudStatusBody): Boolean =
        session.send(
            SurfaceTypes.HUD_STATUS,
            ProtocolJson.codec.encodeToJsonElement(HudStatusBody.serializer(), status),
        )

    fun sendGesture(
        gesture: Gesture,
        source: String = HudInputSources.TOUCHPAD,
    ): Boolean = sendInput(gesture.toInputKind(source), source)
}
