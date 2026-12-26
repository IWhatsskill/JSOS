package com.jsos.phone.hud

import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.design.localization.UiLanguages
import com.jsos.design.localization.UiResources
import com.jsos.phone.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HudLabelWidthsTest {
    @Test fun menusAndApprovalHintsFitTheRokid() {
        val locales = UiLanguages.options.filter { it.tag.isNotBlank() }
        assertEquals(12, locales.size)
        for (language in locales) {
            val ui = UiResources(ApplicationProvider.getApplicationContext(), language.tag)
            val paint = Paint().apply { textSize = 16f }
            for (id in listOf(R.string.hint_list, R.string.hint_confirm, R.string.hint_review_wait,
                R.string.hud_full_phone, R.string.hint_again, R.string.hint_cancel, R.string.hint_exit,
                R.string.hint_handoff, R.string.hint_hidden, R.string.hint_begin, R.string.hint_new)) {
                val label = ui.text(id)
                val width = paint.measureText(label)
                assertTrue("${language.tag}: $label ($width)", width in 1f..402f)
            }
        }
    }
}
