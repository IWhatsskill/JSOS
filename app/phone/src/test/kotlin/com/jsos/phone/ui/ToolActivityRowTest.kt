package com.jsos.phone.ui

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.openclaw.ChatToolRun
import com.jsos.core.openclaw.ChatToolUse
import com.jsos.design.phone.JsosPhoneTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "de-rDE-w411dp-h891dp-420dpi")
class ToolActivityRowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun summaryKeepsOutputClosedAndShowsSkippedBeforeExpansion() {
        val calls = (1..6).map { id ->
            ChatToolUse(
                callId = "tool-$id",
                name = if (id == 1) "exec" else "read_$id",
                phase = "result",
                input = "input-$id",
                output = "output-$id",
                status = if (id == 2) "skipped" else "completed",
            )
        }
        val run = ChatToolRun("gateway", "chat", "run", calls, ended = true)
        compose.setContent { JsosPhoneTheme { ToolDisclosure(run, live = false) } }
        compose.onNodeWithText("1 skipped").assertIsDisplayed()
        compose.onNodeWithText("Exec").assertDoesNotExist()
        compose.onNodeWithText("Tool activity · 6").performClick()
        compose.onNodeWithText("Read 6").assertDoesNotExist()
        compose.onNodeWithText("Show all calls (6)").performClick()
        compose.onNodeWithText("Read 6").assertIsDisplayed()
        compose.onNodeWithText("input-1").assertDoesNotExist()
        compose.onNodeWithText("Exec").performClick()
        compose.onNodeWithText("Input").assertIsDisplayed()
        compose.onNodeWithText("Output").assertIsDisplayed()
        compose.onNodeWithText("input-1").assertIsDisplayed()
        compose.onNodeWithText("output-1").assertIsDisplayed()
        compose.onNodeWithText("output-2").assertDoesNotExist()
        compose.onNodeWithText("Tool activity · 6").performClick()
        compose.onNodeWithText("output-1").assertDoesNotExist()
    }
}
