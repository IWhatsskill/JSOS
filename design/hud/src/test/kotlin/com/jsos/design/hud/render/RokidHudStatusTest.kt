package com.jsos.design.hud.render

import android.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMeasurement
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudNavigation
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.HudWeather
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.ListRow
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.MenuItem
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.hud.document.ViewPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w320dp-h427dp-hdpi")
class RokidHudStatusTest {
    @get:Rule val compose = createComposeRule()

    private val navigation = HudNavigation("In 120 m rechts, danach links", "right", "120 m", "left")
    private val weather = HudWeather(-3, 73, true)

    private fun document(home: Boolean, view: HudView, pulse: Pulse = Pulse.READY, draft: StagedInput? = null): HudDocument {
        val content = if (home) listOf(MenuBar(listOf(MenuItem("Chat", "chat")), selected = -1, launcher = true))
        else listOfNotNull(TopStrip(pulse, "Connected"), Message("Agent", "Hallo"), draft)
        return HudDocument(1, Panel(content, outlined = false), view)
    }

    private val defaultView = HudView(position = ViewPosition.MID, layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ROKID)

    @Test
    fun measuredBatteryFillsTheActualIconOnHomeAndInChat() {
        val doc = mutableStateOf(document(true, defaultView))
        val percent = mutableStateOf<Int?>(0)
        compose.setContent { HudDocumentScreen(doc.value, battery = percent.value) }
        for (onHome in listOf(true, false)) {
            compose.runOnIdle { doc.value = document(onHome, defaultView) }
            for (level in listOf(0, 50, 100)) {
                compose.runOnIdle { percent.value = level }
                compose.onNodeWithText("$level").assertIsDisplayed()
                val bitmap = compose.onNodeWithTag("hud-battery-icon").captureToImage().asAndroidBitmap()
                val x = bitmap.width / 2
                val upper = Color.green(bitmap.getPixel(x, bitmap.height / 3))
                val lower = Color.green(bitmap.getPixel(x, bitmap.height * 3 / 4))
                assertEquals("Lower fill at $level%, home=$onHome", level >= 50, lower > 110)
                assertEquals("Upper fill at $level%, home=$onHome", level == 100, upper > 110)
            }
            compose.runOnIdle { percent.value = null }
            compose.onNodeWithTag("hud-battery-icon").assertDoesNotExist()
            compose.onNodeWithText("0").assertDoesNotExist()
        }
    }

    @Test
    fun uprightBatteryAndMeasurementStayFixedWhenThePercentageGainsADigit() {
        val percent = mutableStateOf(99)
        val view = defaultView.copy(measurement = HudMeasurement("Puls · R08", "82 bpm", "Einzelmessung", 1_800_000_000_000L))
        compose.setContent { HudDocumentScreen(document(true, view), battery = percent.value) }

        val battery = bounds("hud-battery-icon")
        val digits = bounds("hud-battery-level")
        val reading = bounds("hud-measurement")
        assertTrue("The battery is upright", battery.height > battery.width)
        assertTrue("The icon sits between the measurement and the number", reading.right < battery.left && battery.right < digits.left)
        assertEquals(2f, digits.left - battery.right, 1f)
        compose.onNodeWithText("82 bpm").assertIsDisplayed()
        compose.onNodeWithText("99").assertIsDisplayed()

        compose.runOnIdle { percent.value = 100 }
        compose.onNodeWithText("100").assertIsDisplayed()
        assertEquals(battery, bounds("hud-battery-icon"))
        assertEquals(digits, bounds("hud-battery-level"))
        assertEquals(reading, bounds("hud-measurement"))
    }

