package com.jsos.core.openclaw

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.UUID

internal data class HistoryRow(
    val role: Role,
    val content: String,
    val timestamp: Long?,
    val calls: List<ChatToolUse>,
    val gatewayMessageId: String? = null,
    val truncated: Boolean = false,
    val runId: String? = null,
    val images: List<ReplyImage> = emptyList(),
)

internal fun JsonObject.historyMessageId(): String? =
    objectOrNull("__openclaw").string("id") ?: string("id")

internal fun JsonObject.historyTextTruncated(text: String): Boolean {
    val metadata = objectOrNull("__openclaw")
    return (metadata.boolean("truncated") && metadata.string("truncatedField") == null) ||
        text.lineSequence().any { it.trim() == "...(truncated)..." }
}

internal fun parseHistory(payload: JsonObject?): List<HistoryRow> {
    val rows = payload.arrayOrNull("messages").orEmpty()
    val work = historicalToolOwners(rows, payload.arrayOrNull("activity").orEmpty())
    val ids = HashSet<String>()
    return rows.mapIndexedNotNull { index, element ->
        val obj = element as? JsonObject ?: return@mapIndexedNotNull null
        val role = when (obj.string("role")) {
            "user" -> Role.User
            "assistant" -> Role.Assistant
            else -> return@mapIndexedNotNull null
        }
        val images = if (role == Role.Assistant) replyImages(obj) else emptyList()
        val text = chatContentText(obj["content"]).orEmpty()
        if (text.isEmpty() && images.isEmpty()) return@mapIndexedNotNull null
        val id = obj.historyMessageId()
        if (id != null && !ids.add(id)) return@mapIndexedNotNull null
        HistoryRow(role, text, obj.long("timestamp"), work[index].orEmpty(), id, obj.historyTextTruncated(text),
            obj.string("runId") ?: obj.objectOrNull("__openclaw").string("runId"), images)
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
    val byGatewayId = previous.filter { it.gatewayMessageId != null }.associateBy { it.gatewayMessageId }
    val timed = previous.groupBy { Triple(it.role, it.content, it.timestamp) }.mapValues { ArrayDeque(it.value) }
    val byText = previous.groupBy { it.role to it.content }.mapValues { ArrayDeque(it.value) }
    val used = mutableSetOf<String>()
    fun match(queue: ArrayDeque<ChatMessage>?, remoteId: String?): ChatMessage? {
        while (true) {
            val row = queue?.removeFirstOrNull() ?: return null
            if (remoteId != null && row.gatewayMessageId != null && remoteId != row.gatewayMessageId) continue
            if (used.add(row.id)) return row
        }
    }

    // Reserve exact times before matching a missing timestamp by occurrence.
    val identified = parsed.map { row ->
        row.gatewayMessageId?.let(byGatewayId::get)?.takeIf { it.role == row.role && used.add(it.id) }
    }
    val exact = parsed.mapIndexed { i, row ->
        identified[i] ?: row.timestamp?.let { match(timed[Triple(row.role, row.content, it)], row.gatewayMessageId) }
    }
    val previews = parsed.mapIndexed { i, row ->
        if (exact[i] != null || !row.truncated || row.timestamp == null) null else {
            val prefix = row.content.substringBefore("...(truncated)...").trimEnd()
            previous.singleOrNull {
                (row.gatewayMessageId == null || it.gatewayMessageId == null || it.gatewayMessageId == row.gatewayMessageId) &&
                    it.role == row.role && !it.truncated && it.timestampKnown && it.timestamp == row.timestamp &&
                    prefix.isNotEmpty() && it.content.startsWith(prefix)
            }?.takeIf { used.add(it.id) }
        }
    }
    return parsed.mapIndexed { i, row ->
        val same = exact[i] ?: previews[i] ?: if (row.timestamp == null) match(byText[row.role to row.content], row.gatewayMessageId) else null
        // Never borrow a picture from an unrelated answer with identical text.
        val images = when {
            row.images.isNotEmpty() -> row.images
            same == null -> emptyList()
            row.gatewayMessageId != null && same.gatewayMessageId == row.gatewayMessageId -> same.images
            row.gatewayMessageId == null && row.runId != null && same.replyRunId == row.runId -> same.images
            else -> emptyList()
        }
        val previousWork = same?.work?.takeIf { old ->
            old.gateway == gateway && old.session == key &&
                (row.runId == null || old.runId == row.runId)
        }
        val work = row.calls.takeIf { it.isNotEmpty() }?.let {
            val run = it.mapNotNull(ChatToolUse::runId).distinct().singleOrNull()
            val old = previousWork?.takeIf { run != null && it.runId == run }
            val calls = if (old == null) it else {
                val known = old.calls.associateBy { call -> call.callId }
                it.map { call ->
                    val before = known[call.callId]?.takeIf { previous -> call.runId == run && previous.runId == run }
                    call.copy(
                        startedAtMs = call.startedAtMs ?: before?.startedAtMs,
                        endedAtMs = call.endedAtMs ?: before?.endedAtMs,
                        reportedDurationMs = call.reportedDurationMs ?: before?.reportedDurationMs,
                    )
                }
            }
            ChatToolRun(gateway, key, run, calls, ended = true, runStartMs = old?.runStartMs, runEndMs = old?.runEndMs)
        }
        val adoptText = !row.truncated || same == null || same.truncated ||
            (row.gatewayMessageId == null && !same.content.startsWith(row.content.substringBefore("...(truncated)...").trimEnd()))
        val text = if (adoptText) row.content else requireNotNull(same).content
        same?.copy(
            content = text, work = work ?: previousWork, timestampKnown = row.timestamp != null,
            gatewayMessageId = row.gatewayMessageId ?: same.gatewayMessageId, truncated = adoptText && row.truncated,
            replyRunId = row.runId ?: same.replyRunId, images = images,
        ) ?: ChatMessage(
            UUID.randomUUID().toString(), row.role, text, row.timestamp ?: clock(),
            timestampKnown = row.timestamp != null, work = work, gatewayMessageId = row.gatewayMessageId, truncated = row.truncated, replyRunId = row.runId, images = images,
        )
    }
}
