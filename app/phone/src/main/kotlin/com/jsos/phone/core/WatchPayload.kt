package com.jsos.phone.core

import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.WatchMessage
import com.jsos.core.protocol.WatchOption
import com.jsos.core.protocol.WatchSnapshot
import java.security.MessageDigest

/** Keep snapshots below the Wear direct frame limit, including JSON escaping and non-ASCII text. */
internal object WatchPayload {
    const val MAX_BYTES = 76 * 1024
    private const val OPTION_LIMIT = 128
    private const val PREFIX = "watch-id:"

    /** Very long routing IDs get a stable handle; sending a shortened real key would address another chat. */
    fun handle(key: String): String {
        if (key.length <= 160 && !key.startsWith(PREFIX)) return key
        return PREFIX + MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun label(value: String, limit: Int): String {
        if (value.length <= limit) return value
        val end = if (value[limit - 2].isHighSurrogate()) limit - 2 else limit - 1
        return value.take(end) + "…"
    }

    private fun option(row: WatchOption) = WatchOption(handle(row.id), label(row.label, 100), label(row.group, 48), label(row.channel, 40))

    private fun options(rows: List<WatchOption>, selected: String, budget: Int): List<WatchOption> {
        val active = rows.firstOrNull { it.id == selected }
        val candidates = sequence {
            active?.let { yield(it) }
            for (row in rows) if (row.id != selected) yield(row)
        }
        var room = budget
        return buildList {
            for (row in candidates) {
                val safe = option(row)
                val size = ProtocolJson.codec.encodeToString(WatchOption.serializer(), safe).toByteArray().size + 1
                if (size > room || this.size == OPTION_LIMIT) break
                add(safe)
                room -= size
            }
        }
    }

    private fun messageSize(row: WatchMessage) = ProtocolJson.codec.encodeToString(WatchMessage.serializer(), row).toByteArray().size + 1

    private fun messages(rows: List<WatchMessage>, budget: Int): List<WatchMessage> {
        var room = budget
        val kept = mutableListOf<WatchMessage>()
        for (row in rows.asReversed()) {
            val safe = row.copy(id = handle(row.id))
            val cost = messageSize(safe)
            if (cost <= room) {
                kept += safe
                room -= cost
                continue
            }
            var low = 0
            var high = safe.text.length
            var best: WatchMessage? = null
            while (low <= high) {
                val mid = (low + high) / 2
                val start = safe.text.length - mid
                val skip = start + if (safe.text.getOrNull(start)?.isLowSurrogate() == true) 1 else 0
                val shortened = safe.copy(text = "…" + safe.text.substring(skip))
                if (messageSize(shortened) <= room) { best = shortened; low = mid + 1 } else high = mid - 1
            }
            if (best != null) kept += best
            break
        }
        return kept.asReversed()
    }

    fun fit(raw: WatchSnapshot): WatchSnapshot {
        val sessions = options(raw.sessions, raw.currentSession, 16 * 1024)
        val models = options(raw.models, raw.currentModel, 16 * 1024)
        val channels = options(raw.channels, raw.currentChannel, 6 * 1024)
        val base = raw.copy(
            currentSession = handle(raw.currentSession), currentModel = handle(raw.currentModel), currentChannel = handle(raw.currentChannel),
            sessionName = label(raw.sessionName, 100), agentName = label(raw.agentName, 80), modelName = label(raw.modelName, 100),
            output = label(raw.output, 80), transcript = label(raw.transcript, 1200),
            messages = emptyList(), sessions = sessions, models = models, channels = channels,
            moreSessions = sessions.size < raw.sessions.size, moreModels = models.size < raw.models.size, moreChannels = channels.size < raw.channels.size,
        )
        // Include all metadata and catalog bytes. Reserve fixed overhead for the messages array
        // and for the surrounding link envelope, which is not part of this serialization.
        val baseBytes = ProtocolJson.codec.encodeToString(WatchSnapshot.serializer(), base).toByteArray().size
        return base.copy(messages = messages(raw.messages, (MAX_BYTES - baseBytes - 256).coerceAtLeast(0)))
    }
}
