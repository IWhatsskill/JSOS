package com.jsos.design.phone.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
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
class ConversationActionsTest {
    @get:Rule val compose = createComposeRule()

    private val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    @Test
    fun steeringAndStoppingHaveSeparateTouchTargets() {
        var steers = 0
        var stops = 0
        var draft by mutableStateOf("One change")
        compose.setContent {
            JsosPhoneTheme {
                ChatScreen(
                    Samples.chat.copy(offline = false, sessionReady = false, composerText = draft),
                    actions = ChatActions(
                        onSteer = { steers++; draft = "" },
                        onStopReply = { stops++ },
                    ),
                )
            }
        }
        val steer = compose.onNodeWithText("Steer reply")
        val stop = compose.onNodeWithContentDescription("Stop reply")
        val firstRect = steer.fetchSemanticsNode().boundsInRoot
        val stopRect = stop.fetchSemanticsNode().boundsInRoot
        steer.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, steers)
            assertEquals(0, stops)
        }
        steer.assertIsNotEnabled()
        assertEquals(stopRect, stop.fetchSemanticsNode().boundsInRoot)
        stop.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, steers)
            assertEquals(1, stops)
        }
        org.junit.Assert.assertTrue(firstRect.right + stopRect.width <= stopRect.left)
    }

    @Test
    fun accessUnderPlusSeparatesInheritedFullFromExplicitChoice() {
        val inherited = ChatAccessState(sessionId = "one", agentDefault = "full", canChange = true)
        var access by mutableStateOf(inherited)
        val changes = mutableListOf<Pair<ChatAccessState, String?>>()
        var refreshes = 0
        compose.setContent {
            JsosPhoneTheme {
                ChatScreen(
                    Samples.chat.copy(access = access),
                    actions = ChatActions(
                        onOpenAccess = { refreshes++ },
                        onSelectAccess = { shown, mode -> changes.add(shown to mode) },
                    ),
                )
            }
        }
        compose.onNodeWithContentDescription("Chat tools").performClick()
        compose.onNodeWithText("Full access").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Access").performClick()
        compose.onAllNodes(radio).assertCountEquals(5)
        compose.onAllNodes(radio and isSelected()).assertCountEquals(1)
        val agent = compose.onNode(radio and hasText("Agent default"))
        val guarded = compose.onNode(radio and hasText("Ask me"))
        val full = compose.onNode(radio and hasText("Full access") and hasText("Default"))
        agent.assertIsSelected()
        full.performScrollTo().assertIsNotSelected().assertIsNotEnabled()
        full.performTouchInput { click() }
        compose.runOnIdle { assertEquals(emptyList<Pair<ChatAccessState, String?>>(), changes) }

        guarded.performScrollTo().performClick()
        guarded.assertIsNotSelected()
        agent.assertIsSelected()
        compose.runOnIdle {
            assertEquals(1, refreshes)
            assertEquals(listOf(inherited to "guarded"), changes)
            access = inherited.copy(selected = "guarded")
        }
        agent.assertIsNotSelected()
        guarded.assertIsSelected()
        full.assertIsNotSelected()
        compose.onAllNodes(radio and isSelected()).assertCountEquals(1)
    }

    @Test
    fun accessKeepsUnknownUnselectedAndBlocksUnconfirmedWrites() {
        var access by mutableStateOf(ChatAccessState())
        var writes = 0
        compose.setContent {
            JsosPhoneTheme { ChatAccessMenu(access, {}, { _, _ -> writes++ }, {}) }
        }
        compose.onAllNodes(radio).assertCountEquals(5)
        compose.onAllNodes(radio and isSelected()).assertCountEquals(0)
        val readOnly = compose.onNode(radio and hasText("Read only"))
        readOnly.performScrollTo().assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(0, writes)
            access = ChatAccessState(sessionId = "one", selected = "read-only", pending = true, canChange = true)
        }
        compose.onNodeWithText("Applying change…").assertIsDisplayed()
        readOnly.assertIsSelected()
        compose.onNode(radio and hasText("Ask me")).performScrollTo().assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, writes) }
    }

    @Test
    fun insertsMultilineTextAtSelectedRangeAndMovesCaret() {
        val v = insertDraftText(TextFieldValue("vor XXX danach", TextRange(4,7)), "eins\nzwei")
        assertEquals("vor eins\nzwei danach",v.text)
        assertEquals(TextRange(13),v.selection)
    }

    @Test
    fun copiesOriginalMessageAndQuotesIntoDraftWithoutSending() {
        val original="Erste Zeile\nZweite Zeile"
        var lastDraft=""
        var sends=0
        compose.setContent {
            var draft by remember { mutableStateOf("") }
            JsosPhoneTheme {
                ChatScreen(
                    Samples.chat.copy(messages=listOf(ChatMessage(Author.Assistant,"Agent",original,id="test-id")),composerText=draft),
                    actions=ChatActions(onComposerChange={ draft=it;lastDraft=it },onSend={sends++}),
                )
            }
        }
        compose.onNodeWithContentDescription("Message actions").performClick()
        compose.onNodeWithText("Copy").performClick()
        val context=ApplicationProvider.getApplicationContext<Context>()
        assertEquals(original,context.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.text?.toString())
        compose.onNodeWithContentDescription("Message actions").performClick()
        compose.onNodeWithText("Quote").performClick()
        compose.runOnIdle {
            assertEquals("> Erste Zeile\n> Zweite Zeile\n\n",lastDraft)
            assertEquals(0,sends)
        }
    }

    @Test
    fun contextExpandsInOverflowAndWorkTargetsAreDistinct() {
        val opened=mutableListOf<ChatWorkPage>()
        compose.setContent {
            JsosPhoneTheme {
                ChatScreen(Samples.chat,workPanel={ page, dismiss, _ ->
                    androidx.compose.runtime.LaunchedEffect(page){ opened.add(page);dismiss() }
                })
            }
        }
        compose.onNodeWithContentDescription("Chat actions").performClick()
        compose.onNodeWithText("Context",useUnmergedTree=true).performClick()
        compose.onNodeWithText("Review changes · Git diff").performClick()
        compose.onNodeWithContentDescription("Chat actions").assertIsDisplayed().performClick()
        compose.onNodeWithText("Shared chat browser").performClick()
        compose.runOnIdle { assertEquals(listOf(ChatWorkPage.Diff,ChatWorkPage.Browser),opened) }
    }
}
