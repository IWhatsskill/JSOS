package com.jsos.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role as UiRole
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsos.core.openclaw.ChatToolRun
import com.jsos.core.openclaw.ChatToolUse
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.Role
import com.jsos.core.openclaw.ToolOutcome
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.uiLocale
import com.jsos.design.localization.toolString
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.phone.R
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

private data class ToolGroup(val run: ChatToolRun, val live: Boolean)

/** A running group has one temporary position. Completed groups belong to their exact reply. */
@Composable
fun ToolActivityRow(
    client: OpenClawClient,
    gateway: String?,
    sessionKey: String?,
    messageId: String? = null,
) {
    if (gateway == null || sessionKey == null) return
    key(client, gateway, sessionKey, messageId) {
        val presentation = remember {
            combine(client.messages, client.toolRun, client.currentSessionKey) { rows, live, current ->
                if (current != sessionKey || client.currentGatewayFingerprint != gateway) return@combine null
                val active = live?.takeIf { it.gateway == gateway && it.session == sessionKey && it.calls.isNotEmpty() }
                if (messageId == null) return@combine active?.let { ToolGroup(it, !it.ended) }
                val work = rows.firstOrNull { it.id == messageId && it.role == Role.Assistant }?.work
                work?.takeIf {
                    it.gateway == gateway && it.session == sessionKey && it.calls.isNotEmpty() &&
                        (active == null || active.runId == null || active.runId != it.runId)
                }?.let { ToolGroup(it, false) }
            }.distinctUntilChanged()
        }
        val group = presentation.collectAsStateWithLifecycle(initialValue = null).value
        if (group != null) key(group.run.runId) { ToolDisclosure(group.run, group.live) }
    }
}

private const val INITIAL_CALLS = 5

@Composable
internal fun ToolDisclosure(run: ChatToolRun, live: Boolean) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    var open by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf(false) }
    val calls = run.calls
    if (calls.isEmpty()) return
    val totals = remember(calls, live) { calls.groupingBy { it.outcome(live) }.eachCount() }
    val warning = totals.keys.any { it == ToolOutcome.FAILED || it == ToolOutcome.BLOCKED }
    val summary = mutableListOf<String>()
    if (!live) {
        val duration = run.replyDurationMs
        if (duration != null) {
            summary += toolString(R.string.tool_elapsed) + " " + durationText(duration)
        } else {
            run.toolSpanMs?.let { summary += toolString(R.string.tool_span) + " " + durationText(it) }
        }
    }
    for (state in listOf(ToolOutcome.FAILED, ToolOutcome.BLOCKED, ToolOutcome.SKIPPED, ToolOutcome.STOPPED, ToolOutcome.UNKNOWN, ToolOutcome.RUNNING)) {
        totals[state]?.let { summary += "$it " + toolString(state.label()).replaceFirstChar { ch -> ch.lowercaseChar() } }
    }
    val breakdown = remember(calls) {
        calls.groupingBy { it.name.replace('_', ' ').replaceFirstChar { ch -> ch.uppercaseChar() } }
            .eachCount().entries.joinToString(" · ", limit = 3, truncated = "…") { (name, count) ->
                if (count == 1) name else "$name ×$count"
            }
    }
    val activity = toolString(R.string.tool_activity)
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = UiRole.Button) {
                open = !open
                if (!open) all = false
            }.heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(JsosIcons.List, null, Modifier.size(17.dp), tint = if (warning) c.errorInk else c.mutedStrong)
            Column(Modifier.weight(1f)) {
                Text("$activity · ${calls.size}", color = c.mutedStrong, style = t.bodySmall)
                if (!open) {
                    Text(breakdown, color = c.muted, style = t.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (summary.isNotEmpty()) {
                    Text(summary.joinToString(" · "), color = if (warning) c.errorInk else c.muted, style = t.bodySmall)
                }
            }
            Icon(if (open) JsosIcons.ChevronDown else JsosIcons.ChevronRight, null, Modifier.size(18.dp), tint = c.accentInk)
        }
        if (open) {
            val shown = if (all) calls else calls.take(INITIAL_CALLS)
            for (call in shown) {
                key(call.runId, call.callId) { CallRow(call, live) }
            }
            if (shown.size < calls.size) {
                TextButton(onClick = { all = true }) { Text(toolString(R.string.tool_all, calls.size)) }
            }
        }
    }
}

@Composable
private fun CallRow(call: ChatToolUse, live: Boolean) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    var expanded by remember { mutableStateOf(false) }
    val state = call.outcome(live)
    val warning = state == ToolOutcome.FAILED || state == ToolOutcome.BLOCKED
    val label = toolString(state.label())
    val time = call.durationMs?.let { durationText(it) }
    val name = call.name.replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
    Row(
        Modifier.fillMaxWidth().clickable(role = UiRole.Button) { expanded = !expanded }
            .heightIn(min = 44.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(call.icon(), null, Modifier.size(17.dp), tint = if (warning) c.errorInk else c.mutedStrong)
        Text(name, Modifier.weight(1f), color = c.text, style = t.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            if (time == null) label else "$label · $time",
            style = t.bodySmall,
            color = if (warning) c.errorInk else c.mutedStrong,
        )
        Icon(if (expanded) JsosIcons.ChevronDown else JsosIcons.ChevronRight, null, Modifier.size(16.dp), tint = c.muted)
    }
    if (expanded) {
        Column(
            Modifier.fillMaxWidth().background(c.card, RoundedCornerShape(12.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            call.input?.let {
                Text(toolString(R.string.tool_input), color = c.mutedStrong, style = t.bodySmall)
                SelectionContainer { Text(it, color = c.text, style = t.monoBody) }
            }
            Text(toolString(R.string.tool_output), color = c.mutedStrong, style = t.bodySmall)
            val output = call.output ?: if (state == ToolOutcome.RUNNING) label else toolString(R.string.tool_no_output)
            SelectionContainer { Text(output, color = c.text, style = t.body) }
        }
    }
}

private fun ChatToolUse.icon() =
    when (name.lowercase()) {
        "exec", "shell", "terminal", "bash", "exec_command" -> JsosIcons.Terminal
        "read", "read_file", "open_file", "file_read", "cat" -> JsosIcons.Eye
        "write", "edit", "write_file", "edit_file", "apply_patch", "patch" -> JsosIcons.Compose
        "search", "web_search", "file_search", "grep", "find", "rg" -> JsosIcons.Search
        "web_fetch", "fetch", "browser" -> JsosIcons.Link
        "sessions_spawn", "subagents" -> JsosIcons.Layers
        "memory_search", "memory_get" -> JsosIcons.Brain
        else -> JsosIcons.Gear
    }

internal fun ToolOutcome.label(): Int =
    when (this) {
        ToolOutcome.RUNNING -> R.string.tool_running
        ToolOutcome.DONE -> R.string.tool_finished
        ToolOutcome.FAILED -> R.string.tool_failed
        ToolOutcome.SKIPPED -> R.string.tool_skipped
        ToolOutcome.BLOCKED -> R.string.tool_blocked
        ToolOutcome.STOPPED -> R.string.tool_stopped
        ToolOutcome.UNKNOWN -> R.string.tool_unknown
    }

@Composable
private fun durationText(ms: Long): String =
    if (ms < 1000) "${ms}ms" else String.format(uiLocale().takeUnless { it.language == "de" } ?: java.util.Locale.ENGLISH, "%.1fs", ms / 1000.0)
