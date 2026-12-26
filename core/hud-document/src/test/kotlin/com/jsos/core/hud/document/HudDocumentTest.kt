package com.jsos.core.hud.document

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class HudDocumentTest {
    private val sample =
        HudDocument(
            revision = 3,
            root =
                Panel(
                    children =
                        listOf(
                            StatusStrip(listOf(StatusItem("HUD ONLINE", Tone.OK), StatusItem("LIVE", Tone.LIVE))),
                            TextBlock("Hello from Core", Emphasis.STRONG),
                        ),
                ),
        )

    @kotlinx.serialization.Serializable
    private data class EarlierView(val companion: HudCompanionPhase? = null)

    @kotlinx.serialization.Serializable
    private data class EarlierDocument(val root: HudNode, val view: EarlierView = EarlierView())

    @Test
    fun workModesRemainOptionalAndOlderViewsCanReadTheDocument() {
        val original = HudDocumentJson.encode(sample)
        assertEquals(false, original.contains("workCount") || original.contains("workMode"))
        val earlier = kotlinx.serialization.json.Json { classDiscriminator = "kind"; ignoreUnknownKeys = true }
        for (mode in HudWorkMode.entries) {
            val document = sample.copy(view = sample.view.copy(workMode = mode, workCount = 3))
            val encoded = HudDocumentJson.encode(document)
            assertEquals(document, HudDocumentJson.decode(encoded))
            assertEquals(sample.root, earlier.decodeFromString(EarlierDocument.serializer(), encoded).root)
        }
    }

    @Test
    fun waitStateIsOptionalAndContainsNoTaskArgument() {
        val legacy = HudDocumentJson.encode(sample)
        assertEquals(false, legacy.contains("\"work\""))
        assertEquals(null, HudDocumentJson.decode(legacy).view.work)
        val modern = sample.copy(view = sample.view.copy(work = HudWork.SEARCH, companion = HudCompanionPhase.THINKING))
        val encoded = HudDocumentJson.encode(modern)
        val oldJson = kotlinx.serialization.json.Json {
            classDiscriminator = "kind"
            ignoreUnknownKeys = true
        }
        val oldView = oldJson.decodeFromString(EarlierDocument.serializer(), encoded)
        assertEquals(HudCompanionPhase.THINKING, oldView.view.companion)
        assertEquals(sample.root, oldView.root)
        assertEquals(HudWork.SEARCH, HudDocumentJson.decode(encoded).view.work)
        assertEquals(false, encoded.contains("exec") || encoded.contains("inputDetail"))
    }

    @Test
    fun `round trips through json with a kind discriminator`() {
        val text = HudDocumentJson.encode(sample)

        assertEquals(true, text.contains("\"kind\":\"panel\""), text)
        assertEquals(sample, HudDocumentJson.decode(text))
    }

    @Test
    fun `menu actions are optional on old documents and stable across json`() {
        val legacy =
            HudDocumentJson.codec.decodeFromString(MenuItem.serializer(), """{"label":"CAM","icon":"camera"}""")
        assertEquals(MenuItem("CAM", "camera"), legacy)
        assertEquals(false, HudDocumentJson.codec.encodeToString(MenuItem.serializer(), legacy).contains("actionId"))

        val exitItem = MenuItem("Leave", "stop", actionId = MenuItem.ACTION_EXIT)
        val exit = HudDocument(4, MenuBar(listOf(exitItem), selected = 0))
        val encoded = HudDocumentJson.encode(exit)
        assertEquals(true, encoded.contains("\"actionId\":\"exit\""))
        assertEquals(exit, HudDocumentJson.decode(encoded))
        assertIs<HudValidation.Valid>(exit.validate())
    }

    @Test
    fun `list pin actions survive the wire and old rows have no action`() {
        val old = HudDocumentJson.codec.decodeFromString(ListRow.serializer(), """{"primary":"Photo"}""")
        assertEquals("", old.actionId)
        assertEquals(false, HudDocumentJson.codec.encodeToString(ListRow.serializer(), old).contains("actionId"))

        val row = ListRow("Anpinnen", selected = true, actionId = ListRow.ACTION_CHAT_PIN)
        val menu = HudDocument(1, Panel(listOf(ListPanel("AR TOOLS", listOf(row, old))), outlined = false))
        assertEquals(menu, HudDocumentJson.decode(HudDocumentJson.encode(menu)))
    }

    @Test
    fun `only questions opt into the answer reader and old cards decode normally`() {
        val old = HudDocumentJson.codec.decodeFromString(ListPanel.serializer(), """{"title":"Allow?","rows":[],"alert":true}""")
        assertEquals(false, old.question)
        assertEquals(false, HudDocumentJson.codec.encodeToString(ListPanel.serializer(), old).contains("question"))

        val question = old.copy(title = "Frage", question = true)
        val doc = HudDocument(1, Panel(listOf(question), outlined = false))
        assertEquals(doc, HudDocumentJson.decode(HudDocumentJson.encode(doc)))
    }

    @Test
    fun `a full extension menu carries JSOS and all eleven actions plus EXIT`() {
        val items =
            listOf(MenuItem("JSOS")) + List(11) { MenuItem("ACTION $it") } +
                MenuItem("EXIT", actionId = MenuItem.ACTION_EXIT)
        val document = HudDocument(1, MenuBar(items, selected = 12, pages = listOf(5, 5, 3)))

        assertEquals(13, items.size)
        assertEquals(MenuItem.ACTION_EXIT, items.last().actionId)
        assertIs<HudValidation.Valid>(document.validate())
        assertEquals(document, HudDocumentJson.decode(HudDocumentJson.encode(document)))
    }

    @Test
    fun `accepts a small document`() {
        assertIs<HudValidation.Valid>(sample.validate())
    }

    @Test
    fun `rejects too many nodes`() {
        val wide = HudDocument(1, Panel(List(HudDocumentLimits.MAX_NODES) { TextBlock("x") }))

        assertIs<HudValidation.Invalid>(wide.validate())
    }

    @Test
    fun `rejects nesting deeper than the limit`() {
        var node: HudNode = TextBlock("leaf")
        repeat(HudDocumentLimits.MAX_DEPTH) { node = Panel(listOf(node)) }

        assertIs<HudValidation.Invalid>(HudDocument(1, node).validate())
    }

    @Test
    fun `round trips a conversation document`() {
        val conversation =
            HudDocument(
                revision = 9,
                root =
                    Panel(
                        outlined = false,
                        children =
                            listOf(
                                TopStrip(Pulse.THINK, "[OK] | MAIN | 21:11"),
                                Message("YOU", "What is on my calendar?", MessageKind.RECENT),
                                Message("MAIN", "Two things", MessageKind.STREAMING),
                            ),
                    ),
            )

        val text = HudDocumentJson.encode(conversation)

        assertEquals(true, text.contains("\"kind\":\"message\""), text)
        assertEquals(conversation, HudDocumentJson.decode(text))
        assertIs<HudValidation.Valid>(conversation.validate())
        val long = HudDocument(1, Message("MAIN", "x".repeat(HudDocumentLimits.MAX_TEXT_CHARS + 1)))
        assertIs<HudValidation.Invalid>(long.validate())
    }

    @Test
    fun `settings presentation round trips and older lists keep their default`() {
        val settings = ListPanel(
            "Settings",
            listOf(ListRow("Display", icon = "hud", valueLabel = "Middle", opensSubmenu = true)),
            settings = true,
        )
        val document = HudDocument(1, Panel(listOf(settings), outlined = false))
        assertEquals(document, HudDocumentJson.decode(HudDocumentJson.encode(document)))
        val legacy = HudDocument(2, Panel(listOf(ListPanel("AR", listOf(ListRow("Photo")))), outlined = false))
        assertEquals(legacy, HudDocumentJson.decode(HudDocumentJson.encode(legacy)))
    }

    @Test
    fun `round trips a menu and a list, and bounds both`() {
        val picker =
            HudDocument(
                revision = 4,
                root =
                    Panel(
                        outlined = false,
                        children =
                            listOf(
                                ListPanel(
                                    title = "SESSIONS",
                                    rows =
                                        listOf(
                                            ListRow("Main", "current", selected = true),
                                            ListRow("Review", "2 new"),
                                        ),
                                    hint = "SWIPE SELECT · TAP OPEN · 2XTAP BACK",
                                ),
                                MenuBar(listOf(MenuItem("TALK", "mic"), MenuItem("CAM", "camera")), selected = 1),
                                StagedInput(photos = 1, text = "TAP SEND"),
                            ),
                    ),
            )

        val text = HudDocumentJson.encode(picker)

        assertEquals(true, text.contains("\"kind\":\"menu\""), text)
        assertEquals(true, text.contains("\"kind\":\"list\""), text)
        assertEquals(true, text.contains("\"kind\":\"staged\""), text)
        assertEquals(picker, HudDocumentJson.decode(text))
        assertIs<HudValidation.Valid>(picker.validate())
        val wideMenu = MenuBar(List(HudDocumentLimits.MAX_MENU_ITEMS + 1) { MenuItem("M$it") })
        assertIs<HudValidation.Invalid>(HudDocument(1, wideMenu).validate())
        val longList = ListPanel("SESSIONS", List(HudDocumentLimits.MAX_LIST_ROWS + 1) { ListRow("S$it") })
        assertIs<HudValidation.Invalid>(HudDocument(1, longList).validate())
    }

    @Test
    fun `the view travels only when it differs from the default`() {
        val plain = HudDocumentJson.encode(sample)
        assertEquals(false, plain.contains("\"view\""), plain)

        val large = sample.copy(view = HudView(ViewSize.LARGE, ViewPosition.BOTTOM))
        val text = HudDocumentJson.encode(large)
        assertEquals(true, text.contains("\"view\":{\"size\":\"LARGE\",\"position\":\"BOTTOM\"}"), text)
        assertEquals(large, HudDocumentJson.decode(text))
    }

    @Test
    fun `rejects oversized text`() {
        val huge = HudDocument(1, TextBlock("x".repeat(HudDocumentLimits.MAX_TEXT_CHARS + 1)))

        assertIs<HudValidation.Invalid>(huge.validate())
    }

    @Test
    fun `a card carries its lines above the rows, is an alert, and shows fewer rows`() {
        val card =
            ListPanel(
                title = "EXEC APPROVAL",
                rows = List(8) { ListRow("row $it", selected = it == 0) },
                hint = "TAP confirm",
                lines = listOf("COMMAND", "ls -la"),
                alert = true,
            )
        val document = HudDocument(4, Panel(listOf(card), outlined = false))

        assertIs<HudValidation.Valid>(document.validate())
        assertEquals(card, HudDocumentJson.decode(HudDocumentJson.encode(document)).card)
        assertEquals(HudDocumentLimits.CARD_VISIBLE_ROWS, card.visibleRows().size)
        // A plain list is no card and keeps its old wire form.
        val list = HudDocument(5, Panel(listOf(ListPanel("SESSIONS", listOf(ListRow("main")))), outlined = false))
        assertEquals(null, list.card)
        assertEquals(false, HudDocumentJson.encode(list).contains("lines"))
    }

    @Test
    fun `rejects a card with too many lines or too much text`() {
        fun card(lines: List<String>) = HudDocument(1, Panel(listOf(ListPanel("Q", emptyList(), lines = lines))))

        assertIs<HudValidation.Invalid>(card(List(HudDocumentLimits.MAX_CARD_LINES + 1) { "x" }).validate())
        assertIs<HudValidation.Invalid>(card(listOf("x".repeat(HudDocumentLimits.MAX_TEXT_CHARS + 1))).validate())
    }
}
