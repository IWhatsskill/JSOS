package com.jsos.core.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** Ephemeral speaker presentation, scoped to both ends of a negotiated glasses connection. */
@Serializable
data class HudTalkFrame(
    val owner: String,
    val peer: String,
    val sequence: Long,
    val generation: Long,
    val present: Boolean,
    val speaking: Boolean = false,
    val level: Float = 0f,
    val brightness: Float = 0.5f,
    val noisiness: Float = 0f,
) {
    fun resting() = copy(speaking = false, level = 0f, brightness = 0.5f, noisiness = 0f)

    fun valid(): Boolean = owner.length in 1..64 && peer.length in 1..64 && sequence > 0 && generation >= 0 &&
        (present || !speaking) && level in 0f..1f && brightness in 0f..1f && noisiness in 0f..1f

    companion object {
        const val TYPE = "hud.talk.visual"
        fun read(body: JsonElement): HudTalkFrame? =
            runCatching { ProtocolJson.codec.decodeFromJsonElement(serializer(), body) }.getOrNull()?.takeIf { it.valid() }
    }
}

/** Main-thread reducer. Keep the watermark after timeouts so a late frame cannot undo a cut. */
class HudTalkReceiver {
    private var core = ""
    private var hud = ""
    private var lastSequence = 0L
    private var lastGeneration = 0L
    private var lastAt = 0L
    var current: HudTalkFrame? = null
        private set

    fun bind(coreSession: String, hudSession: String) {
        if (core == coreSession && hud == hudSession) return
        core = coreSession
        hud = hudSession
        lastSequence = 0L
        lastGeneration = 0L
        current = null
    }

    fun accept(frame: HudTalkFrame, now: Long): Boolean {
        if (!frame.valid() || frame.owner != core || frame.peer != hud || frame.sequence <= lastSequence || frame.generation < lastGeneration) return false
        lastSequence = frame.sequence
        lastGeneration = frame.generation
        lastAt = now
        current = if (frame.present) frame else null
        return true
    }

    fun expire(now: Long) {
        val frame = current ?: return
        val age = now - lastAt
        if (age >= PRESENT_TIMEOUT_MS) current = null
        else if (frame.speaking && age >= MOUTH_TIMEOUT_MS) current = frame.resting()
    }

    companion object {
        const val MOUTH_TIMEOUT_MS = 180L
        const val PRESENT_TIMEOUT_MS = 2200L
    }
}
