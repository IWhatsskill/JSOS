package com.jsos.phone.ui

import com.jsos.core.openclaw.GatewayFrame
import com.jsos.core.openclaw.objectOrNull
import com.jsos.core.openclaw.string
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedBrowserGatewayTest {
    private val session = "agent:main:demo"
    private val widget = BrowserWidget("page", "instance", "Geteilt")
    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject
    private fun ok(data: JsonObject) = GatewayFrame.Response("fixture", true, data, null)

    @Test
    fun onlyListsBoundBrowserWidgetsAndRejectsAnotherSessionsBoard() {
        var owner = session
        val api = SharedBrowserGateway(session) { method, params ->
            assertEquals("board.get", method)
            assertEquals(session, params.string("sessionKey"))
            ok(obj("""{"sessionKey":"$owner","widgets":[{"name":"other","contentKind":"plugin","pluginKind":"other"},{"name":"page","instanceId":"instance","title":"Geteilt","contentKind":"plugin","pluginKind":"browser:dashboard"}]}"""))
        }
        runBlocking { assertEquals(listOf(widget), api.discover()) }
        owner = "agent:other:demo"
        assertThrows(IllegalStateException::class.java) { runBlocking { api.discover() } }
    }

    @Test
    fun snapshotUsesServerBoundTargetAndNeverReturnsFormValues() = runBlocking<Unit> {
        val api = SharedBrowserGateway(session) { method, params ->
            assertEquals("browser.dashboard.request", method)
            assertEquals(session, params.string("sessionKey"))
            assertEquals("instance", params.objectOrNull("dashboard").string("instanceId"))
            assertFalse(params.containsKey("target"))
            assertFalse(params.objectOrNull("query").orEmpty().containsKey("targetId"))
            val result = when (params.string("path")) {
                "/tabs" -> obj("""{"tabs":[{"targetId":"own","title":"Plan","url":"https://example.test/plan?q=privat"}]}""")
                "/snapshot" -> obj("""{"targetId":"own","url":"https://example.test/plan?q=privat","refs":{"e1":{"role":"heading","name":"Agenda"},"e2":{"role":"textbox","name":"Unrelated input","value":"ignored"}}}""")
                else -> error("Unexpected route")
            }
            ok(result)
        }
        val page = api.page(widget, "own")
        assertEquals("https://example.test/plan", page.url)
        assertEquals("Plan", page.title)
        assertEquals(listOf(BrowserElement("e1", "heading", "Agenda")), page.elements)
        assertEquals(browserDocumentKey("https://example.test/plan?q=privat"), page.documentKey)
        assertFalse(page.documentKey == browserDocumentKey("https://example.test/plan?q=anders"))
    }

    @Test
    fun changingSessionOrAccessDenialDoesNotFallbackToAnyHostTab() {
        val attempted = mutableListOf<String>()
        val api = SharedBrowserGateway(session) { name, _ -> attempted += name; null }
        assertThrows(IllegalStateException::class.java) { runBlocking { api.open(widget) } }
        assertEquals(listOf("browser.dashboard.request"), attempted)
        val denied = SharedBrowserGateway(session) { method, _ ->
            assertEquals("browser.dashboard.request", method)
            GatewayFrame.Response("fixture", false, null, buildJsonObject { put("message", "missing scope: operator.write") })
        }
        assertTrue(assertThrows(IllegalStateException::class.java) { runBlocking { denied.open(widget) } }.message.orEmpty().contains("Berechtigung"))
    }

    @Test
    fun rejectsStaleTabAndNonWebAddresses() {
        val api = SharedBrowserGateway(session) { _, _ ->
            ok(obj("""{"sessionKey":"$session","name":"page","instanceId":"retired","browserTab":{"targetId":"other"}}"""))
        }
        assertThrows(IllegalStateException::class.java) { runBlocking { api.open(widget) } }
        assertNull(browserHttpUrl("file:///data/example"))
        assertNull(browserHttpUrl("https://user:pass@example.test/"))
        assertEquals("https://example.test/page", browserDisplayUrl("https://example.test/page?q=private#section"))
    }
}
