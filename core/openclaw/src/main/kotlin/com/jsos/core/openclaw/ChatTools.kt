package com.jsos.core.openclaw

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** A gateway-owned invocation. Unknown result/status is distinct from success and empty output. */
data class ChatToolUse(
    val callId: String,
    val name: String,
    val phase: String,
    val input: String? = null,
    val output: String? = null,
    val error: Boolean? = null,
    val runId: String? = null,
    val status: String? = null,
)

data class ChatToolRun(val gateway: String, val session: String, val runId: String?, val calls: List<ChatToolUse>, val ended: Boolean = false)

private const val DISPLAY_LIMIT = 6000

private fun bounded(value: String?): String? =
    value?.takeIf(String::isNotBlank)?.let { if (it.length <= DISPLAY_LIMIT) it else it.take(DISPLAY_LIMIT) + "\n[… gekürzt]" }

private fun displayText(value: JsonElement?): String? =
    bounded(
        when (value) {
            is JsonPrimitive -> value.contentOrNull
            is JsonArray -> value.mapNotNull { (it as? JsonObject)?.takeIf { block -> block.string("type") == "text" }?.string("text") }.joinToString("\n")
            is JsonObject -> value.string("text") ?: value["content"]?.let(::displayText)
            else -> null
        },
    )

private fun inputDetail(data: JsonObject): String? {
    val args = data.objectOrNull("args") ?: data.objectOrNull("arguments") ?: data.objectOrNull("input") ?: return null
    return bounded(listOf("command", "cmd", "path", "filePath", "query", "description").firstNotNullOfOrNull { args.string(it) })
}

private fun callId(o: JsonObject): String? =
    listOf("toolCallId", "tool_call_id", "toolUseId", "tool_use_id", "callId", "itemId", "id").firstNotNullOfOrNull { o.string(it) }

private fun mergeCall(old: ChatToolUse?, next: ChatToolUse): ChatToolUse =
    next.copy(
        name = next.name.ifBlank { old?.name.orEmpty() },
        phase = if (old?.phase == "result" && next.phase != "result") old.phase else next.phase,
        input = next.input ?: old?.input,
        output = next.output ?: old?.output,
        error = next.error ?: old?.error,
        runId = next.runId ?: old?.runId,
        status = next.status ?: old?.status,
    )

internal fun mergeLiveTool(previous: ChatToolRun?, gateway: String, key: String, run: String, data: JsonObject): ChatToolRun? {
    val phase = data.string("phase") ?: return previous
    if (phase !in setOf("start", "update", "result", "end", "error")) return previous
    val id = callId(data) ?: return previous
    val calls = previous?.takeIf { it.gateway == gateway && it.session == key && it.runId == run }?.calls.orEmpty()
    val old = calls.firstOrNull { it.callId == id }
    if (data.string("kind") == "preamble" || data.boolean("hideFromChannelProgress") || data.boolean("suppressChannelProgress")) {
        return previous?.takeIf { it.gateway == gateway && it.session == key && it.runId == run }?.copy(calls = calls.filterNot { it.callId == id })
    }
    val name = data.string("name") ?: data.string("title") ?: old?.name ?: return previous
    val terminal = phase in setOf("result", "end", "error")
    val error = (data["isError"] as? JsonPrimitive)?.booleanOrNull ?: true.takeIf { phase == "error" }
    val next = mergeCall(old, ChatToolUse(id, name, if (terminal) "result" else phase, inputDetail(data), displayText(data["result"] ?: data["partialResult"] ?: data["output"]), error, run, data.string("status")))
    val updated = if (old == null) calls + next else calls.map { if (it.callId == id) next else it }
    return ChatToolRun(gateway, key, run, updated)
}

/** A tool result is paired by call ID inside its transcript turn. Never guess based on a message's text or time. */
internal fun historicalToolOwners(rows: List<JsonElement>, activity: List<JsonElement> = emptyList()): Map<Int, List<ChatToolUse>> {
    val byEntry = activity.filterIsInstance<JsonObject>().mapNotNull { group ->
        group.string("messageId")?.let { it to group.arrayOrNull("items").orEmpty().filterIsInstance<JsonObject>() }
    }.groupBy({ it.first }, { it.second })
    val owners = mutableMapOf<Int, List<ChatToolUse>>()
    val pending = linkedMapOf<Pair<String?, String>, ChatToolUse>()
    rows.forEachIndexed { index, element ->
        val row = element as? JsonObject ?: return@forEachIndexed
        val role = row.string("role")?.lowercase() ?: return@forEachIndexed
        val meta = row.objectOrNull("__openclaw")
        if (role == "user" || role == "system" || meta.boolean("turnBoundary")) pending.clear()
        if (role !in setOf("assistant", "toolresult", "tool_result", "tool")) return@forEachIndexed
        val run = meta.string("runId") ?: row.string("runId") ?: row.string("run_id") ?: row.objectOrNull("openclawStreamFallback").string("runId")
        val blocks = if (role == "assistant") (row["content"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>() else listOf(row)
        var ownsCall = false
        for (block in blocks) {
            val kind = block.string("type")?.lowercase()
            val result = role != "assistant" || kind in setOf("toolresult", "tool_result", "function_call_output")
            if (!result && kind !in setOf("toolcall", "tool_call", "tooluse", "tool_use", "function_call")) continue
            ownsCall = true
            val id = callId(block) ?: continue
            val runKey = block.string("runId") ?: run
            val match = pending.keys.filter { it.second == id && (runKey == null || it.first == null || it.first == runKey) }.singleOrNull()
            // A standalone tool result outside the visible call/turn does not have a known owner.
            if (result && match == null) continue
            val key = match ?: (runKey to id)
            val old = pending[key]
            val name = block.string("name") ?: block.string("toolName") ?: old?.name ?: continue
            val status = (block["isError"] as? JsonPrimitive)?.booleanOrNull
            pending[key] = mergeCall(old, ChatToolUse(id, name, if (result) "result" else "recorded", inputDetail(block), if (result) displayText(block["content"] ?: block["result"] ?: block["text"]) else null, status, runKey))
        }
        // A canonical activity group belongs only to its exact committed transcript entry.
        val entries = meta.string("id")?.let { byEntry[it]?.singleOrNull() }.orEmpty()
        for (item in entries) {
            val id = callId(item) ?: continue
            val key = pending.keys.filter { it.second == id && (it.first == null || run == null || it.first == run) }
                .singleOrNull() ?: (run to id)
            if (item.string("kind") == "preamble" || item.boolean("hideFromChannelProgress") || item.boolean("suppressChannelProgress")) {
                pending.remove(key)
                continue
            }
            val name = item.string("name") ?: item.string("title") ?: continue
            val phase = if (item.string("phase") == "end") "result" else "recorded"
            pending[key] = mergeCall(pending[key], ChatToolUse(id, name, phase, runId = run, status = item.string("status")))
        }
        if (role == "assistant" && !ownsCall && !displayText(row["content"]).isNullOrBlank() && pending.isNotEmpty()) {
            val runs = pending.values.mapNotNull { it.runId }.distinct()
            if (run != null || runs.size <= 1) {
                val calls = pending.values.filter { call -> call.runId == null || run == null || call.runId == run }
                if (calls.isNotEmpty()) owners[index] = calls.toList()
            }
            pending.clear()
        }
    }
    return owners
}
