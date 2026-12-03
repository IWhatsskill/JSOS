package com.jsos.core.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Version of the Core <-> companion (HUD, Watch) wire protocol carried by every [Envelope]. */
@Serializable
data class ProtocolVersion(
    val major: Int,
    val minor: Int,
) {
    companion object {
        /**
         * JSOS-V2 starts a new major line. 2.x envelopes are not accepted by V2 peers.
         * 3.1: the `menu` input, the `menu` / `list` / `staged` document nodes, the document `view`
         * and `hud.command`.
         */
        val CURRENT = ProtocolVersion(major = 3, minor = 1)
    }
}

/**
 * Wire envelope for Core <-> companion messages.
 *
 * `type` routes to a handler, `seq` is a per-sender monotonic sequence used for ordering and
 * acknowledgements, and `body` carries the typed payload as raw JSON so that unknown message
 * types are skipped instead of crashing the receiver.
 */
@Serializable
data class Envelope(
    val v: ProtocolVersion = ProtocolVersion.CURRENT,
    val type: String,
    val seq: Long,
    val body: JsonElement = JsonObject(emptyMap()),
)

/** JSON codec with the forward-compatibility rules every V2 peer must share. */
object ProtocolJson {
    val codec: Json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }

    fun encode(envelope: Envelope): String = codec.encodeToString(Envelope.serializer(), envelope)

    fun decode(text: String): Envelope = codec.decodeFromString(Envelope.serializer(), text)
}
