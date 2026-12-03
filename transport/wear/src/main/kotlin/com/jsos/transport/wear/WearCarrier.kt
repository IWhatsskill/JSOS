package com.jsos.transport.wear

import com.jsos.core.protocol.LinkCarrier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Carries the V2 link between the phone and the watch over the Wear Data Layer. Both sides run
 * the same code: whoever sees the other node first starts greeting, and a frame from the other
 * side counts as proof that it is there. The Data Layer queues nothing for a device that is away,
 * so the carrier looks for the node until it appears instead of failing once.
 */
class WearCarrier(
    private val messaging: WearMessaging,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
    private val lookupIntervalMs: Long = LOOKUP_INTERVAL_MS,
) : LinkCarrier {
    override val name: String = "wear"

    private var listener: LinkCarrier.Listener? = null
    private var peer: String? = null
    private var lookup: Job? = null
    private var peerEpoch = 0L
    private var topologyChanged: Channel<Unit>? = null

    override fun start(listener: LinkCarrier.Listener) {
        this.listener = listener
        messaging.listen { nodeId, bytes ->
            // A frame proves the other side is here, even if the node list was empty a moment ago.
            if (this.listener !== listener || (peer != null && peer != nodeId)) return@listen
            adopt(nodeId)
            this.listener?.onFrame(String(bytes, Charsets.UTF_8))
        }
        val changed = Channel<Unit>(Channel.CONFLATED)
        topologyChanged = changed
        messaging.observeTopology { if (this.listener === listener) changed.trySend(Unit) }
        var lookupNumber = 0L
        lookup =
            scope.launch {
                var fallbackMs = lookupIntervalMs
                while (isActive) {
                    val ticket = ++lookupNumber
                    val epoch = peerEpoch
                    var inlineLookup = true
                    messaging.connectedNodes { found ->
                        if (this@WearCarrier.listener !== listener || ticket != lookupNumber || epoch != peerEpoch) return@connectedNodes
                        if (found.isEmpty()) drop() else if (peer !in found) adopt(found.first())
                        if (epoch != peerEpoch && peer == null && !inlineLookup) changed.trySend(Unit)
                    }
                    inlineLookup = false
                    if (epoch != peerEpoch) fallbackMs = lookupIntervalMs
                    // GMS reports topology changes immediately. Keep a slowly backed-off poll for
                    // older peers, missed callbacks, and devices without working capability notifications.
                    val signalled = withTimeoutOrNull(fallbackMs) { changed.receive() } != null
                    fallbackMs = if (signalled) lookupIntervalMs else (fallbackMs * 2).coerceAtMost(MAX_FALLBACK_MS)
                }
            }
    }

    private fun adopt(nodeId: String) {
        if (peer == nodeId) return
        if (peer != null) drop()
        peer = nodeId
        peerEpoch++
        messaging.wakePeer(nodeId)
        log("wear: peer node found")
        listener?.onUp()
    }

    private fun drop() {
        if (peer == null) return
        peer = null
        peerEpoch++
        log("wear: peer node gone")
        listener?.onDown("the other device is away")
    }

    override fun sendFrame(text: String): Boolean {
        val target = peer ?: return false
        val epoch = peerEpoch
        messaging.send(target, text.toByteArray(Charsets.UTF_8)) { ok ->
            if (!ok && peer == target && peerEpoch == epoch) {
                // Recheck promptly even when the idle fallback is at its longest interval.
                drop()
                topologyChanged?.trySend(Unit)
            }
        }
        return true
    }

    override fun stop() {
        topologyChanged = null
        lookup?.cancel()
        lookup = null
        listener = null
        peer = null
        messaging.stopListening()
    }

    private companion object {
        /** How often the carrier looks for the other device; the watch comes and goes. */
        const val LOOKUP_INTERVAL_MS = 5_000L
        const val MAX_FALLBACK_MS = 60_000L
    }
}
