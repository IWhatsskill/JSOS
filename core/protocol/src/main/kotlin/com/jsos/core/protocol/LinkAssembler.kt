package com.jsos.core.protocol

import java.util.Base64

/**
 * Receiving side of [LinkFramer]: decodes frames, collects chunks per message id and returns the
 * original envelope once every piece is in. Bounded like the 2.x HUD: at most
 * [LinkLimits.MAX_PENDING_MESSAGES] partial messages, [LinkLimits.MAX_CHUNK_COUNT] pieces each,
 * and a partial message older than [LinkLimits.CHUNK_TIMEOUT_MS] is dropped.
 */
class LinkAssembler(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    sealed interface Result {
        data class Complete(
            val envelope: Envelope,
            /** True when the envelope arrived in pieces; the link layer acknowledges those. */
            val chunked: Boolean = false,
        ) : Result

        /** A chunk was stored; more are needed. */
        data object Partial : Result

        data class Rejected(
            val reason: String,
        ) : Result
    }

    private class Pending(
        val total: Int,
        val startedAt: Long,
    ) {
        val pieces = arrayOfNulls<String>(total)
        var received = 0
    }

    private val pending = LinkedHashMap<String, Pending>()

    val pendingCount: Int get() = pending.size

    fun accept(text: String): Result {
        val envelope = runCatching { ProtocolJson.decode(text) }.getOrElse { return Result.Rejected("not an envelope") }
        // A foreign protocol major is handed up as is: the session fails the link on its hello.
        if (envelope.type != LinkTypes.CHUNK) return Result.Complete(envelope)
        val chunk =
            runCatching { ProtocolJson.codec.decodeFromJsonElement(ChunkBody.serializer(), envelope.body) }
                .getOrElse { return Result.Rejected("malformed chunk") }
        return acceptChunk(chunk)
    }

    private fun acceptChunk(chunk: ChunkBody): Result {
        val now = clock()
        evictStale(now)
        if (chunk.id.isEmpty() || chunk.id.length > LinkLimits.MAX_CHUNK_ID_CHARS) return Result.Rejected("chunk id")
        if (chunk.total !in 1..LinkLimits.MAX_CHUNK_COUNT) return Result.Rejected("chunk count ${chunk.total}")
        if (chunk.index !in 0 until chunk.total) return Result.Rejected("chunk index ${chunk.index}")
        if (chunk.data.length > LinkLimits.CHUNK_DATA_CHARS) return Result.Rejected("chunk too long")
        val entry =
            pending[chunk.id] ?: run {
                if (pending.size >= LinkLimits.MAX_PENDING_MESSAGES) {
                    val oldest = pending.keys.first()
                    pending.remove(oldest)
                }
                Pending(total = chunk.total, startedAt = now).also { pending[chunk.id] = it }
            }
        if (entry.total != chunk.total) {
            pending.remove(chunk.id)
            return Result.Rejected("chunk count changed")
        }
        if (entry.pieces[chunk.index] == null) entry.received += 1
        entry.pieces[chunk.index] = chunk.data
        if (entry.received < entry.total) return Result.Partial
        pending.remove(chunk.id)
        val encoded = entry.pieces.joinToString("")
        val decoded =
            runCatching { String(Base64.getDecoder().decode(encoded), Charsets.UTF_8) }
                .getOrElse { return Result.Rejected("chunk payload not base64") }
        if (decoded.toByteArray(Charsets.UTF_8).size > LinkLimits.MAX_MESSAGE_BYTES) {
            return Result.Rejected("message too large")
        }
        val envelope =
            runCatching {
                ProtocolJson.decode(
                    decoded,
                )
            }.getOrElse { return Result.Rejected("chunked payload") }
        return Result.Complete(envelope, chunked = true)
    }

    private fun evictStale(now: Long) {
        val stale = pending.filterValues { now - it.startedAt > LinkLimits.CHUNK_TIMEOUT_MS }.keys
        stale.forEach { pending.remove(it) }
    }
}
