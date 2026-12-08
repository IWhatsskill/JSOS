package com.jsos.glasses.ring

import com.jsos.core.protocol.HudRingMeasure
import com.jsos.core.protocol.HudRingResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps an IPC response tied to the initiating Core session, even across a HUD reconnect. */
internal class RingMeasureBridge(
    private val scope: CoroutineScope,
    private val deliver: (HudRingMeasure) -> Unit,
    private val send: (HudRingResult) -> Unit,
) {
    private var core = ""
    private var hud = ""
    private var lastSeq = Long.MIN_VALUE
    private var lastId = ""
    private var pending: HudRingMeasure? = null
    private var deadline: Job? = null
    private var acknowledged = false

    fun bind(owner: String, peer: String) {
        if (core == owner && hud == peer) return
        cancel()
        core = owner
        hud = peer
        lastSeq = Long.MIN_VALUE
        lastId = ""
    }

    fun accept(seq: Long, request: HudRingMeasure) {
        if (!request.matches(core, hud) || seq <= lastSeq) return
        lastSeq = seq
        if (request.stop) {
            if (pending?.requestId == request.requestId && pending?.metric == request.metric) cancel()
            return
        }
        if (request.requestId == lastId) return
        if (pending != null) {
            send(request.result(RingReading("busy")))
            return
        }
        lastId = request.requestId
        pending = request
        acknowledged = false
        arm(request, 5_000, "unavailable")
        deliver(request)
    }

    fun report(result: HudRingResult) {
        val request = pending ?: return
        if (result.owner != core || result.peer != hud || result.requestId != request.requestId ||
            result.metric != request.metric) return
        if (result.status == "progress") {
            if (acknowledged) return
            acknowledged = true
            // Includes GATT setup, collection and both final reads within the 48s Core deadline.
            arm(request, 42_000, "timeout")
        } else {
            deadline?.cancel()
            pending = null
        }
        send(result)
    }

    private fun arm(request: HudRingMeasure, millis: Long, status: String) {
        deadline?.cancel()
        deadline = scope.launch {
            delay(millis)
            if (pending === request) {
                cancel()
                send(request.result(RingReading(status)))
            }
        }
    }

    private fun cancel() {
        deadline?.cancel()
        val previous = pending ?: return
        pending = null
        deliver(previous.copy(stop = true))
    }
}

internal fun HudRingMeasure.result(reading: RingReading): HudRingResult =
    HudRingResult(requestId, owner, peer, metric, value = reading.value, measuredAtMillis = reading.measuredAtMillis,
        status = reading.status)

