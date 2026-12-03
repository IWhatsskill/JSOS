package com.jsos.core.protocol

import kotlinx.serialization.json.JsonElement
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong

/** Per-sender monotonic sequence numbers for [Envelope.seq]. */
class Sequencer(
    start: Long = 0,
) {
    private val counter = AtomicLong(start)

    fun next(): Long = counter.incrementAndGet()

    val last: Long get() = counter.get()
}

/**
 * Turns envelopes into wire frames (strings the carrier can send). An envelope that fits in one
 * frame is sent as is; a larger one becomes [LinkTypes.CHUNK] envelopes that the peer's
 * [LinkAssembler] puts back together. Chunk frames are sized to stay under
 * [LinkLimits.MAX_DIRECT_CHARS] themselves.
 */
class LinkFramer(
    private val sequencer: Sequencer,
    private val chunkId: () -> String = {
        java.util.UUID
            .randomUUID()
            .toString()
            .take(LinkLimits.FRAMER_ID_CHARS)
    },
) {
    sealed interface Framed {
        data class Frames(
            val frames: List<String>,
        ) : Framed

        data class Oversized(
            val bytes: Int,
        ) : Framed
    }

    /** Builds an envelope with the next sequence number. */
    fun envelope(
        type: String,
        body: JsonElement,
    ): Envelope = Envelope(type = type, seq = sequencer.next(), body = body)

    fun frame(envelope: Envelope, directBytes: Int = 0): Framed {
        val text = ProtocolJson.encode(envelope)
        if (text.length <= LinkLimits.MAX_DIRECT_CHARS) return Framed.Frames(listOf(text))
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= directBytes.coerceAtMost(LinkLimits.MAX_MESSAGE_BYTES)) return Framed.Frames(listOf(text))
        if (bytes.size > LinkLimits.MAX_MESSAGE_BYTES) return Framed.Oversized(bytes.size)
        val encoded = Base64.getEncoder().encodeToString(bytes)
        val pieces = encoded.chunked(LinkLimits.CHUNK_DATA_CHARS)
        val id = chunkId().take(LinkLimits.FRAMER_ID_CHARS)
        val frames =
            pieces.mapIndexed { index, piece ->
                val body = ChunkBody(id = id, index = index, total = pieces.size, data = piece)
                ProtocolJson.encode(
                    Envelope(
                        type = LinkTypes.CHUNK,
                        seq = sequencer.next(),
                        body = ProtocolJson.codec.encodeToJsonElement(ChunkBody.serializer(), body),
                    ),
                )
            }
        return Framed.Frames(frames)
    }
}
