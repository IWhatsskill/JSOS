package com.jsos.core.openclaw.voice

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class VoiceCommandsTest {
    @Test
    fun `spoken punctuation becomes symbols in english and german`() {
        assertEquals(VoiceResult.Text("/reset"), VoiceCommands.interpret("slash reset"))
        assertEquals(VoiceResult.Text("ls -la."), VoiceCommands.interpret("ls dash la period"))
        assertEquals(
            VoiceResult.Text("/model qwen, bitte"),
            VoiceCommands.interpret("Schrägstrich model qwen komma bitte"),
        )
        assertEquals(VoiceResult.Text("a/b"), VoiceCommands.interpret("a forward slash b"))
        assertEquals(VoiceResult.Text("Hallo Welt."), VoiceCommands.interpret("Hallo Welt punkt"))
    }

    @Test
    fun `ordinary words that contain a mapping are untouched`() {
        assertEquals(VoiceResult.Text("das Update ist fertig"), VoiceCommands.interpret("das Update ist fertig"))
        assertEquals(VoiceResult.Text("Katze@Hund"), VoiceCommands.interpret("Katze at Hund"))
    }

    @Test
    fun `local commands and empty input are recognised`() {
        assertEquals(VoiceResult.Command("take photo"), VoiceCommands.interpret("Take photo of the desk"))
        assertEquals(VoiceResult.Command("foto"), VoiceCommands.interpret("Foto"))
        assertIs<VoiceResult.Empty>(VoiceCommands.interpret("   "))
    }
}
