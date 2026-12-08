package com.jsos.glasses

import com.jsos.core.hud.document.*
import com.jsos.core.protocol.HudChatPinCommand
import org.junit.Assert.*
import org.junit.Test

class HudChatPinMenuTest {
    private val chat = HudDocument(
        1, Panel(listOf(TopStrip(Pulse.READY, "Connected"), Message("Agent", "Ready")), outlined = false),
        HudView(layout = HudLayouts.ROKID_CHAT, windowId = 12),
    )

    @Test
    fun voicePinRequiresTheSameDisplayedAndCurrentChatOnBothLinkSessions() {
        val pin = HudChatPinCommand("core-session", "glasses-session", 12L, pinned = true)
        val newer = chat.copy(revision = 2L)
        val floating = newer.copy(view = chat.view.copy(layout = HudLayouts.GLANCE))
        val panel = newer.root as Panel
        val menu = newer.copy(root = panel.copy(children = panel.children + MenuBar(listOf(MenuItem("SIZE")))))
        val prompt = newer.copy(root = Panel(listOf(ListPanel("Confirm", listOf(ListRow("Allow")), alert = true))))
        val draft = newer.copy(root = panel.copy(children = panel.children + StagedInput(0, "Pinn den Chat an")))
        val waitingForText = newer.copy(root = panel.copy(children = panel.children + StagedInput(0, listening = true)))
        val empty = newer.copy(root = panel.copy(children = panel.children + StagedInput(0)))
        val photo = newer.copy(root = panel.copy(children = panel.children + StagedInput(1, "Test")))
        val thumbnail = newer.copy(root = panel.copy(children = panel.children + StagedInput(0, "Test", listOf("preview"))))
        val nextWindow = newer.copy(view = newer.view.copy(windowId = 13L))
        val wrongLayout = newer.copy(view = newer.view.copy(layout = HudLayouts.CLASSIC))

        fun accepts(displayed: HudDocument?, current: HudDocument?, request: HudChatPinCommand = pin) =
            HudChatPinMenu.acceptsCommand(request, displayed, current, "core-session", "glasses-session")

        assertTrue(accepts(chat, newer))
        assertTrue(accepts(draft, newer))
        assertTrue(accepts(chat, draft))
        assertTrue(accepts(draft, draft))
        assertTrue(accepts(waitingForText, draft))
        assertTrue(accepts(waitingForText, waitingForText))
        assertFalse(HudChatPinMenu.sameTapTarget(chat, draft))
        assertFalse(HudChatPinMenu.sameTapTarget(chat, waitingForText))
        assertTrue(accepts(floating, floating, pin.copy(pinned = false)))
        assertFalse(accepts(null, newer))
        assertFalse(accepts(chat, null))
        assertFalse(accepts(chat, newer, pin.copy(windowId = 0L)))
        assertFalse(accepts(chat, newer, pin.copy(owner = "old-core")))
        assertFalse(accepts(chat, newer, pin.copy(peer = "old-glasses")))
        for (ineligible in listOf(menu, prompt, empty, photo, thumbnail, nextWindow, wrongLayout)) {
            assertFalse(accepts(chat, ineligible))
            assertFalse(accepts(ineligible, chat))
        }
    }

    @Test
    fun compactPinSelectionRelabelsTheVisibleRailAndItsTemplate() {
        val tools = MenuBar(listOf(
            MenuItem("Anpinnen", "pin", actionId = ListRow.ACTION_CHAT_PIN),
            MenuItem("Apps", "apps"),
            MenuItem("Foto analysieren", "photo-analysis", actionId = MenuItem.ACTION_PHOTO_ANALYSIS),
        ), selected = 0)
        val root = chat.root as Panel
        val open = chat.copy(root = root.copy(children = root.children + tools), view = chat.view.copy(chatTools = tools))
        val decorated = HudChatPinMenu.label(open, pinned = true)
        val displayed = (decorated.root as Panel).children.filterIsInstance<MenuBar>().single()
        assertTrue(HudChatPinMenu.isSelected(open))
        assertTrue(HudChatPinMenu.isSelected(decorated))
        assertTrue(HudChatPinMenu.sameTapTarget(decorated, open))
        assertEquals("Lösen", displayed.items.first().label)
        assertEquals(displayed, decorated.view.chatTools)
        assertEquals("Anpinnen", HudChatPinMenu.label(open, pinned = false).view.chatTools!!.items.first().label)
    }

    @Test
    fun tapNeverTransfersFromDisplayedChatToAnUnseenChoice() {
        val updated = chat.copy(revision = 2,
            root = Panel(listOf(TopStrip(Pulse.THINK, "Connected"), Message("Agent", "More")), outlined = false))
        val row = ListRow("Anpinnen", selected = true, actionId = ListRow.ACTION_CHAT_PIN)
        val menu = chat.copy(revision = 3, root = Panel(listOf(ListPanel("AR TOOLS", listOf(row))), outlined = false))
        val prompt = menu.copy(revision = 4,
            root = Panel(listOf(ListPanel("Confirm", listOf(ListRow("Allow", selected = true)), alert = true)), outlined = false))
        val floating = chat.copy(view = chat.view.copy(layout = HudLayouts.GLANCE))
        val newContents = updated.copy(view = floating.view)
        assertTrue(HudChatPinMenu.sameTapTarget(floating, newContents))
        assertTrue(HudChatPinMenu.sameTapTarget(chat, newContents))
        assertFalse(HudChatPinMenu.sameTapTarget(floating, prompt))
        assertFalse(HudChatPinMenu.sameTapTarget(floating, newContents.copy(view = floating.view.copy(windowId = 13))))
        assertTrue(HudChatPinMenu.sameTapTarget(chat, updated))
        assertFalse(HudChatPinMenu.sameTapTarget(chat, prompt))
        assertFalse(HudChatPinMenu.sameTapTarget(menu, prompt))
        assertFalse(HudChatPinMenu.sameTapTarget(chat, updated.copy(view = chat.view.copy(windowId = 13))))
        assertTrue(HudChatPinMenu.sameTapTarget(HudChatPinMenu.label(menu, true), menu))
        assertTrue(HudChatPinMenu.isSelected(menu))
        assertEquals("Lösen", ((HudChatPinMenu.label(menu, true).root as Panel).children.single() as ListPanel).rows.single().primary)
        assertEquals("Anpinnen", ((menu.root as Panel).children.single() as ListPanel).rows.single().primary)
    }
}
