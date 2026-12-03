package com.jsos.phone.core

import com.jsos.core.protocol.HudRingMeasure
import com.jsos.core.protocol.HudRingResult
import com.jsos.core.protocol.ProtocolJson
import com.jsos.transport.rokid.GlassesLinkManager
import com.jsos.transport.rokid.HudLinkState
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class PhoneMeasurementState(
    val id: String? = null,
    val value: String = "",
    val detail: String = "",
    val observedAtMs: Long? = null,
)

/** One HUD selection owns the source. Called on Core's main link scope, including remote replies. */
class PhoneMeasurements internal constructor(
    private val scope: CoroutineScope,
    private val speed: () -> Flow<PhoneMeasurementState>,
    private val pressure: suspend () -> PhoneMeasurementState,
    private val requestWatch: suspend (String, Boolean) -> Boolean,
    private val requestRing: suspend (String, String, Boolean) -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private data class Request(val id: String, val metric: String, val startedAt: Long)
    private val mutable = MutableStateFlow(PhoneMeasurementState())
    val state: StateFlow<PhoneMeasurementState> = mutable.asStateFlow()
    private var active: Request? = null
    private var task: Job? = null

    fun select(id: String?) {
        val old = active
        active = null
        task?.cancel()
        task = null
        if (old != null && isRemote(old.metric)) {
            scope.launch { send(old, false) }
        }
        if (id !in setOf("speed", "pulse", "ring_pulse", "spo2", "pressure") || id == null) {
            mutable.value = PhoneMeasurementState()
            return
        }
        val req = Request(UUID.randomUUID().toString(), id, now())
        active = req
        status(id, if (id == "speed") "GPS wird gesucht" else "Wird abgerufen")
        task = scope.launch {
            try {
                when (id) {
                    "speed" -> speed().collect { if (active == req) mutable.value = it }
                    "pressure" -> {
                        val value = withTimeoutOrNull(12_000) { pressure() }
                        if (active == req) {
                            active = null
                            if (value != null) mutable.value = value else status(id, "Zeit abgelaufen")
                        }
                    }
                    else -> {
                        if (!send(req, true)) {
                            if (active == req) { active = null; status(id, "Nicht verbunden") }
                            return@launch
                        }
                        delay(if (id == "pulse") 60_000 else 48_000)
                        if (active == req) {
                            active = null
                            status(id, "Kein Endwert")
                            send(req, false)
                        }
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: RuntimeException) {
                if (active == req) { active = null; status(id, "Nicht verfügbar") }
            }
        }
    }

    fun refreshLocalAccess() {
        val current = state.value
        if (current.observedAtMs == null && (current.id == "pressure" || current.id == "speed")) select(current.id)
    }

    fun watchPulse(requestId: String, bpm: Int?, measuredAtMillis: Long, status: String) =
        remoteResult("pulse", requestId, bpm, measuredAtMillis, status)

    fun ringResult(metric: String, requestId: String, value: Int?, measuredAtMillis: Long, status: String) {
        if (metric == "spo2" || metric == "ring_pulse") remoteResult(metric, requestId, value, measuredAtMillis, status)
    }

    private fun remoteResult(metric: String, id: String, value: Int?, timestamp: Long, result: String) {
        val req = active ?: return
        if (id != req.id || metric != req.metric) return
        when (result) {
            "progress", "measuring" -> { status(metric, "Misst …"); return }
            "open_watch" -> { status(metric, "JSOS auf Uhr öffnen"); return }
        }
        active = null
        task?.cancel()
        task = null
        val range = when (metric) {
            "pulse" -> 20..300
            "spo2" -> 1..100
            else -> 1..255
        }
        if (result == "ok" && value != null && value in range && timestamp > 0 &&
            timestamp >= req.startedAt - 2_000 && timestamp <= now() + 5_000) {
            val label = if (metric == "spo2") "$value %" else "$value bpm"
            mutable.value = PhoneMeasurementState(metric, label, "${source(metric)} · Einzelmessung", timestamp)
        } else {
            val message = when (result) {
                "not_worn" -> "Hautkontakt prüfen"
                "timeout" -> "Kein Endwert"
                "busy" -> "Beschäftigt"
                "denied", "permission" -> "Freigabe fehlt"
                "disconnected" -> "Verbindung getrennt"
                "cancelled" -> "Abgebrochen"
                "ok" -> "Kein frischer Wert"
                else -> "Nicht verfügbar"
            }
            status(metric, message)
        }
    }

    private fun status(metric: String, text: String) {
        mutable.value = PhoneMeasurementState(metric, "–", "${source(metric)} · $text")
    }

    private fun source(metric: String) = when (metric) {
        "speed" -> "Pixel"
        "pressure" -> "Health Connect"
        "pulse" -> "Watch"
        else -> "R08"
    }

    private fun isRemote(metric: String) = metric == "pulse" || metric == "spo2" || metric == "ring_pulse"

    private suspend fun send(req: Request, start: Boolean): Boolean = try {
        if (req.metric == "pulse") requestWatch(req.id, start) else requestRing(req.id, req.metric, start)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: RuntimeException) { false }
}

internal fun GlassesLinkManager.requestRingMeasurement(id: String, metric: String, start: Boolean): Boolean {
    val ready = state.value as? HudLinkState.Ready ?: return false
    if (!ready.ringMetrics || ready.peerSession.isBlank()) return false
    val packet = HudRingMeasure(id, localSession, ready.peerSession, metric, stop = !start)
    return send(HudRingMeasure.TYPE, ProtocolJson.codec.encodeToJsonElement(HudRingMeasure.serializer(), packet))
}

internal fun PhoneMeasurements.listenToRing(manager: GlassesLinkManager, scope: CoroutineScope, peers: Flow<String?>) {
    scope.launch { peers.distinctUntilChanged().collect { select(null) } }
    scope.launch {
        manager.incoming.filter { it.type == HudRingResult.TYPE }.collect { envelope ->
            val ready = manager.state.value as? HudLinkState.Ready ?: return@collect
            val packet = runCatching { ProtocolJson.codec.decodeFromJsonElement(HudRingResult.serializer(), envelope.body) }
                .getOrNull() ?: return@collect
            if (ready.ringMetrics && packet.owner == manager.localSession && packet.peer == ready.peerSession) {
                ringResult(packet.metric, packet.requestId, packet.value, packet.measuredAtMillis, packet.status)
            }
        }
    }
}
