package com.jsos.design.hud.render

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.hud.document.ViewPosition
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Rokid reports 480 x 640 physical pixels at 240 dpi (123 px reserved at the top).
@Config(qualifiers = "w320dp-h427dp-hdpi")
class RokidVoiceGeometryTest {
    @get:Rule val compose = createComposeRule()

    private fun document(position: ViewPosition, history: List<Message>, pulse: Pulse = Pulse.READY, draft: StagedInput? = null) =
        HudDocument(
            revision = 1,
            root = Panel(listOf(TopStrip(pulse, "10:00")) + history + listOfNotNull(draft), outlined = false),
            view = HudView(position = position, layout = HudLayouts.ROKID_CHAT),
        )

    private data class Geometry(val frame: Rect, val face: Rect)

    private fun geometry() = Geometry(
        compose.onNodeWithTag("rokid-chat-frame").fetchSemanticsNode().boundsInRoot,
        compose.onNodeWithTag("rokid-chat-badge").fetchSemanticsNode().boundsInRoot,
    )

    @Test
    fun speakingKeepsFrameAndFaceInPlaceWithControlsBelow() {
        val short = listOf(Message("Agent", "Ready"))
        // A temporary own turn can otherwise also cross the two-round card-size threshold.
        val partialConversation = listOf(
            Message("Agent", "Welcome"),
            Message("User", "What time is it?", own = true),
            Message("Agent", "Just after two"),
        )
        val long = List(12) { i -> Message(if (i % 2 == 0) "User" else "Agent", "Message $i", own = i % 2 == 0) }
        val state = mutableStateOf(document(ViewPosition.MID, short))
        compose.setContent { HudDocumentScreen(state.value, battery = 95) }
        val changes = mutableListOf<String>()
        val first = "First word"
        val words = "Another spoken sentence. ".repeat(18).trim()
        val stages = listOf(
            Pulse.LISTEN to StagedInput(photos = 0, text = "", listening = true, selected = 0),
            Pulse.HEAR to StagedInput(photos = 0, text = first, listening = true, selected = 0),
            Pulse.HEAR to StagedInput(photos = 0, text = words, listening = true, selected = 0),
            Pulse.READY to StagedInput(photos = 0, text = words, selected = 0),
            Pulse.LISTEN to StagedInput(photos = 1, text = "", listening = true, selected = 0),
            Pulse.READY to StagedInput(photos = 1, text = words, selected = 2),
            Pulse.READY to null,
        )
        for (position in listOf(ViewPosition.MID, ViewPosition.BOTTOM, ViewPosition.FULL)) {
            for (history in listOf(short, partialConversation, long)) {
                compose.runOnIdle { state.value = document(position, history) }
                val resting = geometry()
                for ((pulse, draft) in stages) {
                    compose.runOnIdle { state.value = document(position, history, pulse, draft) }
                    val current = geometry()
                    if (current != resting) {
                        changes += "$position/${history.size}/$pulse: $resting -> $current"
                    }
                    compose.onNodeWithTag("rokid-card-footer").assertIsDisplayed()
                    if (draft != null) {
                        if (draft.photos > 0 && draft.selected == 0) compose.onNodeWithText("✕").assertIsDisplayed()
                        if (draft.listening) {
                            compose.onNodeWithText("Hi, ich höre zu").assertIsDisplayed()
                            compose.onNodeWithText("SEND").assertDoesNotExist()
                        } else {
                            val send = compose.onNodeWithText("SEND").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                            assertTrue("SEND overlaps the companion in $position", send.top >= current.face.bottom - 1f)
                            compose.onNodeWithText("CLEAR").assertIsDisplayed()
                        }
                    } else {
                        compose.onNodeWithText("SEND").assertDoesNotExist()
                    }
                }
            }
        }
        assertTrue("Voice changed chat geometry:\n${changes.joinToString("\n")}", changes.isEmpty())
    }
}
