package com.jsos.design.hud.render

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.ListRow
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.ViewPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w480dp-h640dp-mdpi")
class HudListViewportTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun selectedRowFitsAtBothEndsAndAcrossCoreWindowsInEveryPosition() {
        val focus = mutableStateOf(0)
        val position = mutableStateOf(ViewPosition.FULL)
        compose.setContent {
            val first = (focus.value - 16).coerceIn(0, 18)
            val rows = List(32) { ListRow("Option ${first + it}", selected = first + it == focus.value) }
            val list = ListPanel("Options", rows, "Select")
            HudDocumentScreen(HudDocument(1, Panel(listOf(list), outlined = false), HudView(position = position.value)))
        }

        for (area in listOf(ViewPosition.FULL, ViewPosition.MID, ViewPosition.BOTTOM)) {
            for (index in listOf(0, 5, 15, 16, 17, 36, 49, 48, 3, 0)) {
                compose.runOnIdle { position.value = area; focus.value = index }
                compose.onNodeWithText("Option $index").assertIsDisplayed()
                assertWholeSelectionBetween("Options", "Select")
            }
        }
    }

    @Test
    fun longCardTextPagesToTheEndBeforeFirstOptionNavigationAndReleasesItsHandler() {
        val control = HudPromptScroll()
        val focus = mutableStateOf(0)
        val card = mutableStateOf(true)
        val lines = List(8) { "Line $it " + "Detail ".repeat(24) }
        compose.setContent {
            val rows = List(7) { ListRow("Choice $it", selected = it == focus.value) }
            val list = ListPanel("Question", rows, "Choose", lines = if (card.value) lines else emptyList(), alert = card.value)
            val doc = HudDocument(1, Panel(listOf(list), outlined = false), HudView(position = ViewPosition.BOTTOM))
            CompositionLocalProvider(LocalHudPromptScroll provides control) { HudDocumentScreen(doc) }
        }

        assertWholeSelectionBetween("Question", "Choose")
        compose.runOnIdle {
            assertFalse(control.move(false))
            var pages = 0
            while (control.move(true) && pages < 160) pages++
            assertTrue("Should reach the end of all eight paragraphs", pages in 2..159)
        }
        compose.waitForIdle()
        compose.onNodeWithText(lines.last()).assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(control.move(false))
            focus.value = 6
        }
        compose.onNodeWithText("Choice 6").assertIsDisplayed()
        assertWholeSelectionBetween("Question", "Choose")
        compose.runOnIdle {
            assertFalse(control.move(true))
            focus.value = 0
        }
        compose.runOnIdle { assertTrue(control.move(false)); card.value = false }
        compose.runOnIdle { assertFalse(control.move(true)) }
    }

    @Test
    @Config(qualifiers = "w320dp-h427dp-hdpi")
    fun questionLetsTheRingReadTheWholeFocusedAnswerWhileAnotherRemainsMarked() {
        val control = HudPromptScroll()
        val focus = mutableStateOf(0)
        val position = mutableStateOf(ViewPosition.MID)
        val prefix = "Antwort mit gleichem Anfang und einer Unterscheidung erst beim letzten Wort "
        val labels = listOf(prefix + "Norden", prefix + "Süden")
        val detail = (1..13).joinToString("\n") { "Abschnitt $it" }
        val question = "Welcher Weg führt zum Ziel?"
        compose.setContent {
            val rows = labels.mapIndexed { i, label ->
                ListRow(label, detail, selected = i == focus.value, mark = if (i == 0) "*" else "")
            }
            val list = ListPanel(
                "WEG 1/2", rows, "Doppeltipp zum Senden", lines = listOf(question, "Bis 12:00"),
                alert = true, question = true,
            )
            val doc = HudDocument(1, Panel(listOf(list), outlined = false), HudView(position = position.value))
            CompositionLocalProvider(LocalHudPromptScroll provides control) { HudDocumentScreen(doc) }
        }

        for (area in listOf(ViewPosition.MID, ViewPosition.BOTTOM)) {
            compose.runOnIdle { position.value = area; focus.value = 0 }
            compose.onNodeWithText(question).assertIsDisplayed()
            compose.onNodeWithText("✓ Gewählt").assertIsDisplayed()
            compose.onNodeWithText("Antwort 1/2").assertIsDisplayed()
            compose.runOnIdle { focus.value = 1 }
            compose.onNodeWithText("Antwort 2/2").assertIsDisplayed()
            compose.onNodeWithText("1 andere gewählt").assertIsDisplayed()
            assertTextWrapsInFull(labels[1])
            assertTextWrapsInFull(detail)
            compose.runOnIdle {
                assertFalse(control.move(false))
                var pages = 0
                while (control.move(true) && pages < 30) pages++
                assertTrue("The ring must page through the full description", pages in 1..29)
            }
            compose.onNodeWithText("Bis 12:00").assertIsDisplayed()
            compose.onNodeWithText("Doppeltipp zum Senden").assertIsDisplayed()
            compose.runOnIdle { assertTrue(control.move(false)) }
        }
    }

    private fun assertTextWrapsInFull(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertTrue(layout.lineCount > 1)
        assertFalse(layout.isLineEllipsized(layout.lineCount - 1))
        assertEquals(text.length, layout.getLineEnd(layout.lineCount - 1))
    }

    private fun assertWholeSelectionBetween(title: String, hint: String) {
        val selected = compose.onNodeWithTag("hud-list-selected").fetchSemanticsNode().boundsInRoot
        val top = compose.onNodeWithText(title).fetchSemanticsNode().boundsInRoot.bottom
        val bottom = compose.onNodeWithText(hint).fetchSemanticsNode().boundsInRoot.top
        assertEquals(36f, selected.height, .6f)
        assertTrue("Selected row $selected exceeds $top..$bottom", selected.top >= top && selected.bottom <= bottom)
    }
}
