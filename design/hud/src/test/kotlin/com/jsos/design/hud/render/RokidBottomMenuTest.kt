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
import androidx.compose.ui.test.onRoot
import com.jsos.design.hud.hudMonoPreview
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudMeasurement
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
    fun quietIndicatorLeavesRoomForPulseBatteryAndRoute() {
        val launcher = MenuBar(
            listOf(
                MenuItem("Kamera", "camera"), MenuItem("Mikrofon", "mic"), MenuItem("Bitte nicht stören", "quiet"),
                MenuItem("HUD-Position", "text-size"), MenuItem("Einstellungen", "settings"),
            ),
            selected = 2,
            launcher = true,
        )
        val clock = Clock.fixed(Instant.parse("2026-12-03T09:41:00Z"), ZoneOffset.UTC)
        compose.setContent {
            val view = HudView(
                position = ViewPosition.MID, layout = HudLayouts.ROKID_CHAT,
                menuStyle = HudMenuStyles.ROKID, segmentedLauncher = true,
                navigation = HudNavigation("Rechts abbiegen", "right", "120 m"),
                measurement = HudMeasurement("Puls · R08", "82 bpm", "Einzelmessung"),
            )
            CompositionLocalProvider(LocalRokidClock provides clock) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.hudMonoPreview()) {
                    HudDocumentScreen(HudDocument(1, Panel(listOf(launcher), outlined = false), view), battery = 100, quiet = true)
                }
            }
        }
        compose.onNodeWithText("82 bpm").assertIsDisplayed()
        compose.onNodeWithText("Bitte nicht stören").assertIsDisplayed()
        assertTrue(bounds("hud-measurement").right < bounds("hud-quiet").left)
        assertTrue(bounds("hud-quiet").right < bounds("hud-battery-icon").left)
        assertTrue(bounds("hud-navigation").bottom <= bounds("rokid-icons").top)
        System.getenv("JSOS_TEST_PREVIEW_DIR")?.let { dir ->
            java.io.File(dir, "hud.png").outputStream().use {
                compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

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
                // The selected 19 px Arc glyph starts 5 px into its 31 px canvas. The blank lead-in may overlap.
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
                navigation = HudNavigation("Rechts abbiegen", "right", "120 m"),
                measurement = HudMeasurement("Puls · R08", "82 bpm", "Einzelmessung"))
            CompositionLocalProvider(LocalRokidClock provides clock) {
                HudDocumentScreen(HudDocument(1, Panel(content.value, outlined = false), view),
                    battery = 91, chatPanelSize = ChatPanelSize.LARGE)
            }
        }

        for (area in ViewPosition.entries) {
            var launcherStatus: List<Rect>? = null
            var chatStatus: List<Rect>? = null
            var chatHeader: Rect? = null
            for (page in listOf(launcher, apps, chat, chat + draft, chat + menu)) {
                compose.runOnIdle { position.value = area; content.value = page }
                val footer = bounds("rokid-card-footer")
                val isLauncher = page == launcher || page == apps
                val expectedTop = when (if (isLauncher) area else ViewPosition.FULL) {
                    ViewPosition.FULL -> 476f
                    ViewPosition.MID -> 322f
                    ViewPosition.BOTTOM -> 500f
                }
                assertEquals("$area status top", expectedTop, footer.top, 0f)
                assertEquals(24f, footer.height, 0f)
                compose.onNodeWithText("82 bpm").assertIsDisplayed()
                val reading = bounds("hud-measurement")
                val battery = bounds("hud-battery-icon")
                assertTrue("$area pulse value stays beside the battery", reading.right < battery.left && reading.bottom <= footer.bottom)
                val fixed = listOf(footer, bounds("hud-clock"), reading, battery)
                if (isLauncher) {
                    if (launcherStatus == null) launcherStatus = fixed
                    assertEquals("$area launcher status row anchors", launcherStatus, fixed)
                    val home = compose.onNodeWithContentDescription("Home").assertIsDisplayed()
                        .fetchSemanticsNode().boundsInRoot
                    val appsGlyph = compose.onNodeWithContentDescription("Apps").assertIsDisplayed()
                        .fetchSemanticsNode().boundsInRoot
                    for (glyph in listOf(home, appsGlyph)) {
                        assertEquals("$area area glyph width", 24f, glyph.width, 0f)
                        assertEquals("$area area glyph height", 24f, glyph.height, 0f)
                        assertEquals("$area area glyphs above status", 13f, footer.top - glyph.bottom, 0f)
                    }
                    assertEquals("$area area glyphs aligned", home.center.y, appsGlyph.center.y, 0f)
                    assertEquals("$area space between area glyphs", 9f, appsGlyph.left - home.right, 0f)
                    if (area == ViewPosition.FULL) assertEquals(451f, home.center.y, 0f)
                    if (page == apps) {
                        val caption = bounds("rokid-selected")
                        assertTrue("$area carousel and area glyphs need separate rows", caption.bottom <= home.top - 13f)
                        assertTrue("$area navigation remains above the carousel", bounds("hud-navigation").bottom <= bounds("rokid-icons").top)
                    }
                } else {
                    if (chatStatus == null) chatStatus = fixed
                    assertEquals("$area chat status row anchors", chatStatus, fixed)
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
        val percentage = compose.onNodeWithText("91").assertIsDisplayed()
        val battery = bounds("hud-battery-icon")
        val inactiveApps = compose.onNodeWithContentDescription("Apps").assertIsDisplayed()
        val timeHeight = time.fetchSemanticsNode().boundsInRoot.height
        val percentageHeight = percentage.fetchSemanticsNode().boundsInRoot.height
        assertTrue("Clock should use compact 14 sp text: $timeHeight px", timeHeight in 16f..17f)
        assertTrue("Battery number should use compact 14 sp text: $percentageHeight px", percentageHeight in 16f..17f)
        assertEquals(10f, battery.width, 0f)
        assertEquals(16f, battery.height, 0f)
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
    fun iconFocusLevelsKeepAllFiveLauncherIconsReadable() {
        listOf(1f, 0.70f, 0.45f).forEachIndexed { index, expected ->
            assertEquals(expected, railIconLuminance(index.toFloat()), 0.001f)
        }
        assertEquals(0.45f, railIconLuminance(2.65f), 0.001f)
    }

    private fun bounds(tag: String): Rect =
        compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
}
