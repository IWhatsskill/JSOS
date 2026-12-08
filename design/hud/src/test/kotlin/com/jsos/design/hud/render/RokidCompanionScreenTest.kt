package com.jsos.design.hud.render

import android.graphics.Bitmap
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudCompanionPhase
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.MessageKind
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.TopStrip
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w480dp-h640dp-mdpi")
class RokidCompanionScreenTest {
    @get:Rule val compose = createComposeRule()

    private val latestQuestion = listOf(
        Message("User", "Was liegt dort?", own = true),
        Message("Agent", "Ein Etui."),
        Message("User", "Und links?", own = true),
    )
    private val waiting = latestQuestion + Message("Agent", "…", MessageKind.STREAMING)

    private fun document(pulse: Pulse, messages: List<Message>, layout: String = HudLayouts.ROKID_CHAT) =
        HudDocument(
            revision = 1,
            root = Panel(listOf(TopStrip(pulse, "[OK] 14:16")) + messages, outlined = false),
            view = HudView(layout = layout),
        )

    @Test
    fun listeningAndThinkingMoveAndTheFirstReplyTextImmediatelyReplacesTheWaitingSign() {
        // Launch listening only after the clock is under test control. Compose tests cancel
        // infinite animations that start with autoAdvance enabled in order to become idle.
        val state = mutableStateOf(document(Pulse.READY, latestQuestion))
        compose.setContent { HudDocumentScreen(state.value, battery = 95) }
        compose.onNodeWithTag(FIGURE).assertIsDisplayed()
        compose.onNodeWithTag(THINKING).assertDoesNotExist()
        compose.mainClock.autoAdvance = false

        update { state.value = document(Pulse.LISTEN, latestQuestion) }
        assertAnimated(FIGURE)
        update { state.value = document(Pulse.HEAR, latestQuestion) }
        assertAnimated(FIGURE)
        capture("rokid-companion-listening")

        update { state.value = document(Pulse.THINK, waiting) }
        compose.onNode(hasTestTag(THINKING) and hasAnyAncestor(hasTestTag("rokid-chat-frame"))).assertIsDisplayed()
        assertAnimated(THINKING)
        capture("rokid-companion-thinking")

        update { state.value = document(Pulse.THINK, latestQuestion + Message("Agent", "Daneben", MessageKind.STREAMING)) }
        compose.onNodeWithTag(THINKING).assertDoesNotExist()
        compose.onNodeWithText("Daneben", substring = true, ignoreCase = false).assertExists()
    }

    @Test
    fun bulbReplacesWaitingPlaceholderInEveryChatLayout() {
        val state = mutableStateOf(document(Pulse.READY, latestQuestion))
        compose.setContent { HudDocumentScreen(state.value) }
        compose.mainClock.autoAdvance = false
        for (layout in listOf(HudLayouts.ROKID_CHAT, HudLayouts.CLASSIC, HudLayouts.FOCUS, HudLayouts.DIALOG, HudLayouts.GLANCE)) {
            update { state.value = document(Pulse.THINK, waiting, layout) }
            val question = compose.onNodeWithText("Und links?", substring = true).assertExists().fetchSemanticsNode().boundsInRoot
            val bulb = compose.onNodeWithTag("hud-thinking-bulb").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("The $layout bulb follows the question", bulb.top >= question.bottom)
            compose.onNodeWithText("…").assertDoesNotExist()
            compose.onNodeWithText("Thinking").assertIsDisplayed()

            update { state.value = document(Pulse.THINK, latestQuestion + Message("Agent", "Daneben", MessageKind.STREAMING), layout) }
            compose.onNodeWithTag("hud-thinking-bulb").assertDoesNotExist()
            compose.onNodeWithText("Daneben", substring = true).assertIsDisplayed()

            update { state.value = document(Pulse.LOAD, latestQuestion, layout) }
            compose.onNodeWithTag("hud-thinking-bulb").assertDoesNotExist()
        }
    }

