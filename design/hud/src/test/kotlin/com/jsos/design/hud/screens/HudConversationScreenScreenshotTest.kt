package com.jsos.design.hud.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.jsos.design.hud.JsosHudTheme
import com.jsos.design.hud.hudMonoPreview
import com.jsos.design.hud.sample.HudSamples
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w480dp-h640dp-mdpi")
class HudConversationScreenScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    /** Captured through the mono preview with the ghost-band guide on, like the canvas artboard. */
    @Test
    fun conversation() {
        compose.setContent {
            JsosHudTheme {
                Box(
                    modifier = Modifier.hudMonoPreview(),
                ) { HudConversationScreen(HudSamples.conversation, guide = true) }
            }
        }

        compose.onRoot().captureRoboImage()
    }
}