    @Test
    fun chargingBoltCutsThroughNearlyFullFillAndClearsWhenUnplugged() {
        val percent = mutableStateOf<Int?>(95)
        val mark = mutableStateOf(HudBatteryMark.NONE)
        val doc = mutableStateOf(document(true, defaultView))
        compose.setContent { HudDocumentScreen(doc.value, battery = percent.value, batteryMark = mark.value) }

        fun pixels() = compose.onNodeWithTag("hud-battery-icon").captureToImage().asAndroidBitmap()
        val before = pixels()
        val frame = bounds("hud-battery-icon")
        compose.runOnIdle { mark.value = HudBatteryMark.CHARGING }
        compose.onNodeWithContentDescription("Glasses charging").assertIsDisplayed()
        compose.onNodeWithText("95").assertIsDisplayed()
        assertEquals(frame, bounds("hud-battery-icon"))
        val lit = pixels()
        var darkBoltPixels = 0
        for (y in 1 until lit.height - 1) {
            for (x in lit.width / 4 until lit.width * 2 / 3) {
                if (Color.green(before.getPixel(x, y)) - Color.green(lit.getPixel(x, y)) > 90) darkBoltPixels++
            }
        }
        assertTrue("A nearly full battery must contain a clearly contrasting bolt", darkBoltPixels >= 5)
        compose.runOnIdle { mark.value = HudBatteryMark.NONE }
        assertTrue("Disconnect restores the original icon", before.sameAs(pixels()))

        compose.runOnIdle { percent.value = 100 }
        val unpluggedFull = pixels()
        compose.runOnIdle { mark.value = HudBatteryMark.CHARGING }
        val boltAt100 = pixels()
        compose.runOnIdle { mark.value = HudBatteryMark.FULL_PLUGGED }
        compose.onNodeWithContentDescription("Glasses fully charged").assertIsDisplayed()
        val plugAt100 = pixels()
        assertTrue("Full + plugged must differ from active charging", !plugAt100.sameAs(boltAt100))
        assertTrue("Full + plugged must differ from full + unplugged", !plugAt100.sameAs(unpluggedFull))
        val pinRow = plugAt100.height * 7 / 18
        val middle = plugAt100.width / 2
        val gap = Color.green(plugAt100.getPixel(middle, pinRow))
        val contacts = listOf(middle - 2, middle + 2).map { x -> Color.green(plugAt100.getPixel(x, pinRow)) }
        assertTrue("Two separate plug contacts", contacts.all { gap > it + 70 })
        compose.runOnIdle { mark.value = HudBatteryMark.NONE }
        assertTrue("Full + unplugged restores the original icon", unpluggedFull.sameAs(pixels()))

        compose.runOnIdle { mark.value = HudBatteryMark.CHARGING; percent.value = null }
        compose.onNodeWithContentDescription("Glasses charging").assertIsDisplayed()
        compose.onNodeWithText("0").assertDoesNotExist()
        compose.runOnIdle { doc.value = document(false, defaultView.copy(layout = HudLayouts.CLASSIC)) }
        compose.onNodeWithContentDescription("Glasses charging").assertIsDisplayed()
        compose.runOnIdle { doc.value = document(false, defaultView.copy(layout = HudLayouts.CLASSIC, weatherEnabled = true)) }
        compose.onNodeWithContentDescription("Glasses charging").assertIsDisplayed()
    }

    @Test
    fun navigationSleepUsesTheSameHeaderOnHomeAndInChatAndUpdatesTheTurn() {
        val routed = defaultView.copy(navigation = navigation, navigationActive = true)
        val doc = mutableStateOf(document(true, routed))
        val navigationOnly = mutableStateOf(false)
        compose.setContent {
            HudDocumentScreen(doc.value, battery = 91, navigationOnly = navigationOnly.value)
        }
        for (onHome in listOf(true, false)) {
            compose.runOnIdle {
                doc.value = document(onHome, routed)
                navigationOnly.value = false
            }
            val header = bounds("hud-navigation")
            compose.runOnIdle { navigationOnly.value = true }
            assertEquals(header, bounds("hud-navigation"))
            compose.onNodeWithTag("hud-clock").assertDoesNotExist()
            compose.onNodeWithText("Hallo").assertDoesNotExist()
            compose.runOnIdle {
                doc.value = document(onHome, routed.copy(navigation = HudNavigation("60 m links", "left", "60 m")))
            }
            compose.onNodeWithText("60 m").assertIsDisplayed()
            compose.onNodeWithTag("hud-arrow-left").assertIsDisplayed()
        }
        compose.runOnIdle { doc.value = document(false, routed.copy(navigation = null)) }
        compose.onNodeWithTag("hud-navigation").assertIsDisplayed()
        compose.runOnIdle { doc.value = document(false, defaultView) }
        compose.onNodeWithTag("hud-navigation").assertDoesNotExist()
    }

