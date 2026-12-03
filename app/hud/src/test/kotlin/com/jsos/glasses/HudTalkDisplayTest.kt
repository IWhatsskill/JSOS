package com.jsos.glasses

import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudNode
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.MenuItem
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.protocol.HudTalkFrame
import com.jsos.core.protocol.HudTalkReceiver
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HudTalkDisplayTest {
    @Test
    fun onlyAnUnobscuredForegroundConversationOwnsTheSurface() {
        val passiveMenu = MenuBar(listOf(MenuItem("Test")), selected = -1)
        fun document(vararg nodes: HudNode, active: Boolean = true) = HudDocument(1, Panel(nodes.toList(), talkVisual = active))
        fun visible(doc: HudDocument?) = mayShowTalkVisual(doc, resumed = true, dark = false, camera = false, wake = false)
        val live = document(passiveMenu)
        assertTrue(visible(live))
        assertFalse(visible(null))
        assertFalse(visible(document(active = false)))
        assertFalse(visible(document(passiveMenu.copy(selected = 0))))
        assertFalse(visible(document(StagedInput(1))))
        val prompt = ListPanel("Erlauben?", emptyList(), alert = true)
        assertFalse(visible(document(ListPanel("Auswahl", emptyList()))))
        assertFalse(visible(document(prompt)))
        assertFalse(visible(document(Panel(listOf(prompt)))))
        assertFalse(mayShowTalkVisual(live, resumed = false, dark = false, camera = false, wake = false))
        assertFalse(mayShowTalkVisual(live, resumed = true, dark = true, camera = false, wake = false))
        val floating = live.copy(view = live.view.copy(layout = com.jsos.core.hud.document.HudLayouts.GLANCE))
        assertTrue(visible(floating))
        assertFalse(mayShowTalkVisual(floating, resumed = true, dark = true, camera = false, wake = false))
        assertFalse(mayShowTalkVisual(floating, resumed = false, dark = false, camera = false, wake = false))
        assertFalse(mayShowTalkVisual(live, resumed = true, dark = false, camera = true, wake = false))
        assertFalse(mayShowTalkVisual(live, resumed = true, dark = false, camera = false, wake = true))
    }

    @Test
    fun aReadingFaceStaysVisibleDuringWakeButYieldsToForegroundControls() {
        fun document(vararg nodes: HudNode, reading: Boolean = true, owned: Boolean = true) =
            HudDocument(1, Panel(nodes.toList(), talkVisual = owned, readingVisual = reading))
        fun visible(doc: HudDocument, resumed: Boolean = true, dark: Boolean = false, camera: Boolean = false) =
            mayShowTalkVisual(doc, resumed, dark, camera, wake = true)

        assertTrue(visible(document()))
        assertFalse(visible(document(reading = false)))
        assertFalse(visible(document(owned = false)))
        assertFalse(visible(document(), resumed = false))
        assertFalse(visible(document(), dark = true))
        assertFalse(visible(document(), camera = true))
        assertFalse(visible(document(MenuBar(listOf(MenuItem("Test")), selected = 0))))
        assertFalse(visible(document(StagedInput(1))))
        assertFalse(visible(document(Panel(listOf(ListPanel("Approval", emptyList(), alert = true))))))
    }

    @Test
    fun presenceHeartbeatKeepsTheFaceAndMissingSpeechFramesRestTheMouth() = runTest {
        val display = HudTalkDisplay(backgroundScope) { testScheduler.currentTime }
        display.bind("core", "hud")
        val first = HudTalkFrame("core", "hud", 1, 0, true)
        display.accept(first)
        display.accept(first.copy(sequence = 2, speaking = true, level = 0.8f))
        runCurrent()
        advanceTimeBy(HudTalkReceiver.MOUTH_TIMEOUT_MS - 1L)
        val second = first.copy(sequence = 3, speaking = true, level = 0.6f)
        display.accept(second)
        advanceTimeBy(1L)
        runCurrent()
        // The first timer fired; the new sample still owns the mouth.
        assertEquals(second, display.frames.value)
        advanceTimeBy(HudTalkReceiver.MOUTH_TIMEOUT_MS - 1L)
        runCurrent()
        assertEquals(second.resting(), display.frames.value)
        display.accept(first.copy(sequence = 4))
        advanceTimeBy(HudTalkReceiver.PRESENT_TIMEOUT_MS - 1L)
        runCurrent()
        assertEquals(first.copy(sequence = 4), display.frames.value)
        advanceTimeBy(1)
        runCurrent()
        assertNull(display.frames.value)
    }

    @Test
    fun cutAndDisconnectInvalidateLateAudioAndTimers() = runTest {
        val display = HudTalkDisplay(backgroundScope) { testScheduler.currentTime }
        display.bind("core-1", "hud-1")
        val speaking = HudTalkFrame("core-1", "hud-1", 1, 1, true, true, 0.9f)
        display.accept(speaking)
        val cut = speaking.resting().copy(sequence = 2, generation = 2)
        display.accept(cut)
        assertEquals(cut, display.frames.value)
        display.accept(speaking.copy(sequence = 3))
        assertEquals(cut, display.frames.value)
        display.bind("", "")
        assertNull(display.frames.value)
        display.bind("core-2", "hud-2")
        display.accept(speaking.copy(sequence = 4))
        assertNull(display.frames.value)
        display.accept(speaking.copy(owner = "core-2", peer = "hud-2"))
        display.accept(cut.copy(owner = "core-2", peer = "hud-2", present = false))
        runCurrent()
        advanceTimeBy(HudTalkReceiver.PRESENT_TIMEOUT_MS)
        runCurrent()
        assertNull(display.frames.value)
    }
}
