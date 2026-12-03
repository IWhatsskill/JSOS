package com.jsos.design.hud.render

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.design.hud.JsosHudTheme
import com.jsos.design.hud.components.HudSendModeRow
import com.jsos.design.hud.screens.SendMode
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
class HudOpticalBackgroundTest {
    @get:Rule val compose = createComposeRule()

    @Test fun selectedSendModeKeepsItsInteriorAndSurroundingsUnlit() {
        val mode = SendMode.entries.first()
        compose.setContent {
            JsosHudTheme {
                Box(Modifier.fillMaxSize().background(JsosHudTheme.colors.background)) {
                    HudSendModeRow(mode, "")
                }
            }
        }
        val text = compose.onNodeWithText("SEND " + mode.name.uppercase()).fetchSemanticsNode().boundsInRoot
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val y = text.center.y.toInt()
        val black = Color.Black.toArgb()
        // Check the 10 dp left padding of the selected chip, inside its outline but outside any glyph.
        for (inset in 2..6) assertEquals(black, bitmap.getPixel(text.left.toInt() - inset, y))
        assertEquals(black, bitmap.getPixel(bitmap.width / 2, bitmap.height - 2))
        assertTrue((0 until text.left.toInt()).any { x -> android.graphics.Color.green(bitmap.getPixel(x, y)) > 80 })
    }
}
