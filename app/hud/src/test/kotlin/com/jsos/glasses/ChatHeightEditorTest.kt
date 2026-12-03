package com.jsos.glasses

import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.protocol.Gesture
import com.jsos.design.hud.render.ChatHeightMode
import com.jsos.design.hud.render.ChatPanelSize
import org.junit.Assert.*
import org.junit.Test

class ChatHeightEditorTest {
    private val chat = ChatHeightTarget("core", 7)
    private val saved = mutableListOf<ChatPanelSize>()
    private val editor = ChatHeightEditor(ChatPanelSize.STANDARD) { saved += it }

    private fun input(gesture: Gesture, atEnd: Boolean = true) = editor.ring(gesture, chat, atEnd)

    private fun enter() {
        editor.show(chat)
        assertTrue(input(Gesture.SWIPE_BACKWARD))
        assertEquals(ChatHeightMode.FOCUSED, editor.mode)
        assertTrue(input(Gesture.TAP))
        assertEquals(ChatHeightMode.EDITING, editor.mode)
    }

    @Test fun anEmptyNormalChatSupportsTheEditorButALegacyOrBusySurfaceDoesNot() {
        val strip = TopStrip(Pulse.READY, "")
        val panel = Panel(listOf(strip), outlined = false)
        val view = HudView(layout = HudLayouts.ROKID_CHAT, windowId = 7, chatHeightControl = true)
        val doc = HudDocument(1L, panel, view)
        assertEquals(chat, doc.chatHeightTarget("core"))
        val floating = doc.copy(view = view.copy(layout = HudLayouts.GLANCE))
        assertEquals(chat, floating.chatHeightTarget("core"))
        assertNull(floating.chatHeightTarget(null))
        assertNull(floating.copy(root = panel.copy(children = listOf(strip, StagedInput(1)))).chatHeightTarget("core"))
        for (pulse in listOf(Pulse.HEAR, Pulse.LISTEN, Pulse.LIVE))
            assertNull(floating.copy(root = panel.copy(children = listOf(strip.copy(pulse = pulse)))).chatHeightTarget("core"))
        assertNull(doc.chatHeightTarget(null))
        assertNull(doc.copy(view = view.copy(chatHeightControl = false)).chatHeightTarget("core"))
        assertNull(doc.copy(view = view.copy(windowId = 0)).chatHeightTarget("core"))
        assertNull(doc.copy(view = view.copy(layout = HudLayouts.CLASSIC)).chatHeightTarget("core"))
        assertNull(doc.copy(root = panel.copy(children = listOf(strip, StagedInput(1)))).chatHeightTarget("core"))
        for (pulse in listOf(Pulse.HEAR, Pulse.LISTEN, Pulse.LIVE))
            assertNull(doc.copy(root = panel.copy(children = listOf(strip.copy(pulse = pulse)))).chatHeightTarget("core"))
    }

    @Test fun onlyAnExtraRingSwipeAtTheEndFocusesTheControl() {
        editor.show(chat)
        assertFalse(input(Gesture.SWIPE_BACKWARD, atEnd = false))
        assertFalse(input(Gesture.SWIPE_FORWARD))
        assertFalse(input(Gesture.TAP))
        assertFalse(input(Gesture.DOUBLE_TAP))
        assertTrue(input(Gesture.SWIPE_BACKWARD))
        assertFalse(input(Gesture.SWIPE_BACKWARD)) // the next swipe still reaches the original Apps path
        assertEquals(ChatHeightMode.CHAT, editor.mode)
        assertTrue(input(Gesture.SWIPE_BACKWARD))
        assertTrue(input(Gesture.SWIPE_FORWARD)) // back to the conversation at its last line
        assertEquals(ChatHeightMode.CHAT, editor.mode)
    }

    @Test fun previewIsImmediateAndOnlyTheConfirmingTapSavesIt() {
        enter()
        assertTrue(input(Gesture.SWIPE_FORWARD))
        assertEquals(ChatPanelSize.LARGE, editor.size)
        editor.show(chat) // streaming, weather, notifications and clock updates on the same chat
        assertTrue(input(Gesture.SWIPE_FORWARD))
        assertEquals(ChatPanelSize.LARGE, editor.size)
        assertTrue(saved.isEmpty())
        assertTrue(input(Gesture.TAP))
        assertEquals(listOf(ChatPanelSize.LARGE), saved)
        assertEquals(ChatHeightMode.CHAT, editor.mode)
        enter()
        assertTrue(input(Gesture.SWIPE_BACKWARD))
        assertTrue(input(Gesture.SWIPE_BACKWARD))
        assertTrue(input(Gesture.SWIPE_BACKWARD))
        assertEquals(ChatPanelSize.SMALL, editor.size)
        assertTrue(input(Gesture.DOUBLE_TAP))
        assertEquals(ChatPanelSize.LARGE, editor.size)
        assertEquals(listOf(ChatPanelSize.LARGE), saved)
    }

    @Test fun transitionOrPeerChangeDiscardsThePreviewAndDisarmsLateGestures() {
        enter()
        assertTrue(input(Gesture.SWIPE_FORWARD))
        val next = ChatHeightTarget("new-core", chat.window)
        editor.show(next)
        assertEquals(ChatHeightMode.CHAT, editor.mode)
        assertEquals(ChatPanelSize.STANDARD, editor.size)
        assertFalse(input(Gesture.SWIPE_BACKWARD))
        assertFalse(input(Gesture.TAP))
        assertTrue(editor.ring(Gesture.SWIPE_BACKWARD, next, true))
        editor.show(null)
        assertFalse(editor.ring(Gesture.TAP, next, true))
        assertEquals(ChatHeightMode.CHAT, editor.mode)
        assertTrue(saved.isEmpty())
    }
}
