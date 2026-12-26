package com.jsos.phone.hud

import com.jsos.core.hud.document.HudDocumentLimits
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudValidation
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.validate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HudLongReplyTest {
    @Test
    fun longReplyKeepsEveryCharacterAcrossBlocks() {
        val text = "A paragraph with readable spacing. 😀\n\n".repeat(300) + "End of the reply."
        val parts = splitLongHudReply(text)
        assertTrue(parts.size > 2)
        assertTrue(parts.all { it.length <= HudDocumentLimits.MAX_TEXT_CHARS && !it.last().isHighSurrogate() })
        assertEquals(text, parts.joinToString(""))
    }

    @Test fun noSilentClippingPastEighteenThousand() {
        val text = "Absatz mit Link und Umlaut ä. 😀\n\n".repeat(900) + "LAST"
        val parts = splitLongHudReply(text)
        assertTrue(parts.all { it.length <= HudDocumentLimits.MAX_TEXT_CHARS && !it.last().isHighSurrogate() })
        assertEquals(text.length, parts.sumOf { it.length })
        assertEquals(text, parts.joinToString(""))
    }

    @Test fun utf8WindowsDoNotDuplicateOrDropText() {
        val original = "Grüße 🌍. 漢字。\n\n".repeat(7000) + "Ende"
        val chunks = splitLongHudReply(original).map { Message("Test", it) }
        val doc = HudDocument(1, Panel(chunks))
        val pages = mutableListOf<String>()
        do {
            val window = doc.replyWindow(pages.size)
            assertEquals(pages.size, window.page)
            assertEquals(HudValidation.Valid, window.document.validate())
            val rows = (window.document.root as Panel).children.filterIsInstance<Message>()
            pages.add(rows.joinToString("") { it.text })
        } while (window.older && pages.size < 40)
        assertTrue(pages.size > 2)
        assertEquals(original, pages.asReversed().joinToString(""))
    }
}
