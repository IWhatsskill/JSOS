package com.jsos.design.hud.render

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.MenuItem
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.hud.document.ViewPosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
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
class HudChatPinTest {
    @get:Rule val compose = createComposeRule()

    private val chat = HudView(position = ViewPosition.BOTTOM, layout = HudLayouts.ROKID_CHAT)
    private val strip = TopStrip(Pulse.READY, "CONNECTED")
    private val question = Message("User", "Question", own = true)

    @Test
    fun pinningKeepsTheCardAndCompanionInPlaceWhileUpdatesAndScrollingContinue() {
        val pinned = mutableStateOf<Boolean?>(false)
        val mode = mutableStateOf(ChatHeightMode.CHAT)
        val reply = mutableStateOf("First answer")
        val scroll = HudConversationScroll()
        lateinit var scope: CoroutineScope
        compose.setContent {
            scope = rememberCoroutineScope()
            val root = Panel(listOf(strip, question, Message("Agent", reply.value)), outlined = false)
            HudDocumentScreen(HudDocument(1, root, chat.copy(chatHeightControl = true)), scroll = scroll,
                chatPinned = pinned.value, chatHeightMode = mode.value)
        }
        fun bounds(tag: String) = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val frame = bounds("rokid-chat-frame")
        val companion = bounds("rokid-chat-badge")
        compose.onNodeWithText("Anpinnen").assertDoesNotExist()
        compose.runOnIdle { mode.value = ChatHeightMode.FOCUSED }
        compose.onNodeWithText("Anpinnen").assertIsDisplayed()
        assertEquals(frame, bounds("rokid-chat-frame"))
        assertEquals(companion, bounds("rokid-chat-badge"))
        compose.runOnIdle { pinned.value = null }
        compose.onNodeWithText("Anpinnen").assertDoesNotExist()
        compose.onNodeWithText("Lösen").assertDoesNotExist()
        compose.runOnIdle { pinned.value = false }
        compose.onNodeWithText("Anpinnen").assertIsDisplayed()
        compose.runOnIdle { pinned.value = true; reply.value = "Latest answer" }
        compose.onNodeWithText("Lösen").assertIsDisplayed()
        compose.onNodeWithText("Latest answer").assertIsDisplayed()
        assertEquals(frame, bounds("rokid-chat-frame"))
        assertEquals(companion, bounds("rokid-chat-badge"))

        compose.runOnIdle { reply.value = (1..50).joinToString("\n") { "Reply line $it" } }
        compose.waitForIdle()
        compose.runOnIdle { mode.value = ChatHeightMode.CHAT; scope.launch { scroll.older() } }
        compose.runOnIdle { assertFalse(scroll.atEnd) }
        compose.onNodeWithText("Tippen zum Ende").assertDoesNotExist()
        compose.onNodeWithText("Lösen").assertDoesNotExist()
        compose.runOnIdle { scope.launch { scroll.toEnd() } }
        compose.runOnIdle { assertTrue(scroll.atEnd); mode.value = ChatHeightMode.FOCUSED }
        compose.onNodeWithText("Lösen").assertIsDisplayed()
        compose.runOnIdle { pinned.value = false }
        compose.onNodeWithText("Anpinnen").assertIsDisplayed()
        assertEquals(frame, bounds("rokid-chat-frame"))
        assertEquals(companion, bounds("rokid-chat-badge"))
    }

    @Test
    fun onlyAFreeRokidTranscriptOffersThePinGesture() {
        val root = Panel(listOf(strip, question), outlined = false)
        val doc = HudDocument(1, root, chat)
        assertTrue(doc.offersChatPin())
        assertFalse(doc.copy(view = HudView()).offersChatPin())
        assertFalse(doc.copy(root = root.copy(outlined = true)).offersChatPin())
        assertFalse(doc.copy(root = root.copy(children = listOf(strip))).offersChatPin())
        for (overlay in listOf(MenuBar(listOf(MenuItem("App"))), ListPanel("Options", emptyList()), StagedInput(0))) {
            assertFalse(doc.copy(root = root.copy(children = root.children + overlay)).offersChatPin())
        }
    }
}
