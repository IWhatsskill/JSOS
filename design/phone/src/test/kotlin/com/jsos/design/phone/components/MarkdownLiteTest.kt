package com.jsos.design.phone.components

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownLiteTest {
    @Test
    fun `plain text stays untouched`() {
        val text = "Two things: dentist at 09:30, then the JSOS review call at 11:00."

        val rendered = MarkdownLite.render(text)

        assertEquals(text, rendered.text)
        assertTrue(rendered.spanStyles.isEmpty())
    }

    @Test
    fun `headings, bullets, bold and code are rendered without their markup`() {
        val rendered = MarkdownLite.render("## Eine Eigenschaft\n- **fett** und `code`\n---\n| a | b |")

        assertEquals("Eine Eigenschaft\n• fett und code\n———\n| a | b |", rendered.text)
        assertTrue(rendered.spanStyles.any { it.item.fontWeight == FontWeight.SemiBold && it.start == 0 })
        assertTrue(rendered.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
    }

    @Test
    fun `plain preview collapses lines and drops markup`() {
        assertEquals(
            "Doku ist durch. SYSTEM_DOCUMENTATION.md hat zwei neue Abschnitte",
            MarkdownLite.plainText("Doku ist durch.\n\n**`SYSTEM_DOCUMENTATION.md`** hat zwei neue Abschnitte"),
        )
    }
}
