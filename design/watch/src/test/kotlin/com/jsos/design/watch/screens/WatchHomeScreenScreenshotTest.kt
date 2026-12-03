package com.jsos.design.watch.screens

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.jsos.design.watch.JsosWatchTheme
import com.jsos.design.watch.sample.WatchSamples
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w192dp-h192dp-round-xhdpi")
class WatchHomeScreenScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun home() {
        compose.setContent { JsosWatchTheme { WatchHomeScreen(WatchSamples.home) } }

        compose.onRoot().captureRoboImage()
    }
}
