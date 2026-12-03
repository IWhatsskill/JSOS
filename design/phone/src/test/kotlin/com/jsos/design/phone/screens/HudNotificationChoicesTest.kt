package com.jsos.design.phone.screens

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.sample.Samples
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp-mdpi")
class HudNotificationChoicesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun hudSubmenuKeepsAppChoicesAcrossSearchAndReturnsToHudLink() {
        val apps = listOf(
            HudNotificationChoice("de.example.one", "Post"),
            HudNotificationChoice("de.example.two", "Post"),
            HudNotificationChoice("de.example.clock", "Uhr"),
        )
        var choices = emptySet<String>()
        compose.setContent {
            var selected by remember { mutableStateOf(choices) }
            var enabled by remember { mutableStateOf(true) }
            var preview by remember { mutableStateOf(false) }
            JsosPhoneTheme {
                SettingsScreen(
                    state = Samples.settingsWithGateway,
                    hudNotifications = {
                        HudNotificationChoices(apps, selected, preview, false,
                            onSelect = { id, on ->
                                choices = if (on) selected + id else selected - id
                                selected = choices
                            },
                            onPreview = { preview = it }, onRetry = {},
                            enabled = enabled, onEnabled = { enabled = it },
                        ) { Text("Android-Zugriff") }
                    },
                )
            }
        }
        compose.onNodeWithText("HUD Link").performScrollTo().performClick()
        compose.onNodeWithText("Benachrichtigungen").performScrollTo().performClick()
        compose.onNodeWithText("Keine App ausgewählt").assertIsDisplayed()
        compose.onNodeWithText("Textvorschau").assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("de.example.one").assertIsOff().performScrollTo().performClick().assertIsOn()
        compose.onNodeWithText("de.example.two").assertIsOff()
        compose.onNodeWithText("App-Meldungen").performScrollTo().assertIsOn().performClick().assertIsOff()
        compose.onNodeWithText("Textvorschau").assertIsOn()
        compose.onNodeWithText("de.example.one").assertIsOn()
        compose.onNodeWithText("App-Meldungen").performClick().assertIsOn()

        compose.onNode(hasSetTextAction()).performTextReplacement("Uhr")
        compose.onNode(hasText("Uhr") and isToggleable()).assertIsOff().performScrollTo().performClick()
        compose.onNodeWithText("2 Apps ausgewählt").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextReplacement("de.example.one")
        compose.onNode(hasText("de.example.one") and isToggleable()).assertIsOn().performClick()
        compose.runOnIdle { assertEquals(setOf("de.example.clock"), choices) }
        compose.onNodeWithText("Zurück").performClick()
        compose.onNodeWithText("Apps für die Brille auswählen").assertIsDisplayed()
    }

    @Test fun unavailableCatalogHasAnExplicitRetryThenShowsAnEmptySearch() {
        var retries = 0
        compose.setContent {
            var failed by remember { mutableStateOf(true) }
            JsosPhoneTheme {
                HudNotificationChoices(
                    apps = if (failed) null else listOf(HudNotificationChoice("test.messages", "Nachrichten")),
                    selected = emptySet(), preview = false, loadFailed = failed,
                    onSelect = { _, _ -> }, onPreview = {}, onRetry = { retries++; failed = false },
                    enabled = true, onEnabled = {},
                ) { Text("Android-Zugriff") }
            }
        }
        compose.onNodeWithText("App-Liste konnte nicht geladen werden.").assertIsDisplayed()
        compose.onNodeWithText("Erneut laden").performClick()
        compose.onNodeWithText("Nachrichten").assertIsOff()
        compose.onNode(hasSetTextAction()).performTextReplacement("Kein Treffer")
        compose.onNodeWithText("Keine passende App gefunden.").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, retries) }
    }
}
