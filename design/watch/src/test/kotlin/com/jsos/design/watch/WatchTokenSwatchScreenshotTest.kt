package com.jsos.design.watch

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w192dp-h192dp-round-xhdpi")
class WatchTokenSwatchScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun watchTokenSwatch() {
        compose.setContent { JsosWatchTheme { WatchTokenSwatch() } }

        compose.onRoot().captureRoboImage()
    }
}
