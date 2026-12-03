package com.jsos.glasses

import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudValidation
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.ListRow
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.MenuItem
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.hud.document.validate
import com.jsos.core.protocol.Gesture
import com.jsos.core.protocol.HelloBody
import com.jsos.core.protocol.LinkState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudExitMenuTest {
    private val exit = MenuItem("EXIT", "stop", MenuItem.ACTION_EXIT)

    private fun document(
        selected: Int,
        items: List<MenuItem> = listOf(MenuItem("MIC"), exit),
    ) = HudDocument(1, Panel(listOf(MenuBar(items, selected))))

    @Test
    fun singleSelectionOfExplicitExitClosesLocally() {
        assertTrue(HudExitMenu.activatedBy(Gesture.TAP, document(1)))
        assertFalse(HudExitMenu.activatedBy(Gesture.TAP, document(0)))
        assertFalse(HudExitMenu.activatedBy(Gesture.TAP, document(-1)))
    }

    @Test
    fun matchingLabelWithoutActionCannotClose() {
        assertFalse(HudExitMenu.activatedBy(Gesture.TAP, document(0, listOf(MenuItem("EXIT")))))
    }

    @Test
    fun doubleTapHoldAndSwipesDoNotActivateExit() {
        Gesture.entries.filter { it != Gesture.TAP }.forEach {
            assertFalse(HudExitMenu.activatedBy(it, document(1)))
        }
    }

    @Test
    fun aListOrSelectedDraftTakesPrecedenceOverAnOldMenu() {
        val menu = MenuBar(listOf(exit), selected = 0)
        val card = ListPanel("Question", listOf(ListRow("EXIT", selected = true)))
        assertFalse(HudExitMenu.activatedBy(Gesture.TAP, HudDocument(1, Panel(listOf(card, menu)))))
        val draft = StagedInput(photos = 0, text = "Draft", selected = 0)
        assertFalse(HudExitMenu.activatedBy(Gesture.TAP, HudDocument(1, Panel(listOf(draft, menu)))))
    }

    @Test
    fun connectionScreensAlwaysProvideTheLocalExitSelection() {
        val states =
            listOf(
                LinkState.Idle,
                LinkState.Connecting("test"),
                LinkState.Handshaking("test"),
                LinkState.Ready("test", HelloBody("core", "test")),
                LinkState.Down("test", "Phone link dropped"),
                LinkState.Failed("test", "Unavailable"),
            )
        states.forEach {
            val screen = LinkStatusDocument.build(it, "test")
            assertEquals(HudValidation.Valid, screen.validate())
            assertTrue(HudExitMenu.activatedBy(Gesture.TAP, screen))
            assertFalse(HudExitMenu.activatedBy(Gesture.DOUBLE_TAP, screen))
        }
    }
}
