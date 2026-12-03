package com.jsos.phone.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SharedBrowserPictureTest {
    @Test
    fun staleDocumentDimensionsOrChangedTouchAreaRejectTapButUnrelatedChangeDoesNot() {
        val before = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val newer = requireNotNull(before.copy(Bitmap.Config.ARGB_8888, true))
        val frame = BrowserPicture(before, 128, 128, "https://example.test/plan?q=1")
        val next = frame.copy(bitmap = newer)
        assertFalse(frame.stillShowsTap(null, 64, 64))
        assertFalse(frame.stillShowsTap(next.copy(width = 127), 64, 64))
        assertFalse(frame.stillShowsTap(next.copy(url = "https://example.test/plan?q=2"), 64, 64))
        newer.setPixel(2, 2, Color.BLACK)
        assertTrue(frame.stillShowsTap(next, 64, 64))
        newer.setPixel(32, 32, Color.BLACK)
        assertFalse(frame.stillShowsTap(next, 64, 64))
    }
}
