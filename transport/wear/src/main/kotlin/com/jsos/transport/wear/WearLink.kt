package com.jsos.transport.wear

import com.jsos.core.protocol.Envelope
import com.jsos.core.protocol.Gesture
import com.jsos.core.protocol.HelloBody
import com.jsos.core.protocol.HudInputBody
import com.jsos.core.protocol.HudInputSources
import com.jsos.core.protocol.LinkCarrier
import com.jsos.core.protocol.LinkSession
import com.jsos.core.protocol.LinkState
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.SurfaceTypes
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * One link between Core and the watch, run by both sides with the same class: the phone says it
 * is `core`, the watch says it is `watch`, and the handshake decides the rest. Surfaces on top
 * see envelopes, never the Data Layer.
 */
class WearLink(
    private val surface: String,
    appVersion: String,
    private val scope: CoroutineScope,
    private val carrier: () -> LinkCarrier,
    log: (String) -> Unit = {},
) {
    private val session = LinkSession(
        HelloBody(surface = surface, app = appVersion, watchControls = true, watchPulse = true),
        scope,
        directBytes = 80 * 1024, // Wear MessageClient can carry the document in one message.
        log = log,
    )

    val localSession: String get() = session.localSession

    val state: StateFlow<LinkState> = session.state

    /** Everything the other side sends; link frames are already handled. */
    val incoming: Flow<Envelope> = session.incoming

    fun start() = session.attach(carrier())

    private var probe: Job? = null
    private var pendingProbe: String? = null

    init {
        scope.launch {
            incoming.collect { envelope ->
                val ready = state.value as? LinkState.Ready ?: return@collect
                if (!ready.peer.watchControls) return@collect
                val value = (envelope.body as? JsonPrimitive)?.contentOrNull ?: return@collect
                if (value.length != 36) return@collect
                when {
                    surface == "core" && ready.peer.surface == "watch" && envelope.type == CHECK ->
                        send(ALIVE, JsonPrimitive(value))
                    surface == "watch" && ready.peer.surface == "core" && envelope.type == ALIVE && value == pendingProbe ->
                        pendingProbe = null
                }
            }
        }
    }

    /** A paired device may stay reachable after its JSOS process died. Re-check when the wrist
     * opens the app; do not keep the phone awake with periodic traffic while the user is away. */
    fun verifyPeer() {
        if (surface != "watch" || probe?.isActive == true) return
        val before = state.value
        if (before is LinkState.Ready && !before.peer.watchControls) return
        probe = scope.launch {
            val nonce = UUID.randomUUID().toString()
            if (before is LinkState.Ready) {
                pendingProbe = nonce
                send(CHECK, JsonPrimitive(nonce))
            }
            delay(3_500)
            if (state.value === before && (before !is LinkState.Ready || pendingProbe == nonce)) start()
            pendingProbe = null
        }
    }

    fun stop() {
        probe?.cancel()
        pendingProbe = null
        session.detach()
    }

    private companion object {
        const val CHECK = "watch.check"
        const val ALIVE = "watch.alive"
    }

    fun send(
        type: String,
        body: JsonElement,
    ): Boolean = session.send(type, body)

    /** What the wearer did on this surface; Core decides what it means. */
    fun sendGesture(
        gesture: Gesture,
        source: String = HudInputSources.TOUCHPAD,
    ): Boolean =
        session.send(
            SurfaceTypes.HUD_INPUT,
            ProtocolJson.codec.encodeToJsonElement(
                HudInputBody.serializer(),
                HudInputBody(gesture.toInputKind(source), source),
            ),
        )
}
