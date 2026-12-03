package com.jsos.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlassesVoiceTest {
    @Test
    fun `said alone, send and clear act on the input row, anything else is dictated`() {
        assertEquals(DictationCommand.SEND, DictationCommand.of("Senden."))
        assertEquals(DictationCommand.SEND, DictationCommand.of(" send "))
        assertEquals(DictationCommand.CLEAR, DictationCommand.of("Löschen"))
        assertNull(DictationCommand.of("Bitte senden an Anna"))
        assertEquals(GlassesVoiceMode.COMMAND, GlassesVoiceMode.fromId(null))
        assertEquals(GlassesVoiceMode.LIVE, GlassesVoiceMode.fromId("live"))
    }
}
