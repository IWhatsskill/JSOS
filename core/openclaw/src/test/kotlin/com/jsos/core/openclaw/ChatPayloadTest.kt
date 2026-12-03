package com.jsos.core.openclaw

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChatPayloadTest {
    @Test
    fun chatSendKeepsOptionalFieldsAndLegacyAttachmentNames() {
        assertEquals(
            """{"sessionKey":"main","idempotencyKey":"once","message":"Hello"}""",
            chatSendParams("main", "once", "Hello", emptyList(), "glasses-photo", "  ").toString(),
        )
        val jpeg = "/9j/4AAQSkZJRgAB"
        val images = listOf(ImageAttachment(jpeg), ImageAttachment("invalid!", "chosen.webp"))
        for (prefix in listOf("room", "glasses-photo")) {
            val payload = chatSendParams("session", "stable-id", "", images, prefix, " agent ")
            assertEquals(
                Json.parseToJsonElement(
                    """{"sessionKey":"session","agentId":"agent","idempotencyKey":"stable-id","message":"",
                       "attachments":[{"type":"image","mimeType":"image/jpeg","fileName":"$prefix-1.jpg","content":"$jpeg"},
                                      {"type":"image","mimeType":"image/webp","fileName":"chosen.webp","content":"invalid!"}]}""",
                ),
                payload,
            )
        }
    }

    @Test
    fun historyAndStreamTextKeepGatewayBlockOrderAndOmissions() {
        assertNull(chatContentText(null))
        assertNull(chatContentText(Json.parseToJsonElement("null")))
        assertNull(chatContentText(Json.parseToJsonElement("{}")))
        assertEquals("3", chatContentText(Json.parseToJsonElement("3")))
        assertEquals("", chatContentText(Json.parseToJsonElement("[]")))
        val mixed = Json.parseToJsonElement("""[{"type":"text","text":"first"},false,{"type":"image","text":"skip"},{"type":"text","text":" last"}]""")
        assertEquals("first last", chatContentText(mixed))
    }
}
