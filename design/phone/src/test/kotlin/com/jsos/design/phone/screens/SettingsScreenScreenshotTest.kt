package com.jsos.design.phone.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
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
class SettingsScreenScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun searchMatchesExtensionAndHidesUnrelatedEntries() {
        compose.setContent {
            JsosPhoneTheme {
                SettingsScreen(Samples.settings, toolSettings = listOf(PhoneSettingsLink("Example tool") {}))
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("EXAMPLE")
        compose.onNodeWithText("Example tool").assertIsDisplayed()
        compose.onNodeWithText("Appearance").assertDoesNotExist()
    }

    @Test
    fun settingsScreen() {
        compose.setContent { JsosPhoneTheme { SettingsScreen(Samples.settings) } }

        compose.onRoot().captureRoboImage()
    }

    @Test
    fun settingsGateway() {
        compose.setContent {
            JsosPhoneTheme {
                SettingsScreen(
                    Samples.settingsWithGateway,
                    page = PhoneSettingsPage.Gateway,
                )
            }
        }

        compose.onRoot().captureRoboImage()
    }

    /** A refused session list: SYSTEM LINK says why under the device line. */
    @Test
    fun settingsSessionListRefused() {
        compose.setContent {
            JsosPhoneTheme { SettingsScreen(Samples.settingsSessionListRefused, page = PhoneSettingsPage.Gateway) }
        }

        compose.onNodeWithText("Session list: INVALID_REQUEST: missing scope: operator.read").assertIsDisplayed()
        compose.onRoot().captureRoboImage()
    }

    /** The VOICE card set to OpenAI with a stored key: model and voice choices, no key text. */
    @Test
    fun settingsVoice() {
        compose.setContent {
            JsosPhoneTheme {
                SettingsScreen(
                    Samples.settings.copy(rows = emptyList()),
                    page = PhoneSettingsPage.Tts,
                    voice =
                        VoiceFormState(
                            provider = VoiceProvider.OpenAi,
                            keyStored = true,
                            models = listOf("gpt-4o-mini-tts", "tts-1-hd", "tts-1"),
                            model = "gpt-4o-mini-tts",
                            voices = listOf(VoiceOption("cedar", "cedar"), VoiceOption("marin", "marin")),
                            voiceId = "cedar",
                            status = "In use · OpenAI · cedar",
                        ),
                    recognition =
                        RecognitionFormState(
                            options =
                                listOf(
                                    VoiceOption("phone", "PHONE"),
                                    VoiceOption("openai", "OPENAI"),
                                    VoiceOption("elevenlabs", "ELEVENLABS"),
                                ),
                            choice = "openai",
                            needsKey = true,
                            keyStored = true,
                            keyFor = "OpenAI",
                            words = "Mama, Tante Erna",
                            status = "OPENAI · 2 own words",
                        ),
                )
            }
        }

        compose.onRoot().captureRoboImage()
    }
}
