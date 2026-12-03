package com.jsos.phone.ui

import com.jsos.core.openclaw.GatewayFrame
import com.jsos.core.openclaw.arrayOrNull
import com.jsos.core.openclaw.boolean
import com.jsos.core.openclaw.objectOrNull
import com.jsos.core.openclaw.string
import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal data class BrowserWidget(val name: String, val instance: String, val label: String)
internal data class BrowserElement(val ref: String, val role: String, val label: String)
internal data class SharedPage(val url: String, val title: String, val elements: List<BrowserElement>, val documentKey: String)
internal data class BrowserTicket(val path: String, val target: String)

internal fun browserHttpUrl(text: String): String? =
    runCatching { URI(text.trim()) }.getOrNull()?.takeIf {
        it.scheme?.lowercase() in setOf("https", "http") && !it.host.isNullOrBlank() && it.userInfo == null && text.length <= 4096
    }?.toASCIIString()

/** Page context is an explicit user action; remove query credentials and fragments from the draft. */
internal fun browserDocumentKey(raw: String): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8)))

internal fun browserDisplayUrl(raw: String): String {
    val safe = browserHttpUrl(raw) ?: return ""
    return safe.substringBefore('#').substringBefore('?')
}

internal class SharedBrowserGateway(
    private val session: String,
    private val request: suspend (String, JsonObject) -> GatewayFrame.Response?,
) {
    private var canonical = session

    private suspend fun call(method: String, params: JsonObject): JsonObject {
        val reply = request(method, params) ?: error("Verbindung oder Sitzung gewechselt.")
        if (!reply.ok) {
            val reason = reply.errorMessage.orEmpty().lowercase()
            error(
                when {
                    "scope" in reason || "denied" in reason || "forbidden" in reason -> "Für diesen Browser fehlt die Gateway-Berechtigung."
                    "unknown" in reason || "not found" in reason || "not available" in reason -> "Das Gateway bietet diesen Browserzugang derzeit nicht an."
                    else -> "Das Gateway konnte die Browseraktion nicht ausführen."
                },
            )
        }
        return reply.payload ?: error("Unvollständige Browserantwort.")
    }

    private fun widgets(board: JsonObject): List<BrowserWidget> {
        val owner = board.string("sessionKey") ?: error("Board ohne Sitzungszuordnung.")
        if (session.startsWith("agent:") && owner != session) error("Dieses Board gehört zu einer anderen Sitzung.")
        canonical = owner
        val rows = board.arrayOrNull("widgets") ?: error("Das Gateway hat keine Widgetliste geliefert.")
        return rows.mapNotNull {
            val row = it as? JsonObject ?: return@mapNotNull null
            if (row.string("contentKind") != "plugin" || row.string("pluginKind") != "browser:dashboard") return@mapNotNull null
            val name = row.string("name") ?: return@mapNotNull null
            val instance = row.string("instanceId") ?: return@mapNotNull null
            BrowserWidget(name, instance, row.string("title") ?: name)
        }
    }

    suspend fun discover(): List<BrowserWidget> =
        widgets(call("board.get", buildJsonObject { put("sessionKey", session) }))

    suspend fun create(address: String): BrowserWidget {
        val url = browserHttpUrl(address) ?: error("Bitte eine HTTP- oder HTTPS-Adresse ohne Zugangsdaten eingeben.")
        val name = "jsos-browser-" + UUID.randomUUID().toString().take(12)
        val board = call("board.widget.put", buildJsonObject {
            put("sessionKey", session)
            put("name", name)
            put("title", "JSOS · " + URI(url).host)
            put("content", buildJsonObject {
                put("kind", "plugin")
                put("pluginKind", "browser:dashboard")
                put("props", buildJsonObject { put("url", url) })
            })
        })
        val available = if (board.arrayOrNull("widgets") == null) discover() else widgets(board)
        return available.firstOrNull { it.name == name } ?: error("Browser angelegt, bitte die Liste aktualisieren.")
    }

    private suspend fun scoped(
        widget: BrowserWidget,
        method: String,
        path: String,
        body: JsonObject? = null,
        query: JsonObject? = null,
    ): JsonObject = call("browser.dashboard.request", buildJsonObject {
        put("sessionKey", session)
        put("dashboard", buildJsonObject { put("name", widget.name); put("instanceId", widget.instance) })
        put("method", method)
        put("path", path)
        body?.let { put("body", it) }
        query?.let { put("query", it) }
    })

    suspend fun open(widget: BrowserWidget): String {
        val state = scoped(widget, "POST", "/dashboard", buildJsonObject { put("resume", true) })
        check(state.string("sessionKey") == canonical && state.string("name") == widget.name &&
            state.string("instanceId") == widget.instance && !state.boolean("paused")) { "Browserzuordnung hat sich geändert." }
        return state.objectOrNull("browserTab").string("targetId") ?: error("Kein aktiver Browser-Tab.")
    }

    suspend fun page(widget: BrowserWidget, target: String): SharedPage {
        val tab = scoped(widget, "GET", "/tabs").arrayOrNull("tabs").orEmpty().filterIsInstance<JsonObject>()
            .firstOrNull { it.string("targetId") == target } ?: error("Der gemeinsame Tab ist geschlossen.")
        val snap = scoped(widget, "GET", "/snapshot", query = buildJsonObject {
            put("format", "ai")
            put("compact", "true")
            put("maxChars", "10000")
        })
        check(snap.string("targetId") == target) { "Die Seitenansicht gehört zu einem anderen Tab." }
        val rawUrl = snap.string("url").orEmpty()
        val url = browserDisplayUrl(rawUrl)
        val refs = snap.objectOrNull("refs").orEmpty().mapNotNull { (ref, value) ->
            val obj = value as? JsonObject ?: return@mapNotNull null
            val role = obj.string("role") ?: return@mapNotNull null
            if (role !in setOf("link", "button", "heading", "tab", "menuitem")) return@mapNotNull null
            val label = obj.string("name") ?: return@mapNotNull null
            BrowserElement(ref, role, label.take(240))
        }.take(100)
        val title = if (tab.string("url") == rawUrl) tab.string("title").orEmpty() else ""
        // Form values are not copied from the raw accessibility tree.
        return SharedPage(url, title, refs, browserDocumentKey(rawUrl))
    }

    suspend fun stream(widget: BrowserWidget, target: String): BrowserTicket {
        val stream = scoped(widget, "POST", "/screencast", buildJsonObject { put("maxWidth", 900); put("maxHeight", 1100) })
        check(stream.string("targetId") == target) { "Bildstream gehört zu einem anderen Tab." }
        return BrowserTicket(stream.string("wsPath") ?: error("Kein Bildstream verfügbar."), target)
    }

    suspend fun navigate(widget: BrowserWidget, address: String) {
        val url = browserHttpUrl(address) ?: error("Bitte eine gültige HTTP- oder HTTPS-Adresse eingeben.")
        scoped(widget, "POST", "/navigate", buildJsonObject { put("url", url) })
    }

    suspend fun history(widget: BrowserWidget, back: Boolean) {
        val script = if (back) "() => { history.go(-1); return true; }" else "() => { history.go(1); return true; }"
        // Two fixed operations from the upstream browser panel. Never accept or generate page script.
        scoped(widget, "POST", "/act", buildJsonObject { put("kind", "evaluate"); put("fn", script) })
    }

    suspend fun click(widget: BrowserWidget, element: BrowserElement) {
        require(element.role in setOf("link", "button", "tab", "menuitem")) { "Dieses Element ist nicht anklickbar." }
        scoped(widget, "POST", "/act", buildJsonObject { put("kind", "click"); put("ref", element.ref) })
    }

    suspend fun insertText(widget: BrowserWidget, text: String) {
        require(text.isNotBlank() && text.length <= 8000)
        scoped(widget, "POST", "/act", buildJsonObject { put("kind", "insertText"); put("text", text) })
    }

    suspend fun scroll(widget: BrowserWidget, down: Boolean) {
        scoped(widget, "POST", "/act", buildJsonObject { put("kind", "press"); put("key", if (down) "PageDown" else "PageUp") })
    }

    suspend fun clickFrame(widget: BrowserWidget, x: Int, y: Int) {
        scoped(widget, "POST", "/act", buildJsonObject { put("kind", "clickCoords"); put("x", x); put("y", y) })
    }
}
