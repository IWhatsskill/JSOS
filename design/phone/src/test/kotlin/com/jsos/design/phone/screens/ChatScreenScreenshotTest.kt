package com.jsos.design.phone.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.sample.Samples
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class ChatScreenScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun quietPickerChangesOnlyAfterSelectingADuration() {
        var selection: Int? = null
        compose.setContent {
            JsosPhoneTheme {
                ChatScreen(Samples.chat, hudOnline = true, openHud = {}, onQuiet = { selection = it })
            }
        }
        val dir = System.getenv("JSOS_TEST_PREVIEW_DIR")
        if (dir != null) {
            java.io.File(dir, "phone.png").outputStream().use {
                compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        compose.onNodeWithContentDescription("Do not disturb", substring = true).performClick()
        compose.waitForIdle()
        org.junit.Assert.assertNull(selection)
        if (dir != null) {
            java.io.File(dir, "picker.png").outputStream().use {
                compose.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap()
                    .compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        compose.onNodeWithText("30 minutes").performClick()
        compose.waitForIdle()
        org.junit.Assert.assertEquals(30, selection)
    }

    @Test
    fun steerDuringReply() {
        val chat = Samples.chat.copy(
            agentName = "OpenClaw",
            sessionName = "Weekend trip",
            sessionReady = false,
            model = "Default",
            olderCount = 0,
            hasOlder = false,
            composerText = "We need to be back by noon.",
            messages = listOf(
                ChatMessage(Author.You, "YOU", "What did we decide for Saturday?", id = "sample-1"),
                ChatMessage(Author.Assistant, "OPENCLAW", "Coffee at the station at 9. Then a walk along the river.", id = "sample-2"),
                ChatMessage(Author.You, "YOU", "Can you find a shorter route?", id = "sample-3"),
                ChatMessage(Author.Assistant, "OPENCLAW", "You can cross at the old bridge and take the path back through the park.", streaming = true, id = "sample-4"),
                ChatMessage(Author.You, "YOU", "Which train takes us home?", delivery = "Queued", id = "sample-5"),
            ),
        )
        compose.setContent {
            JsosPhoneTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    com.jsos.design.phone.components.LocalCoreMenu provides {},
                ) {
                    ChatScreen(chat, hudOnline = true, openHud = {}, onQuiet = {})
                }
            }
        }
        compose.onNodeWithText("Steer reply").assertExists()
        compose.onNodeWithContentDescription("Stop reply").assertExists()
        compose.onNodeWithText("Queued").assertExists()
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun chatOptionsSheet() {
        compose.setContent { JsosPhoneTheme { ChatScreen(Samples.chat) } }
        compose.onNodeWithContentDescription("Chat actions").performClick()
        compose.waitForIdle()
        compose.onAllNodes(isRoot()).onLast().captureRoboImage()
    }

    @Test
    fun modelSheet() {
        val sample =
            Samples.chat.copy(
                models =
                    listOf(
                        ModelChoice("GPT-5.5", "", "openai/gpt-5.5", true, "OpenAI"),
                        ModelChoice("GPT-5.4", "", "openai/gpt-5.4", false, "OpenAI"),
                        ModelChoice("Claude", "", "anthropic/claude", false, "Anthropic"),
                    ),
                thinkingLevels = listOf("low", "medium", "high"),
                thinkingLevel = "high",
                fastMode = "auto",
            )
        compose.setContent { JsosPhoneTheme { ChatScreen(sample) } }
        compose.onNodeWithContentDescription("Model").performClick()
        compose.waitForIdle()
        compose.onAllNodes(isRoot()).onLast().captureRoboImage()
    }

    @Test
    fun attachmentSheet() {
        compose.setContent { JsosPhoneTheme { ChatScreen(Samples.chat) } }
        compose.onNodeWithContentDescription("Chat tools").performClick()
        compose.waitForIdle()
        compose.onAllNodes(isRoot()).onLast().captureRoboImage()
    }

    @Test
    fun newReplyWhileReadingDoesNotMoveTheReader() {
        val messages = androidx.compose.runtime.mutableStateOf(
            List(40) { ChatMessage(Author.Assistant, "Agent", "Line $it", id = "m$it") },
        )
        compose.setContent {
            JsosPhoneTheme { ChatScreen(Samples.chat.copy(messages = messages.value)) }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(19)
        compose.onNodeWithText("Line 21").assertIsDisplayed()
        compose.onNodeWithText("New messages").assertDoesNotExist()
        compose.runOnIdle {
            messages.value = messages.value + ChatMessage(Author.Assistant, "Agent", "New reply", id = "m40")
        }
        compose.onNodeWithText("Line 21").assertIsDisplayed()
        compose.onNodeWithText("New messages").assertIsDisplayed().performClick()
        compose.onNodeWithText("New reply").assertIsDisplayed()
        compose.onNodeWithText("New messages").assertDoesNotExist()
    }

    @Test
    fun chatScreen() {
        compose.setContent {
            JsosPhoneTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    com.jsos.design.phone.components.LocalCoreMenu provides {},
                ) {
                    ChatScreen(Samples.chat, hudOnline = true, openHud = {})
                }
            }
        }

        compose.onRoot().captureRoboImage()
    }
}
