package com.jsos.glasses

import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.ListRow
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.MenuItem
import com.jsos.core.hud.document.Panel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class HudRingWindowTest {
    private val menu = MenuBar(listOf(MenuItem("Chat"), MenuItem("Einstellungen")), selected = 0)
    private val document = HudDocument(1, Panel(listOf(menu)), HudView(windowId = 4))

    @Test
    fun aRedrawKeepsTheRingTarget() {
        assertEquals(document.ringWindow("core", "hud"), document.copy(revision = 2).ringWindow("core", "hud"))
    }

    @Test
    fun aWindowConnectionOrMenuSelectionChangeInvalidatesTheTap() {
        val started = document.ringWindow("core", "hud")
        assertNotEquals(started, document.ringWindow("other", "hud"))
        assertNotEquals(started, document.ringWindow("core", "restarted"))
        assertNotEquals(started, document.copy(view = HudView(windowId = 5)).ringWindow("core", "hud"))
        assertNotEquals(started, document.copy(root = Panel(listOf(menu.copy(selected = 1)))).ringWindow("core", "hud"))
    }

    @Test
    fun replacingTheSelectedListRowInvalidatesTheTap() {
        val previous = document.copy(root = Panel(listOf(ListPanel("Sessions", listOf(ListRow("One", selected = true))))))
        val replacement = previous.copy(root = Panel(listOf(ListPanel("Sessions", listOf(ListRow("Two", selected = true))))))
        assertNotEquals(previous.ringWindow("core", "hud"), replacement.ringWindow("core", "hud"))
    }
}
