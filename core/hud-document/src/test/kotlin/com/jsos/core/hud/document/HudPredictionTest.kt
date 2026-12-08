package com.jsos.core.hud.document

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class HudPredictionTest {
    @Test
    fun chatToolsCanOpenLocallyWithoutSkippingStagedInput() {
        val tools = MenuBar(listOf(MenuItem("Photo analysis", "photo-analysis",
            actionId = MenuItem.ACTION_PHOTO_ANALYSIS)), selected = 0)
        val message = Message("Agent", "A short answer.")
        val view = HudView(menuStyle = HudMenuStyles.ROKID, chatTools = tools)
        val chat = HudDocument(1, Panel(listOf(message), outlined = false), view)
        val expanded = requireNotNull(HudPrediction.swipe(chat, 1, null))
        assertEquals(tools, HudPrediction.menuOf(expanded))

        val draft = StagedInput(1)
        val withDraft = chat.copy(root = Panel(listOf(message, draft), outlined = false))
        val focused = requireNotNull(HudPrediction.swipe(withDraft, 1, null))
        assertEquals(null, HudPrediction.menuOf(focused))
        assertEquals(draft.entryIndex, (focused.root as Panel).children.filterIsInstance<StagedInput>().single().selected)
    }

    private val strip = TopStrip(Pulse.READY, "[OK] | MAIN | 12:00")
    private val entry = Message("MAIN", "Hallo", MessageKind.RECENT)
    private val boxes = listOf("CAM", "MIC", "AR", "SIZE", "MORE", "CMD", "SESS").map { MenuItem(it) }
    private val menu = MenuBar(boxes, selected = 0, pages = listOf(3, 4))

    private fun doc(vararg nodes: HudNode) = HudDocument(3, Panel(outlined = false, children = listOf(*nodes)))

    private fun HudDocument.menu() = (root as Panel).children.filterIsInstance<MenuBar>().singleOrNull()

    private fun HudDocument.staged() = (root as Panel).children.filterIsInstance<StagedInput>().singleOrNull()

    private fun HudDocument.list() = (root as Panel).children.filterIsInstance<ListPanel>().single()

    @Test
    fun `the menu moves over both pages and leaves upwards as Core does`() {
        val onAr = HudPrediction.swipe(doc(strip, entry, menu.copy(selected = 2)), 1, null)!!
        assertEquals(3, onAr.menu()!!.selected)
        assertEquals(
            listOf("SIZE", "MORE", "CMD", "SESS"),
            onAr
                .menu()!!
                .page()
                .first
                .map { it.label },
        )
        assertEquals(0, onAr.menu()!!.page().second)

        // At the last box nothing moves; forward out of the first box the menu goes.
        val last = doc(strip, entry, menu.copy(selected = 6))
        assertEquals(last, HudPrediction.swipe(last, 1, null))
        assertNull(HudPrediction.swipe(doc(strip, entry, menu), -1, null)!!.menu())

        // With photos waiting, up out of the menu lands on SEND.
        val row = StagedInput(photos = 2)
        val up = HudPrediction.swipe(doc(strip, entry, row, menu), -1, null)!!
        assertNull(up.menu())
        assertEquals(2, up.staged()!!.selected)
    }

    @Test
    fun `the input row moves, leaves upwards and opens the menu it saw last`() {
        val onSend = doc(strip, entry, StagedInput(photos = 2, selected = 2))
        assertEquals(1, HudPrediction.swipe(onSend, -1, menu)!!.staged()!!.selected)
        assertEquals(
            -1,
            HudPrediction.swipe(doc(strip, StagedInput(photos = 2, selected = 0)), -1, menu)!!.staged()!!.selected,
        )

        val below = HudPrediction.swipe(onSend, 1, menu)!!
        assertEquals(0, below.menu()!!.selected)
        assertEquals(-1, below.staged()!!.selected)
        assertNull(HudPrediction.swipe(onSend, 1, null), "no menu seen yet: wait for Core")
    }

    @Test
    fun `a listening preview is not a SEND target, but photos remain selectable`() {
        val preview = StagedInput(photos = 0, text = "partial", listening = true)
        val chat = doc(strip, entry, preview)
        assertEquals(-1, preview.entryIndex)
        val opened = HudPrediction.swipe(chat, 1, menu)!!
        assertEquals(0, opened.menu()!!.selected)
        assertEquals(-1, HudPrediction.swipe(opened, -1, menu)!!.staged()!!.selected)
        assertNull(HudPrediction.swipe(chat.copy(view = HudView(menuStyle = HudMenuStyles.ROKID)), 1, menu))
        val photo = HudPrediction.swipe(doc(strip, entry, preview.copy(photos = 1)), 1, menu)!!
        assertEquals(0, photo.staged()!!.selected)
        assertEquals(0, photo.staged()!!.lastIndex)
        assertEquals(0, HudPrediction.swipe(photo, 1, menu)!!.menu()!!.selected)
    }

    @Test
    fun `a list moves within its rows and shows seven around the selection`() {
        val rows = List(12) { ListRow("Row $it", selected = it == 5) }
        val moved = HudPrediction.swipe(doc(ListPanel("COMMANDS", rows)), 1, null)!!.list()
        assertEquals(6, moved.rows.indexOfFirst { it.selected })
        assertEquals((3..9).map { "Row $it" }, moved.visibleRows().map { it.primary })

        val top = doc(ListPanel("THINK", List(3) { ListRow("L$it", selected = it == 0) }))
        assertEquals(top, HudPrediction.swipe(top, -1, null))
        assertEquals(listOf("L0", "L1", "L2"), top.list().visibleRows().map { it.primary })
    }

    @Test
    fun `double taps close and open as Core does, a list and the conversation wait for Core`() {
        val content = doc(strip, entry)
        assertEquals(0, HudPrediction.toggle(content, menu)!!.menu()!!.selected)
        assertNull(HudPrediction.toggle(content, null))
        assertEquals(2, HudPrediction.toggle(doc(strip, StagedInput(photos = 2)), menu)!!.staged()!!.selected)

        val open = doc(strip, entry, menu.copy(selected = 4))
        assertNull(HudPrediction.toggle(open, menu), "in the menu the double tap asks Core whether to exit")
        assertEquals(content, HudPrediction.back(open))
        assertNull(HudPrediction.back(content), "the ring's double tap talks in the conversation")
        assertNull(HudPrediction.toggle(doc(ListPanel("OPTIONS", listOf(ListRow("A", selected = true)))), menu))
        assertNull(HudPrediction.swipe(content, -1, menu), "at its top the conversation asks Core for more")
        assertEquals(0, HudPrediction.swipe(content, 1, menu)!!.menu()!!.selected, "at its end on down into the menu")
    }

    @Test
    fun `launcher gestures predict repeated full turns and returning home without leaving a stale menu`() {
        val home = doc(MenuBar(boxes, selected = -1, launcher = true)).copy(view = HudView(menuStyle = HudMenuStyles.ROKID))
        assertEquals(false, HudPrediction.inConversation(home))
        assertEquals(home, HudPrediction.swipe(home, -1, menu))
        var shown = HudPrediction.swipe(home, 1, menu)!!
        assertEquals(0, shown.menu()!!.selected)
        for (step in listOf(-1, 1)) {
            repeat(boxes.size * 3) { count ->
                shown = HudPrediction.swipe(shown, step, menu)!!
                assertEquals(((count + 1) * step).mod(boxes.size), shown.menu()!!.selected)
            }
        }
        assertEquals(home, HudPrediction.back(shown))
        assertEquals(home, HudPrediction.toggle(shown, menu))
        val chat = doc(strip, entry).copy(view = home.view)
        assertNull(HudPrediction.toggle(chat, menu))
        assertNull(HudPrediction.swipe(chat, 1, menu))
    }

    @Test
    fun `menu pages must add up`() {
        assertIs<HudValidation.Invalid>(doc(menu.copy(pages = listOf(3, 3))).validate())
        assertIs<HudValidation.Valid>(doc(menu).validate())
        assertEquals(boxes to 1, MenuBar(boxes, selected = 1).page())
    }
}
