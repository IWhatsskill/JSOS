package com.jsos.transport.wear

import android.content.Context
import android.content.pm.PackageManager
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable

/** The Wear Data Layer as Google ships it; the same calls work on the phone and on the watch. */
class PlayWearMessaging(
    context: Context,
    private val log: (String) -> Unit = {},
) : WearMessaging {
    private val appContext = context.applicationContext
    private val messages = Wearable.getMessageClient(appContext)
    private val nodes = Wearable.getNodeClient(appContext)
    private val capabilities = Wearable.getCapabilityClient(appContext)
    private val onWatch = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)
    private val peerCapability = if (onWatch) "jsos_core_v2" else "jsos_watch_v2"
    private var listener: MessageClient.OnMessageReceivedListener? = null
    private var topology: CapabilityClient.OnCapabilityChangedListener? = null

    override fun connectedNodes(onResult: (List<String>) -> Unit) {
        capabilities.getCapability(peerCapability, CapabilityClient.FILTER_REACHABLE)
            .addOnSuccessListener { capability ->
                val installed = capability.nodes.sortedWith(compareByDescending<com.google.android.gms.wearable.Node> { it.isNearby }.thenBy { it.id })
                if (installed.isNotEmpty()) onResult(installed.map { it.id }) else legacyNode(onResult)
            }
            .addOnFailureListener { legacyNode(onResult) }
    }

    private fun legacyNode(onResult: (List<String>) -> Unit) {
        nodes.connectedNodes
            .addOnSuccessListener { found ->
                // Before V2 capability advertisement, only an unambiguous node may receive a greeting.
                onResult(listOfNotNull(found.singleOrNull()?.id))
            }
            .addOnFailureListener {
                log("wear: node lookup failed (${it.javaClass.simpleName})")
                // A failed lookup is not evidence that an already active peer disconnected.
            }
    }

    override fun wakePeer(nodeId: String) {
        if (onWatch) messages.sendMessage(nodeId, WearMessaging.WAKE_PATH, byteArrayOf())
    }

    override fun send(
        nodeId: String,
        bytes: ByteArray,
        onResult: (Boolean) -> Unit,
    ) {
        messages
            .sendMessage(nodeId, WearMessaging.LINK_PATH, bytes)
            .addOnSuccessListener { onResult(true) }
            .addOnFailureListener {
                log("wear: send failed (${it.javaClass.simpleName})")
                onResult(false)
            }
    }

    override fun listen(onMessage: (String, ByteArray) -> Unit) {
        stopListening()
        val fresh =
            MessageClient.OnMessageReceivedListener { event: MessageEvent ->
                if (event.path == WearMessaging.LINK_PATH) onMessage(event.sourceNodeId, event.data)
            }
        listener = fresh
        messages.addListener(fresh)
    }

    override fun observeTopology(onChanged: () -> Unit) {
        topology?.let { capabilities.removeListener(it, peerCapability) }
        val fresh = CapabilityClient.OnCapabilityChangedListener { onChanged() }
        topology = fresh
        capabilities.addListener(fresh, peerCapability)
            .addOnFailureListener { log("wear: capability notifications unavailable") }
    }

    override fun stopListening() {
        topology?.let { capabilities.removeListener(it, peerCapability) }
        topology = null
        listener?.let { messages.removeListener(it) }
        listener = null
    }
}
