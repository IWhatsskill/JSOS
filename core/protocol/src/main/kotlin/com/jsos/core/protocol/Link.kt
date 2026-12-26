package com.jsos.core.protocol

import kotlinx.serialization.Serializable

/**
 * Wire limits for one Core <-> HUD link frame, carried over from JSOS 2.x where they were proven
 * on the glasses: a CXR custom command reliably carries about 420 characters, so anything larger
 * travels as base64 chunks (2.x: 300 data characters; the V2 envelope carries the version, so 280
 * keeps the worst-case chunk frame under the limit). The receiver bounds what it keeps in flight.
 */
object LinkLimits {
    const val MAX_DIRECT_CHARS = 420
    const val CHUNK_DATA_CHARS = 280
    const val FRAMER_ID_CHARS = 8
    const val MAX_MESSAGE_BYTES = 450 * 1024
    const val MAX_CHUNK_COUNT = 2_048
    const val CHUNK_TIMEOUT_MS = 30_000L
    const val MAX_PENDING_MESSAGES = 4
    const val MAX_CHUNK_ID_CHARS = 32
}

/** Envelope types the link layer owns; everything else is handed to the surface. */
object LinkTypes {
    const val CHUNK = "link.chunk"
    const val ACK = "link.ack"
    const val HELLO = "link.hello"

    /**
     * Keeps the Bluetooth link awake while the glasses show something (protocol 3.1): after about
     * a second without traffic it dozes, and the next swipe waited up to half a second for it. The
     * peer drops it; an older peer hands it on and nobody listens for it.
     */
    const val PING = "link.ping"
}

/** Envelope types the surfaces exchange over a link. */
object SurfaceTypes {
    /** Core -> HUD: a `HudDocument` to render (body is the document JSON). */
    const val HUD_DOCUMENT = "hud.document"

    /**
     * Core -> HUD: a `HudPatch`, the next document as the change from the one before (protocol
     * 3.1). Glasses that miss its base ask with [HudInputKinds.SYNC] for the whole document.
     */
    const val HUD_PATCH = "hud.patch"

    /** HUD -> Core: glasses-local input (touchpad, ring, hardware key); body carries `kind`. */
    const val HUD_INPUT = "hud.input"

    /** HUD -> Core: what only the glasses know, e.g. the ring (protocol 3.1); body is `HudStatusBody`. */
    const val HUD_STATUS = "hud.status"

    /** Core -> HUD: something only the glasses can do themselves (protocol 3.1); body carries `kind`. */
    const val HUD_COMMAND = "hud.command"
}

/** One piece of a chunked envelope; [data] is base64 of the UTF-8 encoded original envelope. */
@Serializable
data class ChunkBody(
    val id: String,
    val index: Int,
    val total: Int,
    val data: String,
)

/** Acknowledges the peer's envelope with the given sequence number. */
@Serializable
data class AckBody(
    val seq: Long,
)

/** First envelope on a fresh link; peers refuse each other on a different protocol major. */
@Serializable
data class HelloBody(
    /** `core`, `hud` or `watch`. */
    val surface: String,
    val app: String,
    val protocol: ProtocolVersion = ProtocolVersion.CURRENT,
    /** Random per link attempt; a hello is answered once per peer session, so handshakes end. */
    val session: String = "",
    val talkVisual: String? = null,
    val watchControls: Boolean = false,
    val watchDisplayControl: Boolean = false,
    val scopedPromptInput: Boolean = false,
    val appNotices: Boolean = false,
    val watchPulse: Boolean = false,
    val ringMetrics: Boolean = false,
    val microphoneLevel: Boolean = false,
    val hudActionsV2: Boolean = false,
) {
    fun accepts(other: HelloBody): Boolean = other.protocol.major == protocol.major
}
