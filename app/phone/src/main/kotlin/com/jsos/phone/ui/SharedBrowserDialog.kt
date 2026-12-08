package com.jsos.phone.ui

import com.jsos.design.localization.uiString
import com.jsos.phone.R
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.design.phone.JsosPhoneTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun SharedBrowserDialog(
    client: OpenClawClient,
    sessionKey: String,
    onInsert: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val current by client.currentSessionKey.collectAsStateWithLifecycle()
    val connection by client.connectionState.collectAsStateWithLifecycle()
    val gateway = remember(client, sessionKey) { client.currentGatewayFingerprint }
    if (gateway == null || current != sessionKey || gateway != client.currentGatewayFingerprint || connection !is ConnectionState.Connected) {
        Dialog(onDismissRequest = onDismiss) {
            Surface { Column(Modifier.padding(16.dp)) {
                Text(uiString(R.string.jsos_core_shell_browser_needs_session))
                TextButton(onClick = onDismiss) { Text(uiString(R.string.jsos_core_shell_close)) }
            } }
        }
        return
    }
    key(gateway, sessionKey) { BrowserPanel(client, gateway, sessionKey, onInsert, onDismiss) }
}

@Composable
private fun BrowserPanel(client: OpenClawClient, gateway: String, session: String, onInsert: (String) -> Unit, onDismiss: () -> Unit) {
    val api = remember(client, gateway, session) { SharedBrowserGateway(session) { method, params ->
        client.requestForSession(gateway, session, method, params, timeoutMs = 45_000)
    } }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var widgets by remember { mutableStateOf(emptyList<BrowserWidget>()) }
    var selected by remember { mutableStateOf<BrowserWidget?>(null) }
    var target by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf<SharedPage?>(null) }
    var picture by remember { mutableStateOf<BrowserPicture?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var streamError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var inputDocument by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<BrowserElement?>(null) }
    var seq by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }

    fun available() = client.currentGatewayFingerprint == gateway && client.currentSessionKey.value == session
    fun runAction(block: suspend () -> Unit) {
        if (busy || !available()) return
        busy = true
        error = null
        scope.launch {
            try { block() } catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) { if (available()) error = browserError(e) }
            finally { busy = false }
        }
    }
    suspend fun refresh(w: BrowserWidget, t: String) {
        val n = ++seq
        val next = api.page(w, t)
        if (!available() || selected != w || target != t || n != seq) return
        if (page?.documentKey != next.documentKey || picked !in next.elements) picked = null
        page = next
    }
    suspend fun activate(w: BrowserWidget) {
        val t = api.open(w)
        if (!available()) return
        selected = w
        target = t
        page = null
        picture = null
        picked = null
        streamError = null
        address = ""
        input = ""
        refresh(w, t)
    }
    LaunchedEffect(api) { runAction { widgets = api.discover() } }
    LaunchedEffect(selected, target, retry, lifecycle) {
        val w = selected ?: return@LaunchedEffect
        val t = target ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                streamError = null
                val ticket = api.stream(w, t)
                browserPictures(client, gateway, session, ticket).collect { frame ->
                    if (available() && selected == w && target == t) picture = frame
                }
                streamError = "Livebild beendet."
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { streamError = "Livebild nicht verfügbar. Der Seiteninhalt kann weiter angezeigt werden." }
            finally { picture = null }
        }
    }
    LaunchedEffect(selected, target, lifecycle) {
        val w = selected ?: return@LaunchedEffect
        val t = target ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (available()) {
                delay(5_000)
                if (!busy) {
                    try { refresh(w, t); error = null } catch (cancelled: CancellationException) { throw cancelled }
                    catch (e: Exception) { page = null; picked = null; error = browserError(e) }
                }
            }
        }
    }

    val w = selected
    val t = target
    val view = page
    val frame = picture
    fun act(block: suspend (BrowserWidget, String) -> Unit) {
        if (w != null && t != null) runAction { block(w, t); refresh(w, t) }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxWidth(0.98f).fillMaxHeight(0.94f), color = JsosPhoneTheme.colors.card) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(uiString(R.string.jsos_core_shell_chat_browser), modifier = Modifier.weight(1f), style = JsosPhoneTheme.typography.cardTitle)
                    TextButton(onClick = onDismiss) { Text(uiString(R.string.jsos_core_shell_close)) }
                }
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (busy) Text("Gateway-Anfrage läuft …")
                    error?.let { Text(it, color = JsosPhoneTheme.colors.errorInk) }
                    if (w == null || t == null) {
                        Text(uiString(R.string.jsos_core_shell_tab_in_session), style = JsosPhoneTheme.typography.sectionLabel)
                        if (!busy && error == null && widgets.isEmpty()) Text(uiString(R.string.jsos_core_shell_no_shared_tab))
                        widgets.forEach { widget ->
                            OutlinedButton(enabled = !busy, onClick = { runAction { activate(widget) } }) { Text(widget.label) }
                        }
                        OutlinedTextField(value = address, onValueChange = { address = it }, singleLine = true,
                            label = { Text(uiString(R.string.jsos_core_shell_start_address)) }, modifier = Modifier.fillMaxWidth())
                        Button(enabled = !busy && browserHttpUrl(address) != null, onClick = {
                            runAction {
                                val created = api.create(address)
                                widgets = widgets + created
                                activate(created)
                            }
                        }) { Text(uiString(R.string.jsos_core_shell_share_tab)) }
                        TextButton(enabled = !busy, onClick = { runAction { widgets = api.discover() } }) { Text(uiString(R.string.jsos_core_shell_refresh_tabs)) }
                    } else {
                        Text(w.label, style = JsosPhoneTheme.typography.sectionLabel)
                        val currentUrl = browserDisplayUrl(frame?.url.orEmpty()).ifBlank { view?.url.orEmpty() }
                        SelectionContainer { Text(currentUrl, style = JsosPhoneTheme.typography.bodySmall) }
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton(enabled = !busy, onClick = { act { widget, _ -> api.history(widget, true) } }) { Text(uiString(R.string.jsos_core_shell_back)) }
                            TextButton(enabled = !busy, onClick = { act { widget, _ -> api.history(widget, false) } }) { Text(uiString(R.string.jsos_core_shell_forward)) }
                            TextButton(enabled = !busy, onClick = { act { _, _ -> retry++ } }) { Text(uiString(R.string.jsos_core_shell_refresh)) }
                            TextButton(enabled = !busy, onClick = {
                                seq++; selected = null; target = null; picture = null; page = null; address = ""; input = ""
                                runAction { widgets = api.discover() }
                            }) { Text(uiString(R.string.jsos_core_shell_tabs)) }
                        }
                        if (frame != null) {
                            Image(
                                bitmap = frame.bitmap.asImageBitmap(),
                                contentDescription = uiString(R.string.jsos_core_shell_shared_tab_image),
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxWidth().aspectRatio(frame.bitmap.width.toFloat() / frame.bitmap.height)
                                    .pointerInput(w, t, frame.width, frame.height, frame.url) {
                                        var atPress: BrowserPicture? = null
                                        detectTapGestures(onPress = { atPress = picture }) { point ->
                                            val shown = atPress ?: return@detectTapGestures
                                            val x = (point.x / size.width * shown.width).toInt().coerceIn(0, shown.width - 1)
                                            val y = (point.y / size.height * shown.height).toInt().coerceIn(0, shown.height - 1)
                                            act { widget, id ->
                                                val fresh = api.page(widget, id)
                                                check(fresh.documentKey == browserDocumentKey(shown.url) && shown.stillShowsTap(picture, x, y)) {
                                                    "Die Seite hat sich geändert. Bitte neu auswählen."
                                                }
                                                api.clickFrame(widget, x, y)
                                            }
                                        }
                                    },
                            )
                        } else {
                            Text(streamError ?: "Livebild wird angefordert …", style = JsosPhoneTheme.typography.bodySmall)
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton(enabled = !busy, onClick = { act { widget, _ -> api.scroll(widget, false) } }) { Text(uiString(R.string.jsos_core_shell_scroll_up)) }
                            TextButton(enabled = !busy, onClick = { act { widget, _ -> api.scroll(widget, true) } }) { Text(uiString(R.string.jsos_core_shell_scroll_down)) }
                        }
                        OutlinedTextField(value = address, onValueChange = { address = it }, singleLine = true,
                            label = { Text(uiString(R.string.jsos_core_shell_new_address)) }, modifier = Modifier.fillMaxWidth())
                        TextButton(enabled = !busy && browserHttpUrl(address) != null, onClick = {
                            act { widget, _ -> api.navigate(widget, address); address = "" }
                        }) { Text(uiString(R.string.jsos_core_shell_open_shared_tab)) }
                        val document = frame?.url?.let(::browserDocumentKey) ?: view?.documentKey
                        OutlinedTextField(value = input, onValueChange = {
                            input = it.take(8000)
                            inputDocument = document
                        }, label = { Text(uiString(R.string.jsos_core_shell_focused_input_text)) }, modifier = Modifier.fillMaxWidth())
                        TextButton(enabled = !busy && input.isNotBlank() && document != null && inputDocument == document, onClick = {
                            act { widget, id ->
                                check(api.page(widget, id).documentKey == inputDocument) { "Die Seite hat sich geändert. Bitte neu auswählen." }
                                api.insertText(widget, input)
                                input = ""
                            }
                        }) { Text(uiString(R.string.jsos_core_shell_insert_page)) }
                        if (view != null && (frame == null || view.documentKey == browserDocumentKey(frame.url))) {
                            if (view.title.isNotBlank()) Text(view.title, style = JsosPhoneTheme.typography.cardTitle)
                            Text(uiString(R.string.jsos_core_shell_page_entries), style = JsosPhoneTheme.typography.sectionLabel)
                            view.elements.forEach { item ->
                                TextButton(enabled = !busy, onClick = { picked = item }) {
                                    Text((if (picked == item) "✓ " else "") + item.label)
                                }
                            }
                            if (picked != null && picked?.role != "heading") {
                                TextButton(enabled = !busy, onClick = {
                                    val item = picked ?: return@TextButton
                                    act { widget, id ->
                                        val fresh = api.page(widget, id)
                                        check(fresh.documentKey == view.documentKey && item in fresh.elements) { "Die Seite hat sich geändert. Bitte neu auswählen." }
                                        api.click(widget, item)
                                    }
                                }) { Text(uiString(R.string.jsos_core_shell_open_entry)) }
                            }
                            Button(enabled = !busy && view.url.isNotBlank(), onClick = {
                                runAction {
                                    val fresh = api.page(w, t)
                                    check(fresh.documentKey == view.documentKey) { "Die Seite hat sich geändert. Bitte neu auswählen." }
                                    val item = picked
                                    check(item == null || item in fresh.elements) { "Der Eintrag hat sich geändert." }
                                    if (available()) {
                                        onInsert(listOf("Gemeinsamer Browser · Dashboard: " + w.name, fresh.title, fresh.url, item?.label.orEmpty()).filter { it.isNotBlank() }.joinToString("\n"))
                                        onDismiss()
                                    }
                                }
                            }) { Text(uiString(R.string.jsos_core_shell_page_context_to_draft)) }
                        }
                    }
                }
            }
        }
    }
}

private fun browserError(e: Exception): String =
    if (e is IllegalStateException || e is IllegalArgumentException) {
        e.message?.takeIf { it in KNOWN_BROWSER_ERRORS } ?: "Browserzugriff fehlgeschlagen. Bitte Verbindung und Gateway-Berechtigung prüfen."
    } else {
        "Browserzugriff fehlgeschlagen. Bitte Verbindung und Gateway-Berechtigung prüfen."
    }

private val KNOWN_BROWSER_ERRORS = setOf(
    "Für diesen Browser fehlt die Gateway-Berechtigung.", "Das Gateway bietet diesen Browserzugang derzeit nicht an.",
    "Das Gateway konnte die Browseraktion nicht ausführen.", "Kein aktiver Browser-Tab.", "Der gemeinsame Tab ist geschlossen.",
    "Die Seite hat sich geändert. Bitte neu auswählen.", "Der Eintrag hat sich geändert.",
    "Bitte eine HTTP- oder HTTPS-Adresse ohne Zugangsdaten eingeben.", "Verbindung oder Sitzung gewechselt.",
)
