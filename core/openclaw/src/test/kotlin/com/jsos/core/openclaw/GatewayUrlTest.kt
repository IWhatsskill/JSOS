package com.jsos.core.openclaw

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GatewayUrlTest {
    @Test
    fun `bare hosts stay cleartext and get the default port`() {
        assertEquals("ws://gateway.local:18789", GatewayUrl.webSocketUrl("gateway.local"))
        assertEquals("ws://gateway.local:9000", GatewayUrl.webSocketUrl("gateway.local:9000", 18789))
        assertEquals("ws://192.0.2.10:18789", GatewayUrl.webSocketUrl(" 192.0.2.10/ "))
        assertTrue(GatewayUrl.isCleartext(GatewayUrl.webSocketUrl("gateway.local")))
    }

    @Test
    fun `full urls are kept and the origin follows the scheme`() {
        assertEquals("wss://example.test:8443/codex", GatewayUrl.webSocketUrl("wss://example.test:8443/codex/"))
        assertEquals("https://example.test:8443", GatewayUrl.originUrl("wss://example.test:8443/codex"))
        assertEquals("http://gateway.local:18789", GatewayUrl.originUrl("ws://gateway.local:18789"))
        assertFalse(GatewayUrl.isCleartext("wss://example.test"))
    }

    @Test
    fun `config derives both urls`() {
        val config = GatewayConfig(host = "gateway.local", token = "secret")
        assertEquals("ws://gateway.local:18789", config.webSocketUrl)
        assertEquals("http://gateway.local:18789", config.originUrl)
    }
}
