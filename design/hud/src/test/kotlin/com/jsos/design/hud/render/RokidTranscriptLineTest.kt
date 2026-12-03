package com.jsos.design.hud.render

import android.graphics.Bitmap
import android.graphics.Color.green
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.TopStrip
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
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
class RokidTranscriptLineTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var gestures: CoroutineScope
    private val scroll = HudConversationScroll().apply { following = false }
    private val size = mutableStateOf(ChatPanelSize.STANDARD)
    private val transcript get() = compose.onNodeWithTag("rokid-chat-transcript")
    private val longText = "Gerenderte Wörter mit Äpfeln und kräftigen Unterlängen. ".repeat(24).trim()

    private fun open(vararg messages: Message) {
        val document = HudDocument(
            revision = 1,
            root = Panel(listOf(TopStrip(Pulse.READY, "10:00")) + messages, outlined = false),
            view = HudView(layout = HudLayouts.ROKID_CHAT, chatHeightControl = true),
        )
        compose.setContent {
            gestures = rememberCoroutineScope()
            HudDocumentScreen(document, scroll = scroll, chatPanelSize = size.value)
        }
    }

    private fun captureAt(offset: Int): Bitmap {
        compose.runOnIdle { runBlocking { scroll.state.scrollTo(offset) } }
        compose.waitForIdle()
        return transcript.captureToImage().asAndroidBitmap()
    }

    private fun row(image: Bitmap, y: Int) = IntArray(image.width).also {
        image.getPixels(it, 0, image.width, 0, y, image.width, 1)
    }

    private fun textLayout(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    private fun assertCut(before: Bitmap, after: Bitmap, offset: Int, bottom: Int) {
        val end = minOf(before.height, bottom + 32)
        assertTrue("The unmodified row has ink at this cut", (offset until bottom).any { row(before, it).any { p -> green(p) > 0 } })
        assertTrue("The following area must contain glyphs", (bottom until end).any { row(before, it).any { p -> green(p) > 0 } })
        for (y in offset until bottom) {
            assertEquals("Cut row must be black at y=$y, scroll=$offset", 0, row(after, y - offset).maxOf { green(it) })
        }
        for (y in bottom until end) {
            assertArrayEquals("The next content retains its pixels at y=$y, scroll=$offset", row(before, y), row(after, y - offset))
        }
    }

    private fun checkLine(text: String, line: Int) {
        val before = captureAt(0)
        val node = compose.onNodeWithText(text)
        val layout = textLayout(text)
        val origin = (node.fetchSemanticsNode().boundsInRoot.top - transcript.fetchSemanticsNode().boundsInRoot.top).roundToInt()
        val top = origin + layout.getLineTop(line).roundToInt()
        val bottom = origin + layout.getLineBottom(line).roundToInt()
        val end = minOf(before.height, bottom + 32)
        assertTrue("The tested row and its successor must be visible", top >= 0 && end > bottom)
        for (offset in listOf(top + 1, (top + bottom) / 2)) {
            assertCut(before, captureAt(offset), offset, bottom)
        }

        val aligned = captureAt(top)
        for (y in top until bottom) assertArrayEquals("Aligned row is intact", row(before, y), row(aligned, y - top))
        val returned = captureAt(0)
        for (y in top until end) assertArrayEquals("Returning restores the original text", row(before, y), row(returned, y))
    }

    @Test
    fun cutsAtTheActualWrapsInsideOneLongAgentMessage() {
        open(Message("Agent", longText))
        checkLine(longText, 0)
        checkLine(longText, 2)
    }

    @Test
    fun cutsOnTheMovingRingFrameBeforeTheSwipeSettles() {
        open(Message("Agent", longText))
        val before = captureAt(0)
        val layout = textLayout(longText)
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { gestures.launch { scroll.newer() } }
            repeat(10) {
                compose.mainClock.advanceTimeByFrame()
                val offset = compose.runOnIdle { if (scroll.ringMoving) scroll.state.value else 0 }
                val line = layout.getLineForVerticalPosition(offset.toFloat())
                val top = layout.getLineTop(line).roundToInt()
                val bottom = layout.getLineBottom(line).roundToInt()
                if (offset > top && offset <= (top + bottom) / 2 && bottom < before.height - 16) {
                    assertCut(before, transcript.captureToImage().asAndroidBitmap(), offset, bottom)
                    return
                }
            }
            throw AssertionError("No partially crossed row was sampled during the ring animation")
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun resizingKeepsReadingOffsetAndHidesTheBottomLineUntilItFits() {
        open(Message("Ada", longText))
        val first = captureAt(0)
        val node = compose.onNodeWithText(longText)
        val layout = textLayout(longText)
        val origin = (node.fetchSemanticsNode().boundsInRoot.top - transcript.fetchSemanticsNode().boundsInRoot.top).roundToInt()
        val offset = 37
        captureAt(offset)
        compose.runOnIdle { size.value = ChatPanelSize.SMALL }
        compose.waitForIdle()
        assertEquals(offset, scroll.state.value)
        val smaller = transcript.captureToImage().asAndroidBitmap()
        assertTrue(smaller.height < first.height)
        // Put the lower viewport edge inside a line where that line has visible glyphs.
        val before = captureAt(0)
        val edgeLine = layout.getLineForVerticalPosition((smaller.height + offset - origin).toFloat()) + 1
        val top = origin + layout.getLineTop(edgeLine).roundToInt()
        val bottom = origin + layout.getLineBottom(edgeLine).roundToInt()
        val middle = (top + bottom) / 2
        val cutOffset = middle - before.height
        val cut = captureAt(cutOffset)
        val reference = captureAt(bottom - before.height)
        val probe = (top until middle)
        assertTrue(probe.any { y -> row(reference, y - (bottom - before.height)).any { green(it) > 0 } })
        for (y in probe) assertEquals(0, row(cut, y - cutOffset).maxOf { green(it) })
    }

    @Test
    fun respectsIndependentOwnTextAndSpeakerLabelMetrics() {
        val own = "Öffne den nächsten Abschnitt."
        open(Message("YOU", own, own = true), Message("Ada", "Zwischenstand"), Message("Eve", longText))
        checkLine(own, 0)
        checkLine("Ada", 0)
    }
}
