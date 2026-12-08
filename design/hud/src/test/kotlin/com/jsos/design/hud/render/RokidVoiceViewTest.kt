package com.jsos.design.hud.render

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudCompanionPhase
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.ListRow
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.MenuItem
import com.jsos.core.hud.document.Message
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
import java.io.File

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w480dp-h640dp-mdpi")
class RokidVoiceViewTest {
    @get:Rule val compose = createComposeRule()

    private val controls = MenuBar(
        listOf(MenuItem("Show chat panel", "chat"), MenuItem("STOP", "stop")), selected = 1,
    )

    private fun document(phase: HudCompanionPhase, voiceOnly: Boolean = true): HudDocument =
        HudDocument(
            1,
            Panel(
                listOf(TopStrip(Pulse.LIVE, ""),
                    if (phase == HudCompanionPhase.THINKING) Message("You", "What's next?", own = true)
                    else Message("Agent", "A reply in the conversation")),
                outlined = false,
            ),
            HudView(layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ROKID,
                voiceOnly = voiceOnly, windowId = 6L, companion = phase, chatTools = controls,
                microphoneTurn = if (phase == HudCompanionPhase.LISTENING) 21L else 0L,
                speakerTurn = if (phase == HudCompanionPhase.SPEAKING) 22L else 0L),
        )

    private fun update(change: () -> Unit) {
        compose.runOnIdle {
            change()
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
    }

    @Test
    fun biggerVoiceAvatarStaysCenteredWhenItsControlsAppearAndPromptsTakePrecedence() {
        val chat = document(HudCompanionPhase.IDLE, voiceOnly = false)
        val state = mutableStateOf(chat)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1.5f)) { HudDocumentScreen(state.value) }
        }
        val panelHead = compose.onNodeWithTag("rokid-chat-badge").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { state.value = document(HudCompanionPhase.IDLE) }
        val stage = compose.onNodeWithTag("rokid-voice-avatar").fetchSemanticsNode().boundsInRoot
        assertTrue(stage.width > panelHead.width * 2f)
        assertTrue(kotlin.math.abs(stage.center.x - 240f) <= 1f)
        compose.onNodeWithText("A reply in the conversation").assertDoesNotExist()
        compose.onNodeWithText("Show chat panel").assertDoesNotExist()

        compose.runOnIdle {
            val root = state.value.root as Panel
            state.value = state.value.copy(revision = 2L, root = root.copy(children = root.children + controls))
        }
        compose.onNodeWithText("STOP").assertIsDisplayed()
        compose.runOnIdle {
            val root = state.value.root as Panel
            state.value = state.value.copy(revision = 3L, root = root.copy(
                children = root.children.dropLast(1) + controls.copy(selected = 0),
            ))
        }
        compose.onNodeWithText("Show chat panel").assertIsDisplayed()
        assertEquals(stage, compose.onNodeWithTag("rokid-voice-avatar").fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle {
            state.value = state.value.copy(revision = 4L, root = Panel(
                listOf(ListPanel("Question", listOf(ListRow("Continue", selected = true)), question = true)), outlined = false,
            ))
        }
        compose.onNodeWithTag("rokid-voice-avatar").assertDoesNotExist()
        compose.onNodeWithText("Continue").assertIsDisplayed()
        compose.runOnIdle { state.value = chat.copy(revision = 5L) }
        compose.onNodeWithText("A reply in the conversation").assertIsDisplayed()
    }

    @Test
    fun aBriefSpeechPauseSurvivesMovingTheCompanionIntoTheVoiceView() {
        val speech = document(HudCompanionPhase.SPEAKING, voiceOnly = false)
        val state = mutableStateOf(speech)
        val level = mutableFloatStateOf(.9f)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1.5f)) { HudDocumentScreen(state.value, speakerLevel = level) }
        }
        compose.mainClock.advanceTimeBy(260)
        update { level.floatValue = 0f }
        update { state.value = speech.copy(revision = 2, view = speech.view.copy(voiceOnly = true)) }
        compose.mainClock.advanceTimeBy(230)
        val paused = avatar()
        assertTrue("The resting center bar stays visible on the speaking face during a pause", centerBar(paused) > 0)
        update { level.floatValue = .9f }
        compose.mainClock.advanceTimeBy(230)
        assertTrue(centerBar(avatar()) > centerBar(paused))
    }

    @Test fun nativeListeningPreview() = preview(HudCompanionPhase.LISTENING)
    @Test fun nativeThinkingPreview() = preview(HudCompanionPhase.THINKING)
    @Test fun nativeSpeakingPreview() = preview(HudCompanionPhase.SPEAKING)

    private fun preview(phase: HudCompanionPhase) {
        val level = mutableFloatStateOf(.72f)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1.5f)) {
                HudDocumentScreen(document(phase), microphoneLevel = level, speakerLevel = level)
            }
        }
        compose.mainClock.advanceTimeBy(240)
        compose.onNodeWithTag("rokid-voice-avatar").assertIsDisplayed()
        compose.onNodeWithText("A reply in the conversation").assertDoesNotExist()
        if (phase == HudCompanionPhase.THINKING) {
            val face = avatar()
            val lowerRight = (face.width * 57 / 72 until face.width).sumOf { x ->
                (face.height * 35 / 48 until face.height).count { y -> Color.green(face.getPixel(x, y)) > 40 }
            }
            assertEquals("Thinking is shown by the face alone", 0, lowerRight)
        }
        val path = System.getenv("JSOS_HUD_PREVIEW_DIR") ?: return
        val frame = compose.onRoot().captureToImage().asAndroidBitmap()
        File(path, "voice-view-${phase.name.lowercase()}.png").outputStream().use {
            assertTrue(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private fun avatar(): Bitmap = compose.onNodeWithTag("rokid-voice-avatar").captureToImage().asAndroidBitmap()

    private fun centerBar(bitmap: Bitmap): Int =
        (bitmap.height * 17 / 48..bitmap.height * 32 / 48).count {
            Color.green(bitmap.getPixel(bitmap.width / 2, it)) > 120
        }
}