    @Test
    fun spokenOutputSuppressesTheBulbBeforeTranscriptArrives() {
        val state = mutableStateOf(document(Pulse.READY, latestQuestion))
        compose.setContent { HudDocumentScreen(state.value) }
        compose.mainClock.autoAdvance = false
        update { state.value = document(Pulse.THINK, waiting) }
        compose.onNodeWithTag("hud-thinking-bulb").assertIsDisplayed()
        update {
            val active = state.value
            state.value = active.copy(view = active.view.copy(companion = HudCompanionPhase.SPEAKING))
        }
        compose.onNodeWithTag("hud-thinking-bulb").assertDoesNotExist()
        compose.onNodeWithText("…").assertDoesNotExist()
    }

    @Test
    fun microphoneTurnShowsTheLevelBeforeWordsArriveAndClearsWithoutMovingTheChat() {
        val idle = document(Pulse.READY, latestQuestion)
        val state = mutableStateOf(idle)
        val meter = mutableFloatStateOf(1f)
        compose.mainClock.autoAdvance = false
        compose.setContent { HudDocumentScreen(state.value, battery = 95, microphoneLevel = meter) }
        compose.mainClock.advanceTimeBy(300)
        val frame = compose.onNodeWithTag("rokid-chat-frame").fetchSemanticsNode().boundsInRoot
        val badge = compose.onNodeWithTag(FIGURE).fetchSemanticsNode().boundsInRoot
        fun edgeInk(): Int {
            val b = compose.onNodeWithTag(FIGURE).captureToImage().asAndroidBitmap()
            return (b.width * 2 / 72..b.width * 12 / 72).sumOf { x ->
                (b.height * 10 / 48..b.height * 35 / 48).sumOf { y -> android.graphics.Color.green(b.getPixel(x, y)) }
            }
        }
        val baseline = edgeInk()
        update {
            meter.floatValue = 0f
            state.value = idle.copy(view = idle.view.copy(microphoneTurn = 73L))
        }
        compose.onNodeWithText("Hi, ich höre zu").assertIsDisplayed()
        assertEquals(baseline, edgeInk())
        update { meter.floatValue = 1f }
        compose.mainClock.advanceTimeBy(160)
        assertTrue(edgeInk() > baseline + 30)
        capture("rokid-companion-real-meter")
        update { state.value = idle }
        compose.onNodeWithText("Hi, ich höre zu").assertDoesNotExist()
        assertEquals(baseline, edgeInk())
        assertEquals(frame, compose.onNodeWithTag("rokid-chat-frame").fetchSemanticsNode().boundsInRoot)
        assertEquals(badge, compose.onNodeWithTag(FIGURE).fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun explicitPhasesKeepFrameHeadAndTranscriptFixedAndTextCannotRestartPlayback() {
        val ready = document(Pulse.READY, latestQuestion)
        val state = mutableStateOf(ready)
        val output = mutableFloatStateOf(0f)
        compose.mainClock.autoAdvance = false
        compose.setContent { HudDocumentScreen(state.value, battery = 95, speakerLevel = output) }
        compose.mainClock.advanceTimeByFrame()
        fun bounds() = listOf("rokid-chat-frame", FIGURE, "rokid-chat-transcript").map {
            compose.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot
        }
        val anchors = bounds()
        fun show(phase: HudCompanionPhase) {
            update { state.value = ready.copy(view = ready.view.copy(
                companion = phase, speakerTurn = if (phase == HudCompanionPhase.SPEAKING) 21L else 0L,
            )) }
            val current = bounds()
            if (phase == HudCompanionPhase.THINKING) {
                // A short conversation grows by one row while its frame and reading origin stay fixed.
                assertEquals(anchors.take(2), current.take(2))
                assertEquals(anchors[2].topLeft, current[2].topLeft)
                assertEquals(anchors[2].width, current[2].width, 0f)
                assertTrue(current[2].bottom > anchors[2].bottom && current[2].bottom < current[0].bottom)
            } else {
                assertEquals(anchors, current)
            }
        }
        show(HudCompanionPhase.THINKING)
        compose.onNodeWithTag(THINKING).assertIsDisplayed()
        show(HudCompanionPhase.SPEAKING)
        compose.onNodeWithTag(THINKING).assertDoesNotExist()
        val beforeSpeech = pixels(FIGURE)
        update { output.floatValue = .95f }
        compose.mainClock.advanceTimeBy(220)
        val voiced = pixels(FIGURE)
        assertTrue(!beforeSpeech.contentEquals(voiced))
        update { output.floatValue = 0f }
        val pause = pixels(FIGURE)
        assertTrue(!voiced.contentEquals(pause))
        assertTrue(!beforeSpeech.contentEquals(pause))
        update { output.floatValue = .95f }
        assertTrue(voiced.contentEquals(pixels(FIGURE)))
        show(HudCompanionPhase.LISTENING)
        compose.onNodeWithText("Hi, ich höre zu").assertIsDisplayed()
        show(HudCompanionPhase.IDLE)
        compose.mainClock.advanceTimeBy(190)
        val idle = pixels(FIGURE)
        update { state.value = document(Pulse.LIVE, latestQuestion + Message("Agent", "Text", MessageKind.STREAMING)) }
        compose.mainClock.advanceTimeBy(180)
        assertTrue(idle.contentEquals(pixels(FIGURE)))
        // A new transcript row grows its own content; the frame and the head stay put.
        assertEquals(anchors.take(2), bounds().take(2))
    }

    @Test
    fun cancellationAndFailureClearTheIndicatorInRokidAndClassic() {
        val state = mutableStateOf(document(Pulse.THINK, waiting))
        compose.setContent { HudDocumentScreen(state.value) }
        compose.onNodeWithTag(THINKING).assertIsDisplayed()
        compose.mainClock.autoAdvance = false

        for (pulse in listOf(Pulse.READY, Pulse.ERROR, Pulse.DONE)) {
            update { state.value = document(pulse, latestQuestion) }
            compose.onNodeWithTag(THINKING).assertDoesNotExist()
            update { state.value = document(Pulse.THINK, waiting) }
            compose.onNodeWithTag(THINKING).assertIsDisplayed()
        }
        update { state.value = document(Pulse.THINK, waiting, HudLayouts.CLASSIC) }
        compose.onNodeWithTag(FIGURE).assertDoesNotExist()
        compose.onNodeWithTag(THINKING).assertIsDisplayed()
        update { state.value = document(Pulse.ERROR, latestQuestion, HudLayouts.CLASSIC) }
        compose.onNodeWithTag(THINKING).assertDoesNotExist()
    }

    private fun update(change: () -> Unit) {
        compose.runOnIdle {
            change()
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(80)
        compose.waitForIdle()
    }

    private fun pixels(tag: String): IntArray {
        val image = compose.onNodeWithTag(tag).assertIsDisplayed().captureToImage().asAndroidBitmap()
        return IntArray(image.width * image.height).also {
            image.getPixels(it, 0, image.width, 0, 0, image.width, image.height)
        }
    }

    private fun assertAnimated(tag: String) {
        val before = pixels(tag)
        for (delta in listOf(128L, 192L, 272L)) {
            compose.mainClock.advanceTimeBy(delta)
            compose.waitForIdle()
            val now = pixels(tag)
            if (before.size == now.size && before.indices.count { before[it] != now[it] } >= 3) return
        }
        throw AssertionError("The drawn pixels in $tag stayed still across three animation samples")
    }

    private fun capture(name: String) {
        val directory = System.getenv("JSOS_HUD_PREVIEW_DIR") ?: return
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        File(directory, "$name.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    private companion object {
        const val FIGURE = "rokid-chat-badge"
        const val THINKING = "rokid-chat-thinking"
    }
}
