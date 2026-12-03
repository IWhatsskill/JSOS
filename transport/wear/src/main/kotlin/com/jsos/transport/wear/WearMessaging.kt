package com.jsos.transport.wear

/**
 * The bit of the Wear Data Layer the link needs. Kept as an interface so the carrier holds no
 * Android types and runs in plain JVM tests; [PlayWearMessaging] is the real one.
 */
interface WearMessaging {
    /** Ids of the nodes reachable right now; empty when the other device is away. */
    fun connectedNodes(onResult: (List<String>) -> Unit)

    fun send(
        nodeId: String,
        bytes: ByteArray,
        onResult: (Boolean) -> Unit,
    )

    /** Receives what the other device sent on the link path. */
    fun listen(onMessage: (nodeId: String, bytes: ByteArray) -> Unit)

    /** Cold-start hint only. The receiver accepts no commands on this path. */
    fun wakePeer(nodeId: String) = Unit

    /** A companion became reachable or went away. Carrier always rechecks the full capability list. */
    fun observeTopology(onChanged: () -> Unit) = Unit

    fun stopListening()

    companion object {
        /** One path for the whole link; the envelope inside says what a frame means. */
        const val LINK_PATH = "/jsos/v2/link"
        const val WAKE_PATH = "/jsos/v2/wake"
    }
}
