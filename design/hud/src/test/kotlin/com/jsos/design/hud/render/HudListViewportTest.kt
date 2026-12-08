package com.jsos.design.hud.render

import android.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudMenuStyles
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
    fun modernRoomPickerShowsMoreRowsAndWrapsItsSelectedTitle() {
        val style = mutableStateOf(HudMenuStyles.CLASSIC)
        val selected = mutableStateOf(0)
        val title = "Räume"
        val hint = "Wischen und auswählen"
        val room = "Room Kameratest für Brillenaufnahme und Spracherkennung im laufenden Chat"
        compose.setContent {
            val rows = List(16) { index ->
                ListRow(
                    primary = if (index == 0) room else "Room $index",
                    secondary = "18 Nachrichten",
                    selected = index == selected.value,
                )
            }
            val list = ListPanel(title, rows, hint)
            val view = HudView(position = ViewPosition.MID, menuStyle = style.value)
            HudDocumentScreen(HudDocument(1, Panel(listOf(list), outlined = false), view))
        }

        val classicRows = compose.onAllNodesWithText("Room ", substring = true).fetchSemanticsNodes().size
        compose.runOnIdle { style.value = HudMenuStyles.ROKID }
        compose.onNodeWithTag("hud-selection-panel").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Room ", substring = true).fetchSemanticsNodes().size > classicRows)
        assertTextWrapsInFull(room)
        assertWholeSelectionBetween(title, hint, rowHeight = 32f)

        compose.runOnIdle { selected.value = 15 }
        compose.onNodeWithText("Room 15").assertIsDisplayed()
        assertWholeSelectionBetween(title, hint, rowHeight = 32f)
    }

    @Test
    fun settingsKeepTheirSizeAcrossPositionsAndRevealTheLastRow() {
        val area = mutableStateOf(ViewPosition.FULL)
        val selected = mutableStateOf(0)
        val expanded = mutableStateOf(false)
        compose.setContent {
            val rows = List(if (expanded.value) 15 else 5) { index ->
                ListRow("Option $index", selected = index == selected.value, icon = "hud",
                    valueLabel = if (index == 0) "Middle" else "", opensSubmenu = !expanded.value)
            }
            val list = ListPanel("Settings", rows, settings = true)
            val document = HudDocument(1, Panel(listOf(list), outlined = false), HudView(position = area.value))
            HudDocumentScreen(document, battery = 99)
        }

        val tops = ViewPosition.entries.map { position ->
            compose.runOnIdle { area.value = position }
            compose.onNodeWithText("Option 4").assertIsDisplayed()
            compose.onNodeWithText("Middle").assertIsDisplayed()
            val panel = compose.onNodeWithTag("hud-settings-panel").fetchSemanticsNode().boundsInRoot
            val battery = compose.onNodeWithTag("hud-battery-icon").fetchSemanticsNode().boundsInRoot
            assertTrue(panel.bottom < battery.top)
            val selection = compose.onNodeWithTag("hud-list-selected").captureToImage().asAndroidBitmap()
            val middle = selection.height / 2
            assertEquals("The selected row must not light the background",
                Color.BLACK, selection.getPixel(selection.width / 2, middle))
            assertTrue("The selected row still has a bright outline",
                (0..2).maxOf { Color.green(selection.getPixel(it, middle)) } >= 160)
            panel.top to panel.height
        }
        assertEquals(1, tops.map { it.second }.distinct().size)
        assertTrue(tops[0].first < tops[1].first && tops[1].first < tops[2].first)
        compose.runOnIdle { expanded.value = true; selected.value = 14 }
        compose.onNodeWithText("Option 14").assertIsDisplayed()
        assertWholeSelectionBetween("Settings", "Swipe to browse · Tap to select · Double tap to go back", rowHeight = 34f)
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
            compose.onNodeWithText("✓ Selected").assertIsDisplayed()
            compose.onNodeWithText("Answer 1/2").assertIsDisplayed()
            compose.runOnIdle { focus.value = 1 }
            compose.onNodeWithText("Answer 2/2").assertIsDisplayed()
            compose.onNodeWithText("Other selections: 1").assertIsDisplayed()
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

    private fun assertWholeSelectionBetween(title: String, hint: String, rowHeight: Float = 36f) {
        val selected = compose.onNodeWithTag("hud-list-selected").fetchSemanticsNode().boundsInRoot
        val top = compose.onNodeWithText(title).fetchSemanticsNode().boundsInRoot.bottom
        val bottom = compose.onNodeWithText(hint).fetchSemanticsNode().boundsInRoot.top
        assertEquals(rowHeight, selected.height, .6f)
        assertTrue("Selected row $selected exceeds $top..$bottom", selected.top >= top && selected.bottom <= bottom)
    }
}
