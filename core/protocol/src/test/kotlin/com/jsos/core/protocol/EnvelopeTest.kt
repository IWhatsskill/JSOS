package com.jsos.core.protocol

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class EnvelopeTest {
    @Test
    fun `round trips an envelope with a body`() {
        val original =
            Envelope(
                type = "chat.stream",
                seq = 42,
                body = buildJsonObject { put("delta", JsonPrimitive("hello")) },
            )

        val decoded = ProtocolJson.decode(ProtocolJson.encode(original))

        assertEquals(original, decoded)
        assertEquals(ProtocolVersion.CURRENT, decoded.v)
    }

    @Test
    fun `always writes the protocol version on the wire`() {
        val text = ProtocolJson.encode(Envelope(type = "ping", seq = 1))

        assertEquals(true, text.contains("\"v\":{\"major\":3,\"minor\":1}"), text)
    }

    @Test
    fun `ignores unknown keys from newer peers`() {
        val decoded = ProtocolJson.decode("""{"v":{"major":3,"minor":9},"type":"ping","seq":7,"future":true}""")

        assertEquals("ping", decoded.type)
        assertEquals(7, decoded.seq)
        assertEquals(ProtocolVersion(3, 9), decoded.v)
    }
}
