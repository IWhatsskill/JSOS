package com.jsos.design.hud.render

import android.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudNavigation
import com.jsos.core.hud.document.HudNode
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.MenuItem
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.hud.document.ViewPosition
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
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
class RokidBottomMenuTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun menuIsTenPixelsHigherInEveryChatHeight() {
        val position = mutableStateOf(ViewPosition.FULL)
        val height = mutableStateOf(ChatPanelSize.STANDARD)
        val menu = MenuBar(listOf(MenuItem("CHAT", "chat"), MenuItem("SIZE", "size"), MenuItem("MIC", "mic")), selected = 1)
        val panel = Panel(listOf(TopStrip(Pulse.READY, "Connected"), Message("Agent", "Hallo"), menu), outlined = false)
        val clock = Clock.fixed(Instant.parse("2026-12-03T09:41:00Z"), ZoneOffset.UTC)
        compose.setContent {
            val view = HudView(position = position.value, layout = HudLayouts.ROKID_CHAT,
                menuStyle = HudMenuStyles.ROKID, segmentedLauncher = true, chatHeightControl = true)
            CompositionLocalProvider(LocalRokidClock provides clock) {
                HudDocumentScreen(HudDocument(1, panel, view), battery = 91, chatPanelSize = height.value)
            }
        }

