package com.jsos.core.protocol

import kotlinx.serialization.Serializable

/** One user-initiated spot reading between this paired Core and Watch link. */
@Serializable
data class WatchPulseRequest(
    val id: String,
    val owner: String,
    val peer: String,
    val stop: Boolean = false,
) {
    fun belongsTo(core: String, watch: String): Boolean =
        id.length in 1..64 && core.isNotBlank() && watch.isNotBlank() && owner == core && peer == watch

    companion object { const val TYPE = "watch.pulse.request" }
}

@Serializable
data class WatchPulseResult(
    val id: String,
    val owner: String,
    val peer: String,
    val status: String,
    val bpm: Int? = null,
    val measuredAtMs: Long = 0L,
) {
    fun matches(request: WatchPulseRequest): Boolean =
        id == request.id && owner == request.owner && peer == request.peer

    companion object { const val TYPE = "watch.pulse.result" }
}
