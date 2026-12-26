package com.jsos.phone.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.design.phone.JsosPhoneTheme
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "de-rDE-w411dp-h891dp-420dpi")
class ReplyImageViewsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun sampleImageFitsHudBudgetAndCorruptBytesAreRejected() {
        val bmp = Bitmap.createBitmap(640, 320, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.WHITE)
        val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val preview = requireNotNull(replyBitmap(bytes, 160))
        assertTrue(preview.width <= 160)
        val miniature = replyThumbnail(bytes)
        assertNotNull(miniature)
        assertTrue(requireNotNull(miniature).length <= 5460)
        assertNull(replyBitmap(byteArrayOf(1, 2, 3), 160))
    }

    @Test
    fun tappingAnAnswerImageOpensAndClosesTheLargeView() {
        val bmp = Bitmap.createBitmap(200, 80, Bitmap.Config.ARGB_8888)
        compose.setContent { JsosPhoneTheme { ReplyImageTile(1) { bmp } } }
        compose.onNodeWithContentDescription("Bild 1").performClick()
        compose.onNodeWithText("Schließen").assertIsDisplayed().performClick()
        compose.onNodeWithText("Schließen").assertDoesNotExist()
        compose.onNodeWithContentDescription("Bild 1").assertIsDisplayed()
    }
}
