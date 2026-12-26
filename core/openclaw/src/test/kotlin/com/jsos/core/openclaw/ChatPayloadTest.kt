package com.jsos.core.openclaw

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChatPayloadTest {
    @Test
    fun onlyInternalImageLinesDisappearAndParagraphsSurviveReload() {
        val raw = "Erster Absatz.\n\nMEDIA:/example/folder/preview.png\n\nLetzter Absatz."
        val image = ReplyImage(null, "sample-picture")
        val row = HistoryRow(Role.Assistant, raw, 10, emptyList(), "reported", images = listOf(image))
        val first = reuseHistoryIds(listOf(row), emptyList(), "demo", "one") { 1L }
        val again = reuseHistoryIds(listOf(row), first, "demo", "one") { 2L }.single()
        assertEquals(first.single().id, again.id)
        assertEquals(raw, again.content)
        assertEquals(listOf(image), again.images)
        assertEquals("Erster Absatz.\n\nLetzter Absatz.", again.presentedText("Bild nicht verfügbar"))
        assertEquals("Erster Absatz.\n\nLetzter Absatz.", again.presentedText())
        assertEquals("", again.copy(content = "MEDIA: /example/photo.JPEG").presentedText("missing"))
        assertEquals("Ende", again.copy(content = "MEDIA:/example/img.png\r\n\r\nEnde").presentedText())
        assertEquals("Anfang", again.copy(content = "Anfang\n\nMEDIA:/example/img.png").presentedText())
    }

    @Test
    fun ordinaryLinksUserTextAndCodeRemainLiteral() {
        val image = "MEDIA:/example/folder/preview.png"
        val examples = listOf(
            "https://example.test/preview.png",
            "MEDIA:https://example.test/preview.png",
            "MEDIA:/example/report.pdf",
            "~~~text\n$image\n~~~",
            "    $image",
            "Beispiel: $image",
            "![Bild](https://example.test/preview.png)",
        )
        for (text in examples) {
            assertEquals(text, ChatMessage("id", Role.Assistant, text, 1L).presentedText("missing"))
        }
        assertEquals(image, ChatMessage("id", Role.User, image, 1L).presentedText("missing"))
    }

    @Test
    fun streamingAndFailedImageDoNotExposeLocalFileNames() {
        val message = ChatMessage("id", Role.Assistant, "Vorher\nMEDIA:/example/private", 1L)
        assertEquals("Vorher", message.presentedText("missing", streaming = true))
        val failed = message.copy(content = message.content + ".webp\nNachher")
        assertEquals("Vorher\nmissing\nNachher", failed.presentedText("missing"))
        assertEquals("Vorher\nNachher", failed.presentedText())
    }

    @Test
    fun pictureOnlyHistoryAndTextWithPicturesKeepTheRightAttachments() {
        val history = Json.parseToJsonElement(
            """{"messages":[
                {"role":"assistant","id":"a","content":[{"type":"image","omitted":true,"artifactId":"picture-a"}]},
                {"role":"assistant","id":"b","content":[{"type":"text","text":"Here"},{"type":"image","source":{"type":"base64","media_type":"image/png","data":"AQID"}}]},
                {"role":"assistant","id":"c","content":[{"type":"text","text":"Here"},{"type":"image_url","image_url":{"url":"data:image/jpeg;base64,BAUG"}}]},
                {"role":"assistant","id":"d","content":[{"type":"image","url":"https://example.invalid/a.png"}]},
                {"role":"toolResult","id":"e","content":[{"type":"image","data":"Bw==" }]}
            ]}""",
        ) as kotlinx.serialization.json.JsonObject
        val rows = parseHistory(history)
        assertEquals(3, rows.size)
        assertEquals(listOf("", "Here", "Here"), rows.map { it.content })
        assertEquals("picture-a", rows.first().images.single().artifactId)
        val first = reuseHistoryIds(rows, emptyList(), "gw", "chat") { 1L }
        val again = reuseHistoryIds(rows.reversed(), first, "gw", "chat") { 2L }
        assertEquals(first.map { it.id }.reversed(), again.map { it.id })
        assertEquals("BAUG", again.first().images.single().data)
        assertEquals("AQID", again[1].images.single().data)
        assertEquals("ReplyImage", again.first().images.single().toString())
        val unrelated = rows[1].copy(gatewayMessageId = "other", images = emptyList())
        assertEquals(emptyList(), reuseHistoryIds(listOf(unrelated), first, "gw", "chat") { 3L }.single().images)
    }

    @Test
    fun invalidImagesDoNotTurnIntoArbitraryUrlRequests() {
        assertNull(decodeReplyImage("invalid!"))
        val origin = "wss://example.test/team"
        val path = "/api/chat/media/outgoing/demo?mediaTicket=test-only"
        assertEquals("https://example.test/team$path", replyTicketUrl(origin, path))
        for (invalid in listOf(
            "https://example.invalid$path", "//example.invalid$path", "/other?mediaTicket=x",
            path.substringBefore('?'), path + "#frag", path.replace("demo", "../other"),
            path.replace("demo", "%2e%2e/session"), path + "&mediaTicket=duplicate",
        )) assertNull(replyTicketUrl(origin, invalid))
    }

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
