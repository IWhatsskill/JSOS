package com.jsos.core.protocol

import kotlinx.serialization.Serializable

/** Only a visible, actively listening glasses chat asks Core for the latest input level. The
 * timestamp is echoed in the response: only the glasses need to know their monotonic clock. */
@Serializable
data class HudMicrophoneRead(val owner: String, val peer: String, val turn: Long, val at: Long) {
    fun matches(core: String, glasses: String, recording: Long): Boolean =
        core.isNotEmpty() && glasses.isNotEmpty() && owner == core && peer == glasses &&
            turn > 0 && turn == recording && at >= 0

    companion object { const val TYPE = "hud.mic.read" }
}

/** Quantized microphone amplitude, never raw samples or transcript. */
@Serializable
data class HudMicrophoneLevel(val request: HudMicrophoneRead, val percent: Int) {
    fun valueFor(active: HudMicrophoneRead, now: Long): Float? =
        if (request == active && percent in 0..100 && now - active.at in 0..LIFETIME_MS) percent / 100f else null

    companion object {
        const val TYPE = "hud.mic.level"
        const val LIFETIME_MS = 240L
    }
}
