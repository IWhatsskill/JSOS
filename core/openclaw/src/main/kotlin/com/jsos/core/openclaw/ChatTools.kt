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
    val startedAtMs: Long? = null,
    val endedAtMs: Long? = null,
    val reportedDurationMs: Long? = null,
) {
    val durationMs: Long?
        get() {
            if (phase != "result") return null
            reportedDurationMs?.takeIf { it >= 0 }?.let { return it }
            val start = startedAtMs ?: return null
            val end = endedAtMs ?: return null
            return (end - start).takeIf { start > 0 && end >= start }
        }

    fun outcome(live: Boolean): ToolOutcome =
        when {
            status == "blocked" -> ToolOutcome.BLOCKED
            status == "skipped" -> ToolOutcome.SKIPPED
            error == true || status in setOf("failed", "error") -> ToolOutcome.FAILED
            status in setOf("aborted", "canceled", "cancelled") -> ToolOutcome.STOPPED
            phase == "result" && status == "unknown" -> ToolOutcome.UNKNOWN
            phase == "result" -> ToolOutcome.DONE
            live && (phase == "start" || phase == "update") -> ToolOutcome.RUNNING
            else -> ToolOutcome.UNKNOWN
        }
}

enum class ToolOutcome { RUNNING, DONE, BLOCKED, SKIPPED, FAILED, STOPPED, UNKNOWN }

data class ChatToolRun(
    val gateway: String,
    val session: String,
    val runId: String?,
    val calls: List<ChatToolUse>,
    val ended: Boolean = false,
    val runStartMs: Long? = null,
    val runEndMs: Long? = null,
) {
    val replyDurationMs: Long?
        get() {
            val start = runStartMs ?: return null
            val end = runEndMs ?: return null
            return (end - start).takeIf { ended && start > 0 && end >= start }
        }

    /** The span of the tool calls, not the sum of overlapping durations. */
    val toolSpanMs: Long?
        get() {
            if (calls.size == 1) return calls.single().durationMs
            if (calls.isEmpty() || calls.any { it.phase != "result" }) return null
            var start = Long.MAX_VALUE
            var end = 0L
            for (call in calls) {
                val from = call.startedAtMs ?: return null
                val to = call.endedAtMs ?: return null
                if (from <= 0 || to < from) return null
                start = minOf(start, from)
                end = maxOf(end, to)
            }
            return end - start
        }
}
/** Only this classification may leave Core, never the input used to determine it. */
enum class WorkKind { THINK, SEARCH, READ, WORK, WRITE, WAIT, ANALYZE }

private val shellSyntax = Regex("""[;&|<>\r\n`$(){}]|\\[\r\n]""")
private val commandWords = Regex("""\s+""")

fun classifyWork(tool: String?, input: String? = null): WorkKind {
    val name = tool?.trim()?.lowercase().orEmpty()
    if (name.isBlank()) return WorkKind.THINK
    return when (name) {
        "search", "web_search", "web.search", "file_search", "memory_search", "search_files", "grep", "rg", "find" -> WorkKind.SEARCH
        "read", "read_file", "open_file", "file_read", "memory_get", "web_fetch", "fetch", "cat" -> WorkKind.READ
        "test", "check", "inspect", "validate", "analyze", "analyse", "verify", "review", "run_tests", "lint", "diagnostics" -> WorkKind.ANALYZE
        "ask_user", "askuser", "approval", "request_approval" -> WorkKind.WAIT
        "exec", "shell", "terminal" -> {
            val command = input.orEmpty()
            if (command.isBlank() || command.length > 4096 || shellSyntax.containsMatchIn(command)) return WorkKind.WORK
            val parts = command.trim().split(commandWords)
            when (parts.first().substringAfterLast('/')) {
                "rg", "grep" -> if (parts.none { it.startsWith("--pre") }) WorkKind.SEARCH else WorkKind.WORK
                "cat" -> WorkKind.READ
                "sed" -> if (parts.getOrNull(1) == "-n" && parts.size > 2 &&
                    parts[2].trim('\'', '"').matches(Regex("""(?:\d+(?:,\d+)?)?p"""))) WorkKind.READ else WorkKind.WORK
                "pytest", "ktlint", "eslint", "shellcheck" -> WorkKind.ANALYZE
                else -> WorkKind.WORK
            }
        }
        else -> WorkKind.WORK
    }
}

fun activeWork(tool: String?, run: ChatToolRun?): WorkKind {
    val active = run?.takeUnless { it.ended }?.calls?.lastOrNull { it.phase != "result" }
    if (active == null || (tool != null && !active.name.equals(tool, true))) return classifyWork(tool)
    return classifyWork(active.name, active.input)
}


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

private fun ChatToolUse.withTiming(source: JsonObject, eventTimeMs: Long? = null): ChatToolUse {
    val stamp = eventTimeMs?.takeIf { it > 0 }
    return copy(
        startedAtMs = source.long("startedAtMs")?.takeIf { it > 0 } ?: stamp?.takeIf { phase == "start" },
        endedAtMs = source.long("endedAtMs")?.takeIf { it > 0 } ?: stamp?.takeIf { phase == "result" },
        reportedDurationMs = source.long("durationMs")?.takeIf { it >= 0 },
    )
}

private fun mergeCall(old: ChatToolUse?, next: ChatToolUse): ChatToolUse {
    if (old == null) return next
    // A replayed start or partial output cannot reopen a finished tool or replace its result.
    if (old.phase == "result" && next.phase in setOf("start", "update")) {
        return old.copy(startedAtMs = old.startedAtMs ?: next.startedAtMs, input = old.input ?: next.input)
    }
    return next.copy(
        name = next.name.ifBlank { old.name },
        phase = if (old.phase == "result") old.phase else next.phase,
        input = next.input ?: old.input,
        output = next.output ?: old.output,
        error = next.error ?: old.error,
        runId = next.runId ?: old.runId,
        status = next.status ?: old.status,
        startedAtMs = old.startedAtMs ?: next.startedAtMs,
        endedAtMs = old.endedAtMs ?: next.endedAtMs,
        reportedDurationMs = next.reportedDurationMs ?: old.reportedDurationMs,
    )
}

internal fun mergeLiveTool(
    previous: ChatToolRun?,
    gateway: String,
    key: String,
    run: String,
    data: JsonObject,
    eventTimeMs: Long? = null,
): ChatToolRun? {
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
    val incoming = ChatToolUse(id, name, if (terminal) "result" else phase, inputDetail(data),
        displayText(data["result"] ?: data["partialResult"] ?: data["output"]), error, run, data.string("status"))
    val next = mergeCall(old, incoming.withTiming(data, eventTimeMs))
    val updated = if (old == null) calls + next else calls.map { if (it.callId == id) next else it }
    return previous?.takeIf { it.gateway == gateway && it.session == key && it.runId == run }
        ?.copy(calls = updated) ?: ChatToolRun(gateway, key, run, updated)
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
            pending[key] = mergeCall(old, ChatToolUse(id, name, if (result) "result" else "recorded", inputDetail(block), if (result) displayText(block["content"] ?: block["result"] ?: block["text"]) else null, status, runKey).withTiming(block))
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
            pending[key] = mergeCall(pending[key], ChatToolUse(id, name, phase, runId = run, status = item.string("status")).withTiming(item))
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
