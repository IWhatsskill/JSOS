package com.jsos.phone.core

import com.jsos.core.protocol.LinkState
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.WatchPulseRequest
import com.jsos.core.protocol.WatchPulseResult
import com.jsos.transport.wear.WearLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** Replies only belong to the pair of link sessions and the spot measurement which requested them. */
internal class PhoneWatchPulse(
    private val watch: WearLink,
    private val deliver: (String, Int?, Long, String) -> Unit,
) {
    private var pending: WatchPulseRequest? = null

    fun start(scope: CoroutineScope) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            watch.state.collect { state ->
                val request = pending ?: return@collect
                val peer = (state as? LinkState.Ready)?.peer
                if (peer == null || !request.belongsTo(watch.localSession, peer.session)) {
                    pending = null
                    deliver(request.id, null, 0, "disconnected")
                }
            }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            watch.incoming.collect { frame ->
                if (frame.type != WatchPulseResult.TYPE) return@collect
                val request = pending ?: return@collect
                val peer = (watch.state.value as? LinkState.Ready)?.peer ?: return@collect
                if (peer.surface != "watch" || !peer.watchPulse || !request.belongsTo(watch.localSession, peer.session)) return@collect
                val reply = runCatching { ProtocolJson.codec.decodeFromJsonElement(WatchPulseResult.serializer(), frame.body) }
                    .getOrNull() ?: return@collect
                if (!reply.matches(request)) return@collect
                if (reply.status != "measuring" && reply.status != "open_watch") pending = null
                if (reply.status == "ok" && (reply.bpm?.let { it in 20..300 } != true || System.currentTimeMillis() - reply.measuredAtMs !in -10_000L..45_000L)) {
                    deliver(reply.id, null, 0L, "unavailable")
                } else {
                    deliver(reply.id, reply.bpm.takeIf { reply.status == "ok" }, reply.measuredAtMs, reply.status)
                }
            }
        }
    }

    fun request(id: String, start: Boolean): Boolean {
        val peer = (watch.state.value as? LinkState.Ready)?.peer ?: return false
        if (peer.surface != "watch" || !peer.watchPulse || id.length !in 1..64) return false
        val body = WatchPulseRequest(id, watch.localSession, peer.session, stop = !start)
        val old = pending
        if (!start && old?.id != id) return false
        if (start && old != null && old.id != id && old.belongsTo(watch.localSession, peer.session)) send(old.copy(stop = true))
        pending = if (start) body else null
        return send(body).also { sent -> if (!sent && pending === body) pending = null }
    }

    private fun send(body: WatchPulseRequest) =
        watch.send(WatchPulseRequest.TYPE, ProtocolJson.codec.encodeToJsonElement(WatchPulseRequest.serializer(), body))
}
