package com.jsos.design.watch.screens

import com.jsos.design.localization.ProvideUiLanguage

import android.graphics.Bitmap
import android.graphics.Color
import java.io.File
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.protocol.*
import com.jsos.design.watch.JsosWatchTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w192dp-h192dp-round-xhdpi")
class WatchCompanionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun displayLanguageCanBeChangedWhileCoreIsOffline() {
        val choice = mutableStateOf("de")
        compose.setContent {
            ProvideUiLanguage(choice.value) {
                JsosWatchTheme(colors = WatchCoreColors) {
                    WatchCompanion(CompanionState("", current = false), "14:00", false, false,
                        read = {}, stopReading = {}, command = { _, _, _ -> }, dictate = {}, discard = {}, reviewed = {},
                        uiLanguage = choice.value, selectUiLanguage = { choice.value = it })
                }
            }
        }
        compose.onNodeWithText("Regie").performClick()
        compose.onNodeWithContentDescription("Weitere Werkzeuge").performClick()
        compose.onNodeWithText("Oberflächensprache").performScrollTo().performClick()
        compose.onNodeWithText("English").performScrollTo().performClick()
        compose.onNodeWithText("Display language").assertExists()
        compose.onNodeWithText("System").performScrollTo().assertExists()
    }

    @Test fun opticalCentersOn192Dp() = centeredGlyphs()

    @Test @Config(qualifiers = "de-w216dp-h216dp-round-xhdpi")
    fun opticalCentersOn216Dp() = centeredGlyphs()

    private fun centeredGlyphs() {
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, 1.25f)) {
                JsosWatchTheme(colors = WatchCoreColors) { Box(Modifier.fillMaxSize().clip(CircleShape).background(WatchCoreColors.background)) { WatchRegie({}, {}) } }
            }
        }
        val root = compose.onRoot()
        preview("regie-" + root.fetchSemanticsNode().boundsInRoot.width.toInt(), root)
        val bitmap = compose.onNodeWithTag("regie-ring").captureToImage().asAndroidBitmap()
        val diameter = bitmap.width
        assertEquals(diameter, bitmap.height)
        val center = (diameter - 1) / 2f
        val inner = diameter * .277f
        val outer = diameter / 2f
        val middle = (outer + inner) / 2f
        val halo = (diameter * .10f).toInt()
        for ((i, dir) in listOf(0 to -1, 1 to 0, 0 to 1, -1 to 0).withIndex()) {
            val (dx,dy) = dir
            val cx = (center + dx * middle).toInt()
            val cy = (center + dy * middle).toInt()
            var min = Float.POSITIVE_INFINITY
            var max = Float.NEGATIVE_INFINITY
            var count = 0
            for (y in cy-halo..cy+halo) for (x in cx-halo..cx+halo) {
                val p = bitmap.getPixel(x,y)
                val ink = if (i == 0) 0xD97757 else 0xE4DFD4
                if (Color.alpha(p) < 225 || abs(Color.red(p) - Color.red(ink)) > 12 ||
                    abs(Color.green(p) - Color.green(ink)) > 12 || abs(Color.blue(p) - Color.blue(ink)) > 12) continue
                val radius = (x-center)*dx + (y-center)*dy
                min = minOf(min,radius)
                max = maxOf(max,radius)
                count++
            }
            assertTrue("visible glyph $i", count >= 12)
            val marginInside = min - inner
            val marginOutside = outer - max
            assertTrue("glyph $i leaves segment $marginInside / $marginOutside", marginInside > 0 && marginOutside > 0)
            assertEquals("painted optical center $i", marginInside, marginOutside, diameter * .014f)
        }
    }

    private fun preview(name: String, node: SemanticsNodeInteraction) {
        val dir = System.getenv("JSOS_WATCH_PREVIEW_DIR") ?: return
        val image = node.captureToImage().asAndroidBitmap()
        File(dir,"watch-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun companion(state: CompanionState, sent: MutableList<Triple<String,String,String>>) =
        companion({ state }, sent)

    private fun companion(projection: () -> CompanionState, sent: MutableList<Triple<String,String,String>>) {
        compose.setContent { JsosWatchTheme(colors = WatchCoreColors) {
            WatchCompanion(projection(), "10:08", true, false, {}, {}, { ctx,k,v -> sent.add(Triple(ctx,k,v)) }, {}, {}, {})
        } }
    }

    @Test fun chatShowsCompleteAnswerAndNeverStartsCoreLiveOnReading() {
        val text = "Die Schraube sitzt links. ".repeat(20) + "Letzte Zeile."
        val sent = mutableListOf<Triple<String,String,String>>()
        companion(CompanionState("Verbunden", true, WatchSnapshot("owner", sessionName = "Werkstatt",
            connected = true, messages = listOf(WatchMessage("assistant",text)))),sent)
        preview("deck",compose.onRoot())
        compose.onNodeWithText("Werkstatt").performClick()
        compose.onNodeWithText(text).assertExists()
        compose.onNodeWithText("Diktieren").assertIsNotEnabled()
        assertTrue(sent.isEmpty())
    }

    @Test fun stopStaysVisibleDuringALongTranscript() {
        val sent = mutableListOf<Triple<String,String,String>>()
        val snapshot = WatchSnapshot("voice-owner", connected = true, agentName = "Assistent", talkState = "speaking",
            transcript = "Eine sehr lange Antwort. ".repeat(80), capabilities = setOf(WatchWire.LIVE_STOP))
        companion(CompanionState("Verbunden",true,snapshot),sent)
        compose.onNodeWithText("Live Talk").performClick()
        val stop = compose.onNodeWithText("Beenden")
        val before = stop.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        preview("dialog",compose.onRoot())
        compose.onNodeWithText("Antwort lesen").performClick()
        compose.onNodeWithText(snapshot.transcript).assertExists()
        compose.onNodeWithText("Sprachdetails").performClick()
        assertEquals(before,stop.fetchSemanticsNode().boundsInRoot)
        stop.performClick()
        assertEquals(listOf(Triple("voice-owner",WatchWire.LIVE_STOP,"")), sent)
    }

    @Test fun olderOpenChatKeepsItsReadingPositionWhenAnotherMessageArrives() {
        val messages = (0..15).map { WatchMessage("assistant","Nachricht $it","id-$it") }
        val snap = WatchSnapshot("conversation", sessionName = "Werkstatt", messages = messages)
        val live = mutableStateOf(CompanionState("Verbunden",true,snap))
        companion({ live.value },mutableListOf())
        compose.onNodeWithText("Werkstatt").performClick()
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(10)
        val target = compose.onNodeWithText("Nachricht 7")
        val before = target.fetchSemanticsNode().boundsInRoot
        assertTrue(before.height > 0)
        compose.runOnIdle { live.value = live.value.copy(snapshot = snap.copy(messages = messages + WatchMessage("assistant","Neu","id-16"))) }
        assertEquals(before.top,target.fetchSemanticsNode().boundsInRoot.top,1f)
    }

    @Test fun bridgeStopAndChannelReturnAlwaysUseTheSelectedBridgeContext() {
        val sent = mutableListOf<Triple<String,String,String>>()
        val snap = WatchSnapshot("bridge-generation", sessionName = "Auftrag", agentName = "Codex", currentChannel = "bridge",
            connected = true, channels = listOf(WatchOption("bridge","Codex")), capabilities = setOf(WatchWire.SEND,WatchWire.CHANNEL_CLOSE,WatchWire.CHANNEL_STOP))
        companion(CompanionState("Verbunden",true,snap),sent)
        compose.onNodeWithText("Auftrag").performClick()
        compose.onNodeWithText("Antwort stoppen").performScrollTo().performClick()
        compose.onNodeWithText("Kanal wechseln").performScrollTo().performClick()
        compose.onNodeWithText("Core-Chat").performScrollTo().performClick()
        assertEquals(listOf(Triple("bridge-generation",WatchWire.CHANNEL_STOP,""),Triple("bridge-generation",WatchWire.CHANNEL_CLOSE,"")),sent)
    }

    @Test fun wheelSelectsLocallyBeforeOpeningTheGroupedSessionPicker() {
        val sent = mutableListOf<Triple<String,String,String>>()
        val options = listOf(WatchOption("a","Werkstatt","Agent A","Store"),WatchOption("b","Zweiter Chat","Agent B","Team"))
        companion(CompanionState("Verbunden",true,WatchSnapshot("current-owner", connected = true,
            sessions = options, currentSession = "a", capabilities = setOf(WatchWire.SESSION))),sent)
        compose.onNodeWithText("Regie").performClick()
        compose.onNodeWithContentDescription("Sitzungen").performClick()
        assertTrue(sent.isEmpty())
        compose.onNodeWithTag("regie-open").performClick()
        compose.onNodeWithText("Agent B").performScrollTo().performClick()
        compose.onNodeWithText("Zweiter Chat").performScrollTo().performClick()
        assertEquals(listOf(Triple("current-owner",WatchWire.SESSION,"b")),sent)
    }
}
