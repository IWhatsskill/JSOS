package com.jsos.design.phone.screens

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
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
class HomeScreenScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun homeScreen() {
        val home =
            Samples.home.copy(
                sessionName = "Assistant",
                sessions =
                    listOf(
                        SessionChipState("Personal", unread = 5, selected = true),
                        SessionChipState("Code review"),
                        SessionChipState("Research"),
                    ),
                latest = Samples.home.latest?.copy(sender = "Assistant"),
            )
        compose.setContent { JsosPhoneTheme { HomeScreen(home) } }

        compose.onRoot().captureRoboImage()
    }
}
