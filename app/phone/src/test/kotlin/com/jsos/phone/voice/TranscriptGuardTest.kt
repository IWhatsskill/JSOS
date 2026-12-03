package com.jsos.phone.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranscriptGuardTest {
    private val words = listOf("JSOS", "OpenClaw", "Assistant", "Review", "Workbench")

    @Test
    fun `subtitle hallucinations from silence are no speech`() {
        assertNull(TranscriptGuard.clean("Untertitel im Auftrag des ZDF, 2021", words))
        assertNull(TranscriptGuard.clean("Untertitel der Amara.org-Community", words))
        assertNull(TranscriptGuard.clean("Vielen Dank fürs Zuschauen!", words))
        assertNull(TranscriptGuard.clean("Thanks for watching.", words))
        assertNull(TranscriptGuard.clean("  ", words))
    }

    @Test
    fun `the word list read back is no speech, a sentence with the words is`() {
        assertNull(TranscriptGuard.clean("JSOS, OpenClaw, Assistant.", words))
        assertEquals("Assistant, schau in die Workbench.", TranscriptGuard.clean("Assistant, schau in die Workbench.", words))
        assertEquals("Review", TranscriptGuard.clean("Review", words))
    }

    @Test
    fun `real sentences that merely start alike stay`() {
        assertEquals(
            "Danke fürs Zuschauen beim Test gestern, das war super.",
            TranscriptGuard.clean("Danke fürs Zuschauen beim Test gestern, das war super.", words),
        )
    }
}
