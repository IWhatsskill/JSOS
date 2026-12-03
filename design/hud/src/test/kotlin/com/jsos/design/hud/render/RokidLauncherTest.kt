package com.jsos.design.hud.render

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.MenuItem
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.ViewSize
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
class RokidLauncherTest {
    @get:Rule val compose = createComposeRule()

    private val items = listOf(
        MenuItem("Chat", "chat"), MenuItem("Kamera", "camera"), MenuItem("Terminal", "code"),
        MenuItem("Sprache", "mic"), MenuItem("Einstellungen", "settings"), MenuItem("Sitzungen", "sessions"),
    )

    @Test
    fun fullRotationsKeepMovingAcrossBothSeams() {
        var slot = 0
        for (next in 1..items.size * 3) {
            slot = nextRailSlot(slot, next % items.size, items.size)
            assertEquals(next, slot)
        }
        for (next in slot - 1 downTo -items.size * 2) {
            slot = nextRailSlot(slot, Math.floorMod(next, items.size), items.size)
            assertEquals(next, slot)
        }
        assertEquals(0, nextRailSlot(0, 0, 1))
    }

    @Test
    fun homeLeavesTheFieldFreeAndOnlyTheFocusedAppIsNamedInTheCarousel() {
        val selected = mutableStateOf(-1)
        compose.setContent {
            val root = Panel(listOf(MenuBar(items, selected.value, launcher = true)), outlined = false)
            HudDocumentScreen(HudDocument(1, root, HudView(menuStyle = HudMenuStyles.ROKID)), battery = 76)
        }
        compose.onNodeWithTag("rokid-home").assertIsDisplayed()
        compose.onNodeWithTag("rokid-icons").assertDoesNotExist()
        compose.onNodeWithText("76%").assertIsDisplayed()
        items.forEach { compose.onAllNodesWithText(it.label).assertCountEquals(0) }
        captureIfRequested("rokid-home")
        for (index in listOf(0, items.lastIndex, 0, 2)) {
            compose.runOnIdle { selected.value = index }
            compose.onNodeWithTag("rokid-apps").assertIsDisplayed()
            compose.onNodeWithTag("rokid-icons").assertIsDisplayed()
            compose.onNodeWithText(items[index].label).assertIsDisplayed()
            items.filterIndexed { i, _ -> i != index }.forEach { compose.onAllNodesWithText(it.label).assertCountEquals(0) }
        }
        captureIfRequested("rokid-apps")
        compose.runOnIdle { selected.value = -1 }
        compose.onNodeWithTag("rokid-icons").assertDoesNotExist()
        compose.onNodeWithTag("rokid-selected").assertDoesNotExist()
        compose.onNodeWithTag("rokid-home").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h427dp-hdpi")
    fun jarvisLauncherKeepsTheMenuCenteredAndShowsOnlyTheSelectedMeasurement() {
        val selected = mutableStateOf(1)
        val reading = mutableStateOf<com.jsos.core.hud.document.HudMeasurement?>(null)
        val position = mutableStateOf(com.jsos.core.hud.document.ViewPosition.MID)
        val viewSize = mutableStateOf(ViewSize.NORMAL)
        compose.setContent {
            val root = Panel(listOf(MenuBar(items, selected.value, launcher = true)), outlined = false)
            androidx.compose.runtime.CompositionLocalProvider(LocalRokidClock provides java.time.Clock.fixed(
                java.time.Instant.parse("2026-12-03T09:41:00Z"), java.time.ZoneOffset.UTC)) {
                HudDocumentScreen(HudDocument(1, root, HudView(menuStyle = HudMenuStyles.ROKID, segmentedLauncher = true,
                    position = position.value, size = viewSize.value, measurement = reading.value)), battery = 76)
            }
        }
        compose.onNodeWithText("Kamera").assertIsDisplayed()
        val footer = compose.onNodeWithTag("rokid-card-footer").fetchSemanticsNode().boundsInRoot
        val initialIcons = compose.onNodeWithTag("rokid-icons").fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithTag("rokid-selected").fetchSemanticsNode().boundsInRoot
        assertEquals(footer.center.x, initialIcons.center.x, 1f)
        assertEquals(initialIcons.center.x, title.center.x, 1f)
        assertTrue(initialIcons.top >= 123f && title.bottom < footer.top)
        compose.onNodeWithTag("hud-measurement").assertDoesNotExist()
        val normalRail = compose.onNodeWithTag("rokid-icons").captureToImage().asAndroidBitmap()
        compose.runOnIdle { viewSize.value = ViewSize.COMPACT }
        val compactRail = compose.onNodeWithTag("rokid-icons").captureToImage().asAndroidBitmap()
        assertTrue("Chat text size preserves the launcher glyphs", normalRail.sameAs(compactRail))
        for (area in com.jsos.core.hud.document.ViewPosition.entries) {
            compose.runOnIdle { position.value = area }
            val icons = compose.onNodeWithTag("rokid-icons").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val caption = compose.onNodeWithTag("rokid-selected").fetchSemanticsNode().boundsInRoot
            val bottom = compose.onNodeWithTag("rokid-card-footer").fetchSemanticsNode().boundsInRoot
            assertEquals(icons.center.x, bottom.center.x, 1f)
            assertTrue(icons.top >= 123f && icons.bottom <= caption.top && caption.bottom <= bottom.top)
            assertTrue("The launcher glyphs keep their size at every position",
                compactRail.sameAs(compose.onNodeWithTag("rokid-icons").captureToImage().asAndroidBitmap()))
            if (area == com.jsos.core.hud.document.ViewPosition.FULL) captureIfRequested("jarvis-apps")
        }
        compose.runOnIdle { position.value = com.jsos.core.hud.document.ViewPosition.MID }
        compose.runOnIdle {
            reading.value = com.jsos.core.hud.document.HudMeasurement("Tempo", "5 km/h", "Pixel · GPS")
            selected.value = items.lastIndex
        }
        compose.onNodeWithTag("hud-measurement").assertIsDisplayed()
        compose.onNodeWithText("5 km/h").assertIsDisplayed()
        assertEquals(initialIcons, compose.onNodeWithTag("rokid-icons").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithText("76%").assertIsDisplayed()
        compose.runOnIdle { selected.value = 0; reading.value = null }
        compose.onNodeWithText("Chat").assertIsDisplayed()
        compose.onNodeWithTag("hud-measurement").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w320dp-h427dp-hdpi")
    fun jarvisHasAFreeGlyphAndOneSeparateArcInFullAndCompactMenus() {
        val full = mutableStateOf(true)
        val selected = mutableStateOf(1)
        compose.setContent {
            val root = Panel(listOf(MenuBar(items, selected = selected.value, launcher = full.value)), outlined = false)
            HudDocumentScreen(HudDocument(1, root, HudView(size = ViewSize.COMPACT, menuStyle = HudMenuStyles.ROKID,
                segmentedLauncher = true, position = com.jsos.core.hud.document.ViewPosition.MID)), battery = 76)
        }
        for (isFull in listOf(true, false)) {
            for (index in 0..2) {
                compose.runOnIdle { full.value = isFull; selected.value = index }
                val image = compose.onNodeWithTag("rokid-icons").captureToImage().asAndroidBitmap()
                val name = items[index].label
                assertGlyphAndArc(image, isFull, name)
                compose.onNodeWithText(name).assertIsDisplayed()
                items.filter { it.label != name }.forEach { compose.onAllNodesWithText(it.label).assertCountEquals(0) }
            }
        }
    }

    private fun assertGlyphAndArc(image: Bitmap, isFull: Boolean, name: String) {
        val centerX = image.width / 2
        val radius = if (isFull) 34 else 15
        val center = centerX - radius..centerX + radius
        fun lit(x: Int, y: Int) = android.graphics.Color.green(image.getPixel(x, y)) > 36
        val rows = (0 until image.height).filter { y -> center.any { x -> lit(x, y) } }
        val gaps = rows.zipWithNext().filter { (a, b) -> b - a > 1 }
        assertEquals("$name: one glyph and one detached arc", 1, gaps.size)
        val (iconBottom, arcTop) = gaps.single()
        val free = arcTop - iconBottom - 1
        val desiredGap = when {
            isFull && name == "Kamera" -> 9..10
            isFull -> 4..10
            else -> 2..6
        }
        assertTrue("$name: $free empty rows in full=$isFull", free in desiredGap)
        val glyph = center.filter { x -> (rows.first()..iconBottom).any { y -> lit(x, y) } }
        val width = glyph.last() - glyph.first() + 1
        val desiredWidth = when {
            isFull && name == "Kamera" -> 33..35
            isFull -> 32..38
            else -> 14..18
        }
        assertTrue("$name: focused glyph width $width", width in desiredWidth)
        assertEquals(centerX.toFloat(), (glyph.first() + glyph.last() + 1) / 2f, 1f)
        if (name == "Kamera") {
            for (side in listOf(0 until center.first, (center.last + 1) until image.width)) {
                val neighbor = side.filter { x -> (0 until image.height).any { y -> lit(x, y) } }
                val neighborWidth = neighbor.last() - neighbor.first() + 1
                assertTrue("Reduced neighbor width $neighborWidth", neighborWidth in (if (isFull) 22..26 else 10..14))
            }
        }
        assertTrue("A shallow mark below the glyph", rows.last() - arcTop <= (if (isFull) 5 else 3))
        val arc = center.filter { x -> (arcTop..rows.last()).any { y -> lit(x, y) } }
        assertEquals(centerX.toFloat(), (arc.first() + arc.last() + 1) / 2f, 1f)
        assertTrue("No frames or connecting strokes beside the active icon", (0 until image.height).all { y ->
            (centerX + radius + 1..centerX + image.width / 6).none { x -> lit(x, y) }
        })
    }

    private fun captureIfRequested(name: String) {
        val directory = System.getenv("JSOS_HUD_PREVIEW_DIR") ?: return
        val target = File(directory, "$name.png")
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        target.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