        val errors = mutableListOf<String>()
        for (area in ViewPosition.entries) {
            var status: Pair<Rect, Rect>? = null
            for (size in ChatPanelSize.entries) {
                compose.runOnIdle { position.value = area; height.value = size }
                val footer = bounds("rokid-card-footer")
                val label = bounds("rokid-selected")
                val frame = bounds("rokid-chat-frame")
                val badge = bounds("rokid-chat-badge")
                val icons = bounds("rokid-icons")
                val fixed = bounds("hud-clock") to bounds("hud-battery-icon")
                if (status == null) status = fixed
                assertEquals("Clock and battery must remain fixed as chat height changes in $area", status, fixed)

                val gap = footer.top - label.bottom
                if (gap != 13f) errors += "$area/$size caption-to-footer gap: $gap (expected original 3 px plus 10 px lift)"
                assertTrue("$area/$size menu must not cover the chat frame", frame.bottom <= icons.top)
                // The selected 19 px segmented launcher glyph starts 5 px into its 31 px canvas. The blank lead-in may overlap.
                assertTrue("$area/$size center glyph must not cover the companion", badge.bottom <= icons.top + 6f)

                if (System.getenv("JSOS_HUD_PRINT_MENU_GEOMETRY") == "1") {
                    println("menu-geometry $area/$size: icons=$icons label=$label frame=$frame clock=${fixed.first} battery=${fixed.second}")
                }
            }
        }
        assertTrue(errors.joinToString("\n"), errors.isEmpty())
    }

    @Test
    fun liftsTheWholeStatusRowOnHomeCarouselAndChat() {
        val position = mutableStateOf(ViewPosition.FULL)
        val menu = MenuBar(listOf(MenuItem("CHAT", "chat"), MenuItem("SIZE", "size"), MenuItem("MIC", "mic")), selected = 1)
        val launcher = listOf(menu.copy(selected = -1, launcher = true))
        val apps = listOf(menu.copy(launcher = true))
        val chat = listOf(TopStrip(Pulse.READY, "Connected"), Message("Agent", "Hallo"))
        val draft = StagedInput(1, "Entwurf", selected = 0)
        val content = mutableStateOf<List<HudNode>>(launcher)
        val clock = Clock.fixed(Instant.parse("2026-12-03T09:41:00Z"), ZoneOffset.UTC)
        compose.setContent {
            val view = HudView(position = position.value, layout = HudLayouts.ROKID_CHAT,
                menuStyle = HudMenuStyles.ROKID, segmentedLauncher = true, chatHeightControl = true,
                navigation = HudNavigation("Rechts abbiegen", "right", "120 m"))
            CompositionLocalProvider(LocalRokidClock provides clock) {
                HudDocumentScreen(HudDocument(1, Panel(content.value, outlined = false), view),
                    battery = 91, chatPanelSize = ChatPanelSize.LARGE)
            }
        }

        for (area in ViewPosition.entries) {
            var status: List<Rect>? = null
            var chatHeader: Rect? = null
            for (page in listOf(launcher, apps, chat, chat + draft, chat + menu)) {
                compose.runOnIdle { position.value = area; content.value = page }
                val footer = bounds("rokid-card-footer")
                val expectedTop = when (area) {
                    ViewPosition.FULL -> 476f
                    ViewPosition.MID -> 322f
                    ViewPosition.BOTTOM -> 500f
                }
                assertEquals("$area status top", expectedTop, footer.top, 0f)
                assertEquals(24f, footer.height, 0f)
                val fixed = listOf(footer, bounds("hud-clock"), bounds("hud-battery-icon"))
                if (status == null) status = fixed
                assertEquals("$area status row anchors across views", status, fixed)
                if (page == launcher || page == apps) {
                    for (description in listOf("Home", "Apps")) {
                        val glyph = compose.onNodeWithContentDescription(description).assertIsDisplayed()
                            .fetchSemanticsNode().boundsInRoot
                        assertEquals("$area $description must move with the status row", footer.center.y, glyph.center.y, 0f)
                    }
                    if (page == apps) {
                        val gap = footer.top - bounds("rokid-selected").bottom
                        assertTrue("$area launcher caption needs 12 free pixels above the status row: $gap", gap >= 12f)
                    }
                } else {
                    val navigation = bounds("hud-navigation")
                    if (chatHeader == null) chatHeader = navigation
                    assertEquals("$area navigation remains fixed when the chat menu opens", chatHeader, navigation)
                    val badge = bounds("rokid-chat-badge")
                    assertTrue("$area chat must stay above the status row", badge.bottom < footer.top)
                    if (page.last() is StagedInput) {
                        val send = compose.onNodeWithText("SEND").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                        assertTrue("$area photo controls must remain above the lifted status row", send.bottom < footer.top)
                    }
                    if (page.last() is MenuBar) {
                        val menuIcons = bounds("rokid-icons")
                        assertTrue("$area menu must stay below the chat frame",
                            bounds("rokid-chat-frame").bottom <= menuIcons.top && badge.bottom <= menuIcons.top + 6f)
                    }
                }
            }
        }
    }

    @Test
    fun statusUsesCompactTextAndBrightInactiveHomeGlyphs() {
        val launcher = MenuBar(listOf(MenuItem("CHAT", "chat")), selected = -1, launcher = true)
        val root = Panel(listOf(launcher), outlined = false)
        val view = HudView(menuStyle = HudMenuStyles.ROKID)
        val clock = Clock.fixed(Instant.parse("2026-12-03T09:41:00Z"), ZoneOffset.UTC)
        compose.setContent {
            CompositionLocalProvider(LocalRokidClock provides clock) {
                HudDocumentScreen(HudDocument(1, root, view), battery = 91)
            }
        }

        val time = compose.onNodeWithTag("hud-clock").assertIsDisplayed()
        val percentage = compose.onNodeWithText("91%").assertIsDisplayed()
        val battery = bounds("hud-battery-icon")
        val inactiveApps = compose.onNodeWithContentDescription("Apps").assertIsDisplayed()
        val timeHeight = time.fetchSemanticsNode().boundsInRoot.height
        val percentageHeight = percentage.fetchSemanticsNode().boundsInRoot.height
        assertTrue("Clock should use compact 14 sp text: $timeHeight px", timeHeight in 16f..17f)
        assertTrue("Battery number should use compact 14 sp text: $percentageHeight px", percentageHeight in 16f..17f)
        assertTrue(battery.width >= 24f && battery.height >= 12f)
        assertTrue(inactiveApps.fetchSemanticsNode().boundsInRoot.height >= 24f)
        assertTrue("Clock is drawn with full green", strongestGreen(time) >= 240)
        assertTrue("Battery number is drawn with full green", strongestGreen(percentage) >= 240)
        assertTrue("Apps glyph must exceed the old 48% tint", strongestGreen(inactiveApps) >= 180)
    }

    private fun strongestGreen(node: SemanticsNodeInteraction): Int {
        val image = node.captureToImage().asAndroidBitmap()
        var green = 0
        for (y in 0 until image.height) {
            for (x in 0 until image.width) green = maxOf(green, Color.green(image.getPixel(x, y)))
        }
        return green
    }

    @Test
    fun iconFocusLevelsBrightenOnlyTheCompactRail() {
        for (jarvis in listOf(false, true)) {
            listOf(1f, 0.70f, 0.45f).forEachIndexed { index, expected ->
                assertEquals(expected, railIconLuminance(index.toFloat(), compact = true, jarvis = jarvis), 0.001f)
            }
            assertEquals(0.45f, railIconLuminance(2.65f, compact = true, jarvis = jarvis), 0.001f)
        }
        assertEquals(0.58f, railIconLuminance(1f, compact = false, jarvis = true), 0.001f)
        assertEquals(0.24f, railIconLuminance(2f, compact = false, jarvis = true), 0.001f)
        assertEquals(0.71f, railIconLuminance(1f, compact = false, jarvis = false), 0.001f)
        assertEquals(0.42f, railIconLuminance(2f, compact = false, jarvis = false), 0.001f)
    }

    private fun bounds(tag: String): Rect =
        compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
}
