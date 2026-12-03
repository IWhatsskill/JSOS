package com.jsos.design.hud.render

import android.graphics.Color as PixelColor
import android.graphics.Rect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w480dp-h640dp-mdpi")
class HudWindowEntranceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun pageSlidesFromUpperLeftOnceAndQuickNavigationLandsOnLatestPage() {
        var route by mutableStateOf("content:1")
        var label by mutableStateOf("Chat")
        var covered by mutableStateOf(false)
        compose.setContent {
            Box(Modifier.size(width = 280.dp, height = 220.dp).background(Color.Black)) {
                HudWindowEntrance(route, covered) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                        Box(Modifier.size(36.dp).background(Color.Green)) { Text(label, color = Color.Black) }
                    }
                }
            }
        }
        fun marker(): Rect {
            val image = compose.onRoot().captureToImage().asAndroidBitmap()
            val pixels = IntArray(image.width * image.height)
            image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
            val bounds = Rect()
            pixels.forEachIndexed { index, color ->
                if (PixelColor.green(color) > 160 && PixelColor.red(color) < 80) {
                    val x = index % image.width
                    val y = index / image.width
                    bounds.union(x, y, x + 1, y + 1)
                }
            }
            return bounds
        }
        val rest = marker()
        assertTrue("Resting marker is visible: $rest", !rest.isEmpty)
        compose.mainClock.autoAdvance = false
        fun advance(ms: Long, change: () -> Unit) {
            compose.runOnIdle {
                change()
                // Push the external state change before advancing the paused animation clock.
                Snapshot.sendApplyNotifications()
            }
            compose.mainClock.advanceTimeBy(ms)
            compose.waitForIdle()
        }

        advance(64) { route = "list:2" }
        val moving = marker()
        assertTrue("The intermediate frame has visible pixels", !moving.isEmpty)
        assertTrue("x starts left: $moving vs $rest", moving.left < rest.left - 1f)
        assertTrue("y starts above: $moving vs $rest", moving.top < rest.top - 1f)
        advance(32) { label = "Next row" }
        val afterInput = marker()
        assertTrue(afterInput.left > moving.left && afterInput.top > moving.top)
        advance(32) { route = "list:3" }
        val interrupted = marker()
        assertTrue(interrupted.left < afterInput.left && interrupted.top < afterInput.top)
        advance(320) {}
        assertEquals(rest, marker())
        advance(48) { label = "Update" }
        assertEquals(rest, marker())

        advance(48) { route = "apps" }
        assertEquals(rest, marker())
        advance(48) { route = "home" }
        assertEquals(rest, marker())
        // An avatar already on screen and the same underlying chat when it goes away stay still.
        advance(48) { route = "content:4"; covered = true }
        assertEquals(rest, marker())
        advance(48) { covered = false }
        assertEquals(rest, marker())
        advance(48) { route = "menu:4" }
        assertEquals(rest, marker())
        advance(48) { route = "content:4" }
        assertEquals(rest, marker())
        advance(48) { route = "" }
        assertEquals(rest, marker())
    }
}
