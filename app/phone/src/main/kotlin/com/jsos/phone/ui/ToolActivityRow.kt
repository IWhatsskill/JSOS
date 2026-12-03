package com.jsos.phone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsos.core.openclaw.ChatToolRun
import com.jsos.core.openclaw.ChatToolUse
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.Role
import com.jsos.design.phone.JsosPhoneTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

private data class ToolGroup(val messageId: String?, val run: ChatToolRun, val live: Boolean)

/** One compact latest-run disclosure above the composer. Older owned runs stay under their exact answer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolActivityRow(client: OpenClawClient, gateway: String?, sessionKey: String?, messageId: String? = null) {
    if (gateway == null || sessionKey == null) return
    val presentation = remember(client, gateway, sessionKey, messageId) {
        combine(client.messages, client.toolRun, client.currentSessionKey) { rows, live, current ->
            if (current != sessionKey || client.currentGatewayFingerprint != gateway) return@combine null
            val active = live?.takeIf { it.gateway == gateway && it.session == sessionKey && it.calls.isNotEmpty() }
            val latest = rows.lastOrNull()?.takeIf { it.role == Role.Assistant }
            val row = if (messageId == null) latest else rows.firstOrNull { it.id == messageId && it.role == Role.Assistant }
            val work = row?.work?.takeIf { it.gateway == gateway && it.session == sessionKey && it.calls.isNotEmpty() }
            when {
                messageId == null && active != null -> ToolGroup(null, active, !active.ended)
                messageId != null && messageId == latest?.id && active == null -> null
                work != null -> ToolGroup(row.id, work, false)
                else -> null
            }
        }.distinctUntilChanged()
    }
    val group = presentation.collectAsStateWithLifecycle(initialValue = null).value ?: return
    val work = group.run
    val identity = work.runId ?: group.messageId
    var open by remember(gateway, sessionKey, identity) { mutableStateOf(false) }
    var selected by remember(gateway, sessionKey, identity) { mutableStateOf<String?>(null) }
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    val summary = remember(work.calls) {
        work.calls.groupingBy { displayToolName(it.name) }.eachCount().entries.joinToString(", ") { (name, count) ->
            if (count == 1) name else "$name ×$count"
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().clickable { selected = null; open = true }.heightIn(min = 40.dp).padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Tool activity", color = c.mutedStrong, style = t.bodySmall)
        Text(summary, color = c.muted, style = t.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("›", color = c.accentInk)
    }
    if (!open) return
    ModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Werkzeugaktivität", style = t.brand, color = c.text, modifier = Modifier.weight(1f))
                TextButton(onClick = { open = false }) { Text("Schließen") }
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(work.calls, key = { (it.runId.orEmpty() + ":" + it.callId) }) { call ->
                    val id = call.runId.orEmpty() + ":" + call.callId
                    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clickable { selected = if (selected == id) null else id }.heightIn(min = 44.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(displayToolName(call.name), style = t.body, color = c.text, modifier = Modifier.weight(1f))
                            Text(toolStatus(call, group.live), style = t.bodySmall, color = if (call.error == true) c.errorInk else c.muted)
                        }
                        if (selected == id) {
                            call.input?.let { Text("Eingabe", color = c.muted, style = t.bodySmall); SelectionContainer { Text(it, color = c.text, style = t.monoBody) } }
                            Text("Ergebnis", color = c.muted, style = t.bodySmall)
                            SelectionContainer { Text(call.output ?: "Keine Ausgabe vom Gateway übermittelt.", color = c.text, style = t.body) }
                        }
                    }
                }
            }
        }
    }
}

private fun displayToolName(name: String): String =
    name.replace('_', ' ').split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }

private fun toolStatus(call: ChatToolUse, live: Boolean): String =
    when {
        call.status == "blocked" -> "Blockiert"
        call.error == true || call.status == "failed" -> "Fehlgeschlagen"
        call.phase == "result" -> "Beendet"
        live && call.phase in setOf("start", "update") -> "Läuft"
        else -> "Ergebnis offen"
    }
