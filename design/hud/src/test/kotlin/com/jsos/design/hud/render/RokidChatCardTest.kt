package com.jsos.design.hud.render

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.TopStrip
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
class RokidChatCardTest {
    @get:Rule val compose = createComposeRule()

    private fun assertOnlyInsideCard(text: String, count: Int = 1) {
        compose.onAllNodesWithText(text).assertCountEquals(count)
        compose.onAllNodes(hasText(text) and hasAnyAncestor(hasTestTag("rokid-chat-frame"))).assertCountEquals(count)
    }

    private fun document(history: List<Message>, draft: StagedInput? = null) = HudDocument(
        revision = 1,
        root = Panel(listOf(TopStrip(Pulse.READY, "14:16")) + history + listOfNotNull(draft), outlined = false),
        view = HudView(layout = HudLayouts.ROKID_CHAT),
    )

    @Test
    fun partialAndFinalDictationStayInTheCardWhileActionsAndPhotosKeepTheirFocus() {
        val history = listOf(Message("Agent", "Ready"))
        val doc = mutableStateOf(document(history, StagedInput(photos = 1, text = "", listening = true, selected = 0)))
        compose.setContent { HudDocumentScreen(doc.value) }

        assertOnlyInsideCard("█")
        compose.onNodeWithText("✕").assertIsDisplayed() // The selected photo's remove mark.
        compose.onNodeWithText("SEND").assertDoesNotExist()
        compose.onNodeWithText("CLEAR").assertDoesNotExist()
        compose.runOnIdle {
            doc.value = document(history, StagedInput(photos = 1, text = "How", listening = true))
        }
        assertOnlyInsideCard("How█")
        compose.onNodeWithText("✕").assertDoesNotExist()

        compose.runOnIdle {
            doc.value = document(history, StagedInput(photos = 1, text = "How far?", selected = 1))
        }
        assertOnlyInsideCard("How far?")
        compose.onNodeWithText("How█").assertDoesNotExist()
        val card = compose.onNodeWithTag("rokid-chat-frame").fetchSemanticsNode().boundsInRoot
        val draft = compose.onNodeWithText("How far?").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(draft.top >= card.top && draft.bottom <= card.bottom)
        for (action in listOf("SEND", "CLEAR")) {
            val button = compose.onNodeWithText(action).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(button.top >= card.bottom)
        }

        // A failed send restores the same draft; a successful send supplies the real message.
        compose.runOnIdle { doc.value = document(history) }
        compose.onNodeWithText("How far?").assertDoesNotExist()
        compose.runOnIdle { doc.value = document(history, StagedInput(0, "How far?")) }
        assertOnlyInsideCard("How far?")
        val sent = history + Message("YOU", "How far?", own = true)
        compose.runOnIdle { doc.value = document(sent) }
        assertOnlyInsideCard("How far?")
        compose.onNodeWithText("CLEAR").assertDoesNotExist()
        // The same new utterance is legitimate; clearing it leaves the original question.
        compose.runOnIdle { doc.value = document(sent, StagedInput(1, "How far?", selected = 2)) }
        assertOnlyInsideCard("How far?", 2)
        compose.runOnIdle { doc.value = document(sent, StagedInput(1, selected = 0)) }
        assertOnlyInsideCard("How far?")
        compose.onNodeWithText("CLEAR").assertDoesNotExist()
        compose.onNodeWithText("✕").assertIsDisplayed()
    }

    @Test
    fun rokidCardShowsBothTurnsWithoutAvatarAndYieldsAllTextDuringTheFaceOverride() {
        val readingFace = mutableStateOf(false)
        val chat = document(listOf(Message("YOU", "Which way?", own = true), Message("Agent", "Straight ahead.")))
        compose.setContent {
            HudDocumentScreen(
                chat,
                contentOverride = if (readingFace.value) {
                    { Box(Modifier.fillMaxSize().testTag("voice-face")) }
                } else null,
            )
        }
        assertOnlyInsideCard("Which way?")
        assertOnlyInsideCard("Straight ahead.")
        compose.runOnIdle { readingFace.value = true }
        compose.onNodeWithTag("voice-face").assertIsDisplayed()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .assertCountEquals(0)
        compose.runOnIdle { readingFace.value = false }
        assertOnlyInsideCard("Which way?")
        assertOnlyInsideCard("Straight ahead.")
    }

    @Test
    fun twoTurnsShareOneLeftAlignedCardAndTheBadgeStraddlesItsBottomEdge() {
        val root = Panel(
            listOf(
                TopStrip(Pulse.READY, "CONNECTED"),
                Message("YOU", "Which dog?", own = true),
                Message("Agent", "A golden retriever."),
                Message("YOU", "What is his name?", own = true),
                Message("Agent", "His name is Dozer."),
            ),
            outlined = false,
        )
        compose.setContent {
            HudDocumentScreen(HudDocument(1, root, view = HudView(layout = HudLayouts.ROKID_CHAT)))
        }
        val card = compose.onNodeWithTag("rokid-chat-frame").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val badge = compose.onNodeWithTag("rokid-chat-badge").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        fun bounds(text: String) = compose.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val firstQuestion = bounds("Which dog?")
        val firstAnswer = bounds("A golden retriever.")
        val secondQuestion = bounds("What is his name?")
        val secondAnswer = bounds("His name is Dozer.")
        for (box in listOf(firstAnswer, secondQuestion, secondAnswer)) assertEquals(firstQuestion.left, box.left, 1f)
        assertTrue(firstQuestion.left > card.left)
        assertTrue(firstQuestion.height < firstAnswer.height)
        assertTrue(firstQuestion.bottom < firstAnswer.top && firstAnswer.bottom < secondQuestion.top)
        assertTrue(secondQuestion.bottom < secondAnswer.top && secondAnswer.bottom < card.bottom)
        assertEquals(card.width / 2f, card.height, 2f)
        assertEquals(card.center.x, badge.center.x, 1.5f)
        assertEquals(card.bottom, badge.center.y, 1.5f)
        // The small head still occupies about 6% of the card. Its canvas also fits the listening arcs.
        assertTrue("The companion including its arcs fits the footer", badge.width in card.width * .10f..card.width * .12f)
        assertEquals(badge.width * (2f / 3f), badge.height, 1.5f)
        compose.onAllNodesWithText("YOU").assertCountEquals(0)
        compose.onAllNodesWithText("Agent").assertCountEquals(0)
    }
}
