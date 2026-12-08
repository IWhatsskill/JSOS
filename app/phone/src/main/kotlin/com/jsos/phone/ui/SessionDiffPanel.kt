package com.jsos.phone.ui

import com.jsos.design.localization.uiString
import com.jsos.phone.R
import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.SessionDiffSnapshot
import com.jsos.core.openclaw.diffExcerpt
import com.jsos.core.openclaw.diffLines
import com.jsos.core.openclaw.parseSessionDiff
import com.jsos.design.phone.JsosPhoneTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private data class DiffOwner(val gateway: String?, val session: String?, val agent: String?)

/** The gateway owns the uncommitted workspace snapshot. No local Git or shell fallback. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDiffPanel(
    client: OpenClawClient,
    gateway: String?,
    sessionKey: String?,
    agentId: String?,
    onDismiss: () -> Unit,
    onInsert: (String) -> Unit,
) {
    val opening = remember { DiffOwner(gateway, sessionKey, agentId) }
    var revision by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf<SessionDiffSnapshot?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var selectedFile by remember { mutableIntStateOf(-1) }
    var selectedLine by remember { mutableIntStateOf(-1) }
    var endLine by remember { mutableIntStateOf(-1) }
    var chooseEnd by remember { mutableStateOf(false) }
    var rangeHint by remember { mutableStateOf<String?>(null) }
    var before by remember { mutableStateOf(false) }
    val valid = opening == DiffOwner(gateway, sessionKey, agentId)
    fun sameSession() = valid && gateway != null && sessionKey != null &&
        client.currentGatewayFingerprint == gateway && client.currentSessionKey.value == sessionKey
    LaunchedEffect(valid, revision) {
        snapshot = null
        selectedFile = -1
        selectedLine = -1
        endLine = -1
        chooseEnd = false
        rangeHint = null
        problem = null
        if (!valid) { onDismiss(); return@LaunchedEffect }
        if (!sameSession() || gateway == null || sessionKey == null) {
            problem = "Eine verbundene Sitzung ist erforderlich."
            return@LaunchedEffect
        }
        try {
            val response = client.requestForSession(gateway, sessionKey, "sessions.diff", buildJsonObject {
                put("sessionKey", sessionKey)
                if (!agentId.isNullOrBlank()) put("agentId", agentId)
                put("scope", "uncommitted")
            }, 30_000)
            if (!sameSession() || response == null) {
                problem = "Verbindung oder Sitzung hat gewechselt. Erneut öffnen."
                return@LaunchedEffect
            }
            if (!response.ok || response.payload == null) {
                val reason = response.errorMessage.orEmpty().lowercase()
                problem = when {
                    "unknown method" in reason || "unsupported method" in reason || "not found" in reason && "method" in reason ->
                        "Dieses Gateway unterstützt die Diff-Abfrage nicht."
                    "scope" in reason || "permission" in reason || "forbidden" in reason ->
                        "Das Gateway hat den Zugriff auf diesen Diff verweigert."
                    else -> "Das Gateway liefert keinen Git-Diff" + (response.errorCode?.let { " ($it)." } ?: ".")
                }
                return@LaunchedEffect
            }
            val payload = requireNotNull(response.payload)
            val parsed = withContext(Dispatchers.Default) { parseSessionDiff(payload, sessionKey) }
            if (sameSession()) snapshot = parsed
        } catch (_: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            problem = "Das Gateway hat nicht rechtzeitig geantwortet."
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = "Git-Diff konnte für diese Sitzung nicht geladen werden."
        }
    }
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    val context = LocalContext.current
    val data = snapshot?.takeIf { valid }
    val file = data?.files?.getOrNull(selectedFile)
    val lines = remember(file) { file?.patch?.let(::diffLines).orEmpty() }
    val line = lines.getOrNull(selectedLine)
    val excerpt = remember(file, selectedLine, endLine, before) {
        file?.let { diffExcerpt(it, lines, selectedLine, endLine, before) }
    }
    fun fileList() { selectedFile = -1; selectedLine = -1; endLine = -1; chooseEnd = false; rangeHint = null }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card) {
        BackHandler(enabled = file != null) { fileList() }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Git-Diff", modifier = Modifier.weight(1f), color = c.text, style = t.brand)
                TextButton(onClick = { revision++ }) { Text(uiString(R.string.jsos_core_shell_reload)) }
                TextButton(onClick = onDismiss) { Text(uiString(R.string.jsos_core_shell_close)) }
            }
            if (problem != null || data == null) {
                Text(problem ?: uiString(R.string.jsos_core_shell_loading_changes), modifier = Modifier.padding(vertical = 14.dp), style = t.body, color = c.muted)
            } else if (file == null) {
                val scope = listOfNotNull(data.branch?.let { "Branch $it" }, uiString(R.string.jsos_core_shell_uncommitted), diffCounts(data.additions, data.deletions)).joinToString(" · ")
                Text(scope, style = t.bodySmall, color = c.muted)
                if (data.unavailableReason != null) {
                    Text(uiString(R.string.jsos_core_shell_diff_unavailable, data.unavailableReason.orEmpty()), color = c.warnInk, style = t.bodySmall)
                } else if (data.files.isEmpty()) {
                    Text(uiString(R.string.jsos_core_shell_empty_diff), color = c.muted, style = t.body)
                }
                if (data.truncated) Text(uiString(R.string.jsos_core_shell_snapshot_truncated), color = c.warnInk, style = t.bodySmall)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                    itemsIndexed(data.files) { index, f ->
                        Column(Modifier.fillMaxWidth().clickable { selectedFile = index; selectedLine = -1; before = false }.padding(vertical = 9.dp)) {
                            Text(f.path, color = c.text, style = t.monoBody)
                            Text(listOfNotNull(f.status, diffCounts(f.additions, f.deletions)).joinToString(" · "), color = c.muted, style = t.bodySmall)
                        }
                    }
                }
            } else {
                TextButton(onClick = { fileList() }) { Text(uiString(R.string.jsos_core_shell_files)) }
                Text(file.path, style = t.monoBody, color = c.text)
                if (file.truncated) Text(uiString(R.string.jsos_core_shell_patch_truncated), color = c.warnInk, style = t.bodySmall)
                if (lines.isEmpty()) Text(if (file.binary) uiString(R.string.jsos_core_shell_binary_file) else uiString(R.string.jsos_core_shell_no_patch_lines), color = c.muted)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = if (excerpt == null) 380.dp else 255.dp)) {
                    itemsIndexed(lines) { index, row ->
                        val selectable = row.oldLine != null || row.newLine != null
                        val color = when (row.prefix) { '+' -> c.okInk; '-' -> c.errorInk; '@' -> c.accentInk; else -> c.text }
                        val inRange = selectedLine >= 0 && index in minOf(selectedLine, endLine)..maxOf(selectedLine, endLine)
                        val mark = if (inRange && (if (before) row.oldLine else row.newLine) != null) "› " else "  "
                        val text = if (selectable) "${row.oldLine ?: "·"}  ${row.newLine ?: "·"}  ${row.prefix} ${row.text}" else row.text
                        Text(
                            mark + text,
                            modifier = Modifier.fillMaxWidth().clickable(enabled = selectable) {
                                if (chooseEnd) {
                                    if (diffExcerpt(file, lines, selectedLine, index, before) == null) {
                                        rangeHint = "Wähle die Endzeile auf derselben Seite im selben Abschnitt."
                                    } else {
                                        endLine = index
                                        chooseEnd = false
                                        rangeHint = null
                                    }
                                } else {
                                    selectedLine = index
                                    endLine = index
                                    before = row.newLine == null
                                    rangeHint = null
                                }
                            }.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                            color = color, style = t.monoBody, softWrap = false,
                        )
                    }
                }
                if (line != null && excerpt != null) {
                    Text(rangeHint ?: (if (chooseEnd) uiString(R.string.jsos_core_shell_select_end_line) else "Auswahl: " + excerpt.first + "–" + excerpt.last), style = t.bodySmall, color = c.muted)
                    Row {
                        TextButton(onClick = { chooseEnd = !chooseEnd; rangeHint = null }) { Text(if (chooseEnd) uiString(R.string.jsos_core_shell_cancel) else uiString(R.string.jsos_core_shell_to_line)) }
                        if (diffExcerpt(file, lines, selectedLine, endLine, !before) != null) TextButton(onClick = { before = !before; chooseEnd = false }) {
                            Text(if (before) uiString(R.string.jsos_core_shell_before_side) else uiString(R.string.jsos_core_shell_after_side))
                        }
                    }
                    Row {
                        TextButton(onClick = {
                            if (sameSession()) context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("JSOS Diff", excerpt.text))
                        }) { Text(uiString(R.string.jsos_core_shell_copy)) }
                        TextButton(onClick = {
                            if (sameSession()) { onInsert(excerpt.reference); onDismiss() }
                        }) { Text(uiString(R.string.jsos_core_shell_insert_chat)) }
                    }
                }
            }
        }
    }
}

private fun diffCounts(add: Int?, del: Int?): String? =
    listOfNotNull(add?.let { "+$it" }, del?.let { "−$it" }).joinToString(" ").ifBlank { null }
