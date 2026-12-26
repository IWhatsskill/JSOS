package com.jsos.design.phone.screens

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.PhoneColorWorld
import com.jsos.design.phone.sample.Samples
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class VoiceScreenScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun auroraLive() = capture(PhoneColorWorld.Aurora)

    @Test
    fun apricotLive() = capture(PhoneColorWorld.Apricot)

    @Test
    fun cobaltLive() = capture(PhoneColorWorld.Cobalt)

    private fun capture(world: PhoneColorWorld) {
        compose.setContent {
            JsosPhoneTheme(world, {}) {
                VoiceScreen(
                    Samples.voice.copy(liveTalk = Samples.voice.liveTalk.copy(level = 52, transcript = "Hello")),
                )
            }
        }
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun voiceScreen() {
        compose.setContent { JsosPhoneTheme { VoiceScreen(Samples.voice) } }

        compose.onRoot().captureRoboImage()
    }
}
