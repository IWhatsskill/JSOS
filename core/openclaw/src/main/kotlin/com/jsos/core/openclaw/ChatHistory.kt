package com.jsos.core.openclaw

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.UUID

internal data class HistoryRow(val role: Role, val content: String, val timestamp: Long?, val calls: List<ChatToolUse>)

internal fun parseHistory(payload: JsonObject?): List<HistoryRow> {
    val rows = payload.arrayOrNull("messages").orEmpty()
    val work = historicalToolOwners(rows, payload.arrayOrNull("activity").orEmpty())
    return rows.mapIndexedNotNull { index, element ->
        val obj = element as? JsonObject ?: return@mapIndexedNotNull null
        val role = when (obj.string("role")) {
            "user" -> Role.User
            "assistant" -> Role.Assistant
            else -> return@mapIndexedNotNull null
        }
        val text = chatContentText(obj["content"])?.takeIf { it.isNotEmpty() } ?: return@mapIndexedNotNull null
        HistoryRow(role, text, obj.long("timestamp"), work[index].orEmpty())
    }
}

/** Both history and live replies use the gateway's string or typed-text-block formats. */
internal fun chatContentText(content: JsonElement?): String? =
    when (content) {
        is JsonPrimitive -> content.contentOrNull
        is JsonArray -> content.joinToString("") { block ->
            val obj = block as? JsonObject
            if (obj.string("type") == "text") obj.string("text").orEmpty() else ""
        }
        else -> null
    }

/** Preserve each matching row's identity, including separate occurrences of the same words. */
internal fun reuseHistoryIds(
    parsed: List<HistoryRow>,
    previous: List<ChatMessage>,
    gateway: String,
    key: String,
    clock: () -> Long,
): List<ChatMessage> {
    val timed = previous.groupBy { Triple(it.role, it.content, it.timestamp) }.mapValues { ArrayDeque(it.value) }
    val byText = previous.groupBy { it.role to it.content }.mapValues { ArrayDeque(it.value) }
    val used = mutableSetOf<String>()
    fun match(queue: ArrayDeque<ChatMessage>?): ChatMessage? {
        while (true) {
            val row = queue?.removeFirstOrNull() ?: return null
            if (used.add(row.id)) return row
        }
    }

    // Reserve exact times before matching a missing timestamp by occurrence.
    val exact = parsed.map { row -> row.timestamp?.let { match(timed[Triple(row.role, row.content, it)]) } }
    return parsed.mapIndexed { i, row ->
        val same = exact[i] ?: if (row.timestamp == null) match(byText[row.role to row.content]) else null
        val work = row.calls.takeIf { it.isNotEmpty() }?.let {
            ChatToolRun(gateway, key, it.mapNotNull(ChatToolUse::runId).distinct().singleOrNull(), it)
        }
        same?.copy(work = work ?: same.work, timestampKnown = row.timestamp != null)
            ?: ChatMessage(UUID.randomUUID().toString(), row.role, row.content, row.timestamp ?: clock(), timestampKnown = row.timestamp != null, work = work)
    }
}