    @Test
    fun chatFooterRemainsFixedAsGuidanceWeatherVoiceAndPhotosChange() {
        val doc = mutableStateOf(document(false, defaultView))
        compose.setContent { HudDocumentScreen(doc.value, battery = 91) }
        val clock = bounds("hud-clock")
        val battery = compose.onNodeWithText("91").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val frame = bounds("rokid-chat-frame")
        val companion = bounds("rokid-chat-badge")
        val withData = defaultView.copy(weather = weather, navigation = navigation)
        compose.runOnIdle { doc.value = document(false, withData) }
        val direction = bounds("hud-navigation")
        assertTrue(direction.bottom <= frame.top && direction.left > frame.center.x)
        assertTrue(bounds("hud-arrow-right").height > bounds("hud-arrow-left").height)
        compose.runOnIdle { doc.value = document(false, withData, draft = StagedInput(0, "Senden", selected = 0)) }
        val sendSlot = compose.onNodeWithText("SEND").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val states = listOf(
            Pulse.READY to null,
            Pulse.LISTEN to StagedInput(0, listening = true),
            Pulse.HEAR to StagedInput(0, "Hallo", listening = true),
            Pulse.READY to StagedInput(1, "Foto dazu", selected = 1),
        )
        for ((pulse, input) in states) {
            compose.runOnIdle { doc.value = document(false, withData, pulse, input) }
            assertEquals(clock, bounds("hud-clock"))
            assertEquals(frame, bounds("rokid-chat-frame"))
            assertEquals(companion, bounds("rokid-chat-badge"))
            assertEquals(battery, compose.onNodeWithText("91").assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
            val outsideClock = bounds("hud-weather")
            assertTrue(outsideClock.left >= clock.right && outsideClock.right < battery.left)
            assertEquals("Navigation must stay put during $pulse", direction, bounds("hud-navigation"))
            assertTrue(direction.bottom <= clock.top)
            compose.onNodeWithText("120 m").assertIsDisplayed()
            if (input?.photos == 1) {
                val send = compose.onNodeWithText("SEND").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertEquals("The SEND slot must stay put when a photo is added", sendSlot, send)
                assertTrue(send.bottom <= clock.top)
                assertTrue(bounds("hud-navigation").bottom <= send.top)
            }
        }
        compose.runOnIdle { doc.value = document(false, defaultView) }
        compose.onNodeWithTag("hud-weather").assertDoesNotExist()
        compose.onNodeWithTag("hud-navigation").assertDoesNotExist()
        assertEquals(clock, bounds("hud-clock"))

        compose.runOnIdle { doc.value = document(true, withData) }
        compose.onNodeWithTag("hud-weather").assertIsDisplayed()
        compose.onNodeWithTag("hud-navigation").assertIsDisplayed()
        compose.runOnIdle { doc.value = document(true, defaultView) }
        compose.onNodeWithTag("hud-weather").assertDoesNotExist()
        compose.onNodeWithTag("hud-navigation").assertDoesNotExist()
    }

    @Test
    fun weatherStaysInMenusAndOldLocationsNeverLookCurrent() {
        val fixed = java.time.Clock.fixed(java.time.Instant.ofEpochSecond(1_800_000_000L), java.time.ZoneOffset.UTC)
        val state = mutableStateOf(defaultView.copy(weatherEnabled = true))
        val root = Panel(listOf(ListPanel("Einstellungen", listOf(ListRow("Anzeige", selected = true)))), outlined = false)
        compose.setContent {
            CompositionLocalProvider(LocalRokidClock provides fixed) {
                HudDocumentScreen(HudDocument(1, root, state.value), battery = 100)
            }
        }
        compose.onNodeWithText("–").assertIsDisplayed()
        val left = bounds("hud-weather").left
        val top = bounds("hud-clock").top
        compose.runOnIdle { state.value = state.value.copy(weather = weather.copy(cachedObservedAt = fixed.instant().epochSecond - 1200)) }
        compose.onNodeWithText("-3°", substring = true).assertIsDisplayed()
        compose.onNodeWithText("20 min ago", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("20 min ago", substring = true).assertIsDisplayed()
        assertEquals(left, bounds("hud-weather").left, .5f)
        assertEquals(top, bounds("hud-clock").top, .5f)
        compose.runOnIdle { state.value = state.value.copy(weather = weather.copy(cachedObservedAt = fixed.instant().epochSecond - 3660)) }
        compose.onNodeWithText("–").assertIsDisplayed()
        compose.runOnIdle { state.value = defaultView }
        compose.onNodeWithTag("hud-weather").assertDoesNotExist()
    }

    private fun bounds(tag: String): Rect =
        compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
}
