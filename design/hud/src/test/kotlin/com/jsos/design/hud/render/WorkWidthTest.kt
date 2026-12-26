package com.jsos.design.hud.render

import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.design.hud.R
import com.jsos.design.localization.UiLanguages
import com.jsos.design.localization.UiResources
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkWidthTest {
    @Test fun elapsedTimeFitsAllLanguagesInTheNarrowPanel() {
        val languages = UiLanguages.options.map { it.tag }.filter { it.isNotBlank() }
        assertEquals(12, languages.size)
        val paint = Paint().apply { textSize = 12f; isFakeBoldText = true }
        val labels = listOf(R.string.hud_work_think, R.string.hud_work_read, R.string.hud_work_search,
            R.string.hud_work_work, R.string.hud_work_write, R.string.hud_work_wait)
        for (tag in languages) {
            val text = UiResources(ApplicationProvider.getApplicationContext(), tag)
            for (id in labels) {
                val width = paint.measureText(text.text(id) + " 99:59") + 23f
                assertTrue("$tag: $width", width in 24f..360f)
            }
        }
    }
}
