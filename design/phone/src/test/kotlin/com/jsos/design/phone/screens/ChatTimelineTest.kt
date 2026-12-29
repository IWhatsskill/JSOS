package com.jsos.design.phone.screens

import android.view.View
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.sample.Samples
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class ChatTimelineTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun opensAtEndAndKeepsReadingPositionUntilReentryOrSessionChange() {
        val ui = mutableStateOf(session("first", emptyList()))
        val open = mutableStateOf(true)
        compose.setContent { JsosPhoneTheme { if (open.value) ChatScreen(ui.value) } }

        compose.runOnIdle { ui.value = session("first", messages(1..40)) }
        compose.onNodeWithText("Line 40").assertIsDisplayed()
        compose.runOnIdle { ui.value = session("first", messages(1..41)) }
        compose.onNodeWithText("Line 41").assertIsDisplayed()

        // In reverse layout index 0 is the footer, index 22 is line 20.
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(22)
        val line = compose.onNodeWithText("Line 20")
        line.assertIsDisplayed()
        val before = line.fetchSemanticsNode().boundsInRoot.top
        compose.runOnIdle { ui.value = session("first", messages(-19..42)) }
        line.assertIsDisplayed()
        assertEquals(before, line.fetchSemanticsNode().boundsInRoot.top, 1f)

        compose.runOnIdle { open.value = false }
        compose.waitForIdle()
        compose.runOnIdle { open.value = true }
        compose.onNodeWithText("Line 42").assertIsDisplayed()

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(22)
        // The display name and list length are identical across the two sessions.
        compose.runOnIdle { ui.value = session("second", messages(101..162)) }
        compose.onNodeWithText("Line 162").assertIsDisplayed()

        // Different gateways can use the same session key.
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(22)
        compose.runOnIdle { ui.value = ui.value.copy(gatewayFingerprint = "another-gateway") }
        compose.onNodeWithText("Line 162").assertIsDisplayed()
    }

    @Test
    fun keyboardMovesComposerByItsHeightOnceAndPreservesTheCurrentReadingAnchor() {
        lateinit var chatView: View
        compose.setContent {
            val view = LocalView.current
            SideEffect { chatView = view }
            JsosPhoneTheme { ChatScreen(session("first", messages(1..40))) }
        }

        val header = compose.onNodeWithText("Work")
        val field = compose.onNode(hasSetTextAction())
        val newest = compose.onNodeWithText("Line 40")
        val keyboardHeight = 250
        fun keyboard(height: Int) {
            compose.runOnIdle {
                val insets = WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height))
                    .setVisible(WindowInsetsCompat.Type.ime(), height > 0)
                    .build()
                ViewCompat.dispatchApplyWindowInsets(chatView, insets)
            }
            compose.waitForIdle()
        }

        keyboard(0)
        val headerTop = header.fetchSemanticsNode().boundsInRoot.top
        val fieldTop = field.fetchSemanticsNode().boundsInRoot.top
        val latestBottom = newest.fetchSemanticsNode().boundsInRoot.bottom
        keyboard(keyboardHeight)
        newest.assertIsDisplayed()
        assertEquals(headerTop, header.fetchSemanticsNode().boundsInRoot.top, 1f)
        assertEquals(fieldTop - keyboardHeight, field.fetchSemanticsNode().boundsInRoot.top, 1f)
        assertEquals(latestBottom - keyboardHeight, newest.fetchSemanticsNode().boundsInRoot.bottom, 1f)
        keyboard(0)
        assertEquals(fieldTop, field.fetchSemanticsNode().boundsInRoot.top, 1f)
        assertEquals(latestBottom, newest.fetchSemanticsNode().boundsInRoot.bottom, 1f)

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(21)
        val older = compose.onNodeWithText("Line 20")
        val readingBottom = older.fetchSemanticsNode().boundsInRoot.bottom
        keyboard(keyboardHeight)
        older.assertIsDisplayed()
        assertEquals(readingBottom - keyboardHeight, older.fetchSemanticsNode().boundsInRoot.bottom, 1f)
        keyboard(0)
        assertEquals(readingBottom, older.fetchSemanticsNode().boundsInRoot.bottom, 1f)
    }

    @Test
    fun loadsOnceAtTheEdgeAndKeepsTheSameRowWhenOlderAndNewerRowsArrive() {
        val ui = mutableStateOf(session("first", messages(51..100)))
        var requests = 0
        compose.setContent {
            JsosPhoneTheme { ChatScreen(ui.value, actions = ChatActions(onLoadOlder = { requests++ })) }
        }
        compose.runOnIdle { assertEquals(0, requests) }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(51)
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, requests) }
        val anchor = compose.onNodeWithText("Line 53").assertIsDisplayed()
        val top = anchor.fetchSemanticsNode().boundsInRoot.top
        compose.runOnIdle { ui.value = session("first", messages(1..101)) }
        anchor.assertIsDisplayed()
        assertEquals(top, anchor.fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.runOnIdle { assertEquals(1, requests) }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(102)
        compose.runOnIdle { assertEquals(2, requests) }
        compose.runOnIdle { ui.value = ui.value.copy(hasOlder = false) }
        compose.onNodeWithText("Line 1").assertIsDisplayed()
    }

    private fun session(
        key: String,
        rows: List<ChatMessage>,
    ): ChatUiState =
        Samples.chat.copy(
            sessionName = "Work",
            sessions = emptyList(),
            sessionKey = key,
            gatewayFingerprint = "first-gateway",
            messages = rows,
            hasOlder = true,
        )

    private fun messages(numbers: IntRange): List<ChatMessage> =
        numbers.map { number ->
            ChatMessage(Author.Assistant, "Agent", "Line $number", id = number.toString())
        }
}
