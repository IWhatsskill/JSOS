package com.jsos.design.phone.screens

import android.graphics.Color
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.sample.Samples
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp-mdpi")
class ComposerInputTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun draftControlsTheActionImmediatelyEvenDuringAReplyOrWhileWaitingForTheGateway() {
        val ui = mutableStateOf(Samples.chat)
        var latest = ""
        var sends = 0
        var steers = 0
        var stops = 0
        var live = 0
        compose.setContent {
            JsosPhoneTheme {
                ChatScreen(ui.value, onTalk = { live++ }, actions = ChatActions(
                    onComposerChange = { latest = it }, latestComposerText = { latest }, onSend = { sends++ },
                    onSteer = { steers++ }, onStopReply = { stops++ },
                ))
            }
        }
        val text = compose.onNode(hasSetTextAction())
        val send = compose.onNodeWithContentDescription("Send")
        val voice = compose.onNodeWithContentDescription("Live Talk")
        voice.performClick()
        text.performTextInput("Hallo")
        send.assertIsEnabled()
        voice.assertDoesNotExist()
        // The screen snapshot for the first keystroke arrives after the whole word was typed.
        compose.runOnIdle { ui.value = ui.value.copy(composerText = "H", sessionReady = false) }
        text.assertTextEquals("Hallo")
        send.assertIsEnabled()
        voice.assertDoesNotExist()
        compose.onNodeWithText("Steer reply").performClick()
        compose.onNodeWithContentDescription("Stop reply").performClick()
        send.performClick()
        compose.runOnIdle {
            assertEquals(1, sends)
            assertEquals(1, steers)
            assertEquals(1, stops)
            assertEquals(1, live)
            ui.value = ui.value.copy(sessionReady = true, composerText = latest)
        }
        text.performTextClearance()
        text.performTextInput("   ")
        voice.assertExists()
        compose.runOnIdle { ui.value = ui.value.copy(composerText = latest, pendingPhotos = 1) }
        send.assertIsEnabled()
        compose.runOnIdle { ui.value = ui.value.copy(pendingPhotos = 0, sendPending = true) }
        send.assertIsNotEnabled()
        voice.assertDoesNotExist()
        compose.runOnIdle { ui.value = ui.value.copy(sendPending = false, pendingPhotos = 1, offline = true) }
        send.assertIsNotEnabled()
    }

    @Test
    fun inactiveKeyboardHidesAfterFiveSecondsAndReopeningStartsAFreshDeadline() {
        lateinit var view: View
        var hides = 0
        var draft = ""
        val keyboard = object : SoftwareKeyboardController {
            override fun show() = Unit
            override fun hide() { hides++ }
        }
        compose.setContent {
            val root = LocalView.current
            val window = LocalWindowInfo.current
            val focused = androidx.compose.runtime.remember(window) {
                object : WindowInfo by window { override val isWindowFocused = true }
            }
            SideEffect { view = root }
            CompositionLocalProvider(LocalWindowInfo provides focused, LocalSoftwareKeyboardController provides keyboard) {
                JsosPhoneTheme { ChatScreen(Samples.chat, actions = ChatActions(onComposerChange = { draft = it })) }
            }
        }
        fun ime(height: Int) = compose.runOnIdle {
            val type = WindowInsetsCompat.Type.ime()
            ViewCompat.dispatchApplyWindowInsets(view, WindowInsetsCompat.Builder()
                .setInsets(type, Insets.of(0, 0, 0, height)).setVisible(type, height > 0).build())
        }
        fun advance(ms: Long) { compose.mainClock.advanceTimeBy(ms); compose.waitForIdle() }
        val editor = compose.onNode(hasSetTextAction())
        compose.mainClock.autoAdvance = false
        editor.performClick()
        ime(240); advance(32)
        val before = hides
        advance(4_000)
        editor.performTextInput("Entwurf"); advance(32)
        advance(4_800)
        compose.runOnIdle { assertEquals(before, hides) }
        advance(300)
        compose.runOnIdle { assertEquals(before + 1, hides); assertEquals("Entwurf", draft) }
        editor.assertTextEquals("Entwurf")
        ime(0); advance(32); ime(240); advance(32)
        advance(5_100)
        compose.runOnIdle { assertEquals(before + 2, hides) }
        ime(0); advance(32); ime(240); advance(32)
        compose.onNodeWithContentDescription("Chat tools").performClick(); advance(160)
        val inMenu = hides
        advance(5_100)
        compose.runOnIdle { assertEquals(inMenu, hides) }
    }

    @Test
    fun composerGlyphsAndSendOutlineAreCenteredOnASmallPixelViewport() {
        compose.setContent { JsosPhoneTheme { ChatScreen(Samples.chat) } }
        var centerY: Float? = null
        fun centered(label: String) {
            val button = compose.onNode(hasClickAction() and hasContentDescription(label))
            val icon = compose.onNodeWithContentDescription(label, useUnmergedTree = true)
            val bounds = button.fetchSemanticsNode().boundsInRoot
            val glyph = icon.fetchSemanticsNode().boundsInRoot
            assertEquals(label, bounds.center.x, glyph.center.x, 1f)
            assertEquals(label, bounds.center.y, glyph.center.y, 1f)
            centerY?.let { assertEquals(label, it, bounds.center.y, 1f) } ?: run { centerY = bounds.center.y }
            assertTrue(label, bounds.left >= 0f && bounds.right <= 360f)
            val image = icon.captureToImage().asAndroidBitmap()
            val bg = image.getPixel(0,0)
            fun distance(pixel: Int) = abs(Color.red(pixel) - Color.red(bg)) + abs(Color.green(pixel) - Color.green(bg)) + abs(Color.blue(pixel) - Color.blue(bg))
            val painted = buildList {
                for (y in 0 until image.height) for (x in 0 until image.width) {
                    if (distance(image.getPixel(x,y)) > 80) add(x to y)
                }
            }
            assertTrue("No rendered ink for $label", painted.isNotEmpty())
            val left = painted.minOf { it.first }; val right = painted.maxOf { it.first }
            val top = painted.minOf { it.second }; val bottom = painted.maxOf { it.second }
            assertTrue("$label ink offset x: $left/$right", abs(left - (image.width - 1 - right)) <= 2)
            assertTrue("$label ink offset y: $top/$bottom", abs(top - (image.height - 1 - bottom)) <= 2)
            if (label == "Senden") {
                val upper = painted.filter { it.second < image.height / 2 }.map { it.first }.toSet()
                val lower = painted.filter { it.second > image.height / 2 }.map { it.first }.toSet()
                assertTrue("The arrowhead must point up", upper.size > lower.size + 3)
                val frame = button.captureToImage().asAndroidBitmap()
                val x = frame.width / 2
                val upperRing = (0 until frame.height/4).filter { distance(frame.getPixel(x,it)) > 80 }
                val lowerRing = (3*frame.height/4 until frame.height).filter { distance(frame.getPixel(x,it)) > 80 }
                assertTrue("The send outline must be visible above and below the arrow", upperRing.isNotEmpty() && lowerRing.isNotEmpty())
                assertTrue("Send outline vertical margins", abs(upperRing.first() - (frame.height - 1 - lowerRing.last())) <= 2)
            }
        }
        centered("Chat tools"); centered("Dictate"); centered("Live Talk")
        compose.onNode(hasSetTextAction()).performTextInput("Nachricht")
        centered("Send")
    }
}

