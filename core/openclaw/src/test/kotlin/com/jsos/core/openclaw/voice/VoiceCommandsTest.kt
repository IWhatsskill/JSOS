package com.jsos.core.openclaw.voice

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class VoiceCommandsTest {
    @Test
    fun ordinaryPhotoAndTimeSentencesRemainText() {
        listOf("Ich bin gleich da", "Foto von gestern gefällt mir").forEach {
            assertEquals(VoiceResult.Text(it), VoiceCommands.interpret(it))
        }
    }

    @Test
    fun `spoken punctuation becomes symbols in english and german`() {
        assertEquals(VoiceResult.Text("/reset"), VoiceCommands.interpret("slash reset"))
        assertEquals(VoiceResult.Text("a = b"), VoiceCommands.interpret("a Gleichheitszeichen b"))
        assertEquals(
            VoiceResult.Text("/model qwen komma bitte"),
            VoiceCommands.interpret("Schrägstrich model qwen komma bitte"),
        )
        assertEquals(VoiceResult.Text("a/b"), VoiceCommands.interpret("a forward slash b"))
        assertEquals(VoiceResult.Text("Hallo Welt punkt"), VoiceCommands.interpret("Hallo Welt punkt"))
        assertEquals(VoiceResult.Text("Hallo\nWelt"), VoiceCommands.interpret("Hallo neue Zeile Welt"))
        for (text in listOf("Punkt Komma Stern plus minus", "Fünf Prozent plus vier", "at the same time", "a - b", "Star Trek")) {
            assertEquals(VoiceResult.Text(text), VoiceCommands.interpret(text))
        }
    }

    @Test
    fun `ordinary words that contain a mapping are untouched`() {
        assertEquals(VoiceResult.Text("das Update ist fertig"), VoiceCommands.interpret("das Update ist fertig"))
        assertEquals(VoiceResult.Text("Katze@Hund"), VoiceCommands.interpret("Katze at sign Hund"))
    }

    @Test
    fun `local commands and empty input are recognised`() {
        assertEquals(VoiceResult.Text("Take photo of the desk"), VoiceCommands.interpret("Take photo of the desk"))
        assertEquals(VoiceResult.Command("take photo"), VoiceCommands.interpret("Take photo"))
        assertEquals(VoiceResult.Command("foto"), VoiceCommands.interpret("Foto"))
        assertIs<VoiceResult.Empty>(VoiceCommands.interpret("   "))
    }
}
