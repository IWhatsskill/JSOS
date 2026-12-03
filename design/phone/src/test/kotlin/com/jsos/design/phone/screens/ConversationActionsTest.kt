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
        compose.onNodeWithContentDescription("Chat-Werkzeuge").performClick()
        compose.onNodeWithText("Vollzugriff").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Zugriff").performClick()
        compose.onAllNodes(radio).assertCountEquals(5)
        compose.onAllNodes(radio and isSelected()).assertCountEquals(1)
        val agent = compose.onNode(radio and hasText("Agentenstandard"))
        val guarded = compose.onNode(radio and hasText("Nachfragen"))
        val full = compose.onNode(radio and hasText("Vollzugriff") and hasText("Standard"))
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
        val readOnly = compose.onNode(radio and hasText("Nur lesen"))
        readOnly.performScrollTo().assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(0, writes)
            access = ChatAccessState(sessionId = "one", selected = "read-only", pending = true, canChange = true)
        }
        compose.onNodeWithText("Änderung wird übernommen …").assertIsDisplayed()
        readOnly.assertIsSelected()
        compose.onNode(radio and hasText("Nachfragen")).performScrollTo().assertIsNotEnabled().performTouchInput { click() }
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
        compose.onNodeWithContentDescription("Nachrichtenaktionen").performClick()
        compose.onNodeWithText("Kopieren").performClick()
        val context=ApplicationProvider.getApplicationContext<Context>()
        assertEquals(original,context.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.text?.toString())
        compose.onNodeWithContentDescription("Nachrichtenaktionen").performClick()
        compose.onNodeWithText("Zitieren").performClick()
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
        compose.onNodeWithContentDescription("Chataktionen").performClick()
        compose.onNodeWithText("Kontext",useUnmergedTree=true).performClick()
        compose.onNodeWithText("Änderungen ansehen · Git-Diff").performClick()
        compose.onNodeWithContentDescription("Chataktionen").assertIsDisplayed().performClick()
        compose.onNodeWithText("Gemeinsamer Chat-Browser").performClick()
        compose.runOnIdle { assertEquals(listOf(ChatWorkPage.Diff,ChatWorkPage.Browser),opened) }
    }
}
