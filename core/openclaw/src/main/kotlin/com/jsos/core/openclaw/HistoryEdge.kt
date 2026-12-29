package com.jsos.core.openclaw

import kotlinx.serialization.json.JsonObject

/** Resume from the oldest server row, even when the visible page only contained tool events. */
internal data class HistoryEdge(
    val transcript: String? = null,
    val cursor: String? = null,
    val offset: Int? = null,
    val total: Int? = null,
    val more: Boolean = false,
    val paged: Boolean = false,
    val legacyLimit: Int = OpenClawClient.HISTORY_PAGE,
) {
    val anchored: Boolean get() = cursor != null || offset != null

    fun changed(payload: JsonObject): Boolean = payload.boolean("windowReset") ||
        (transcript != null && payload.string("sessionId")?.let { it != transcript } == true)

    fun refreshCount(latest: HistoryEdge): HistoryEdge {
        val delta = if (total != null && latest.total != null) latest.total - total else 0
        return copy(offset = offset?.let { (it + delta).coerceAtLeast(0) }, total = latest.total ?: total)
    }
}

internal fun JsonObject.historyEdge(limit: Int, previous: HistoryEdge? = null): HistoryEdge {
    val cursor = string("olderCursor")
    val count = arrayOrNull("messages").orEmpty().size
    val total = int("totalMessages") ?: previous?.total
    val consumed = int("offset") ?: previous?.offset ?: 0
    val next = int("nextOffset")?.takeIf { it > consumed } ?: if (boolean("hasMore") && count > 0) consumed + count else null
    // An exclusive cursor reply without another cursor is terminal, even if it filled the page.
    val modern = previous?.anchored == true || cursor != null || "nextOffset" in this || "hasMore" in this || "totalMessages" in this
    val more = if (modern) {
        cursor != null || (next != null && ("hasMore" !in this || boolean("hasMore")))
    } else count >= limit && limit < OpenClawClient.HISTORY_MAX
    return HistoryEdge(
        transcript = string("sessionId") ?: previous?.transcript, cursor = cursor, offset = next,
        total = total, more = more, paged = previous != null,
        legacyLimit = if (modern) OpenClawClient.HISTORY_PAGE else limit,
    )
}

/** Never deduplicate by content. Identical replies, even in the same millisecond, can be separate events. */
internal fun prependHistory(
    page: List<ChatMessage>,
    current: List<ChatMessage>,
    exclusive: Boolean,
): List<ChatMessage> {
    val first = current.indexOfFirst { it.followUp == null }.let { if (it < 0) current.size else it }
    val candidates = if (exclusive || first == current.size) page else {
        val anchor = page.indexOfFirst { it.id == current[first].id }
        if (anchor < 0) return current
        page.take(anchor)
    }
    val known = current.mapNotNullTo(HashSet()) { it.gatewayMessageId }
    val local = current.mapTo(HashSet()) { it.id }
    val prefix = candidates.filter { it.id !in local && it.gatewayMessageId?.let(known::add) != false }
    if (prefix.isEmpty()) return current
    if (first == 0) return prefix + current
    val merged = prefix.toMutableList()
    current.take(first).forEach { merged.insertByTime(it) }
    return merged + current.drop(first)
}

/** Live refreshes describe the tail. Keep the older contiguous prefix only across a proven overlap. */
internal fun retainedPrefix(current: List<ChatMessage>, incoming: List<ChatMessage>): List<ChatMessage> {
    if (incoming.isEmpty() || current.isEmpty()) return emptyList()
    val ids = incoming.mapTo(HashSet()) { it.id }
    val overlap = current.indexOfFirst { it.id in ids }
    if (overlap <= 0) return emptyList()
    return current.take(overlap).filter { it.followUp == null }
}
