package com.jsos.core.protocol

import kotlinx.serialization.Serializable

@Serializable
data class HudRingMeasure(
    val requestId: String,
    val owner: String,
    val peer: String,
    val metric: String,
    val stop: Boolean = false,
) {
    companion object { const val TYPE = "hud.ring.measure" }

    fun matches(coreSession: String, hudSession: String): Boolean =
        coreSession.isNotBlank() && owner == coreSession && hudSession.isNotBlank() && peer == hudSession &&
            requestId.length in 1..64 && requestId.all { it.isLetterOrDigit() || it == '-' } &&
            (metric == "ring_pulse" || metric == "spo2")
}

@Serializable
data class HudRingResult(
    val requestId: String,
    val owner: String,
    val peer: String,
    val metric: String,
    val value: Int? = null,
    val measuredAtMillis: Long = 0,
    val status: String,
) {
    companion object { const val TYPE = "hud.ring.result" }
}
