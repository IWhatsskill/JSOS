package com.jsos.phone.core

import com.jsos.phone.voice.SpeechResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class HudVoiceModesTest {
    @Test fun allDocumentedPhrasesAreExplicitAndIdempotent() {
        val cases = mapOf(
            HudVoiceMode.QuietOn to listOf("Bitte nicht stören", "Nicht stören an", "Ruhemodus an", "Do not disturb"),
            HudVoiceMode.QuietOff to listOf("Nicht stören aus", "Ruhemodus aus", "Do not disturb off"),
            HudVoiceMode.Speak to listOf("Sprich", "Voice an", "Voice on", "Text und Sprache"),
            HudVoiceMode.Text to listOf("Voice aus", "Voice off", "Nur Text"),
            HudVoiceMode.Start to listOf("Lass uns reden", "Gespräch starten"),
            HudVoiceMode.End to listOf("Gespräch beenden", "Gespraech beenden"),
            HudVoiceMode.Hide to listOf("Dark Mode an", "Display aus", "Darkmode ein"),
            HudVoiceMode.Reveal to listOf("Dark Mode aus", "Darkmode aus", "Display an", "Dunkelmodus aus"),
            HudVoiceMode.ShowChat to listOf("Zeig mir den Chat", "Zeige mir den Chat"),
            HudVoiceMode.AudioOnly to listOf("Nur Sprache"),
            HudVoiceMode.ReadLast to listOf("Lies das vor"),
        )
        assertEquals(HudVoiceMode.entries.toSet(), cases.keys)
        for ((action, phrases) in cases) for (phrase in phrases) {
            assertEquals(action, HudVoiceMode.parse("Hey JSOS, $phrase!"))
            assertEquals(action, HudVoiceMode.parse("JSOS: $phrase bitte.", addressed = true))
            assertEquals(action, HudVoiceMode.parse(phrase))
            assertNull(HudVoiceMode.parse(phrase, addressed = true))
        }
    }

    @Test fun ordinarySpeechAndQuotesNeverBecomeControls() {
        for (text in listOf("Das ist nur ein Zitat: JSOS, Voice aus.", "JSOS, sprich mit mir über Kaffee.",
            "Ich sagte Dark Mode aus", "„JSOS, Display aus“", "JSOS, sprich langsamer",
            "JSOS, erkläre Dark Mode an", "JSOS, nur Sprache und dann Musik", "Stop", "HUD aus", "Senden")) {
            assertNull(text, HudVoiceMode.parse(text))
        }
    }

    @Test fun darkMonitorOnlyConsumesCommandsAndDropsLateSpeech() = runTest {
        val inputs = ArrayDeque(listOf(
            SpeechResult.Empty, SpeechResult.Text("Private conversation"),
            SpeechResult.Text("JSOS, Display an", requiresConfirmation = true),
            SpeechResult.Text("Display an"), SpeechResult.Text("JSOS, Dark Mode aus"),
        ))
        val handled = mutableListOf<HudVoiceMode>()
        listenForHudControls({ inputs.isNotEmpty() || handled.isEmpty() },
            { inputs.removeFirst() }, handled::add, { fail("unexpected failure") })
        assertEquals(listOf(HudVoiceMode.Reveal), handled)
        var current = true
        listenForHudControls({ current }, {
            current = false
            SpeechResult.Text("JSOS, lass uns reden")
        }, { fail("stale command") }, { fail("stale error") })
    }

    @Test fun repeatedMicFailureRevealsTheHudOnce() = runTest {
        var attempts = 0
        var fallback = 0
        listenForHudControls({ true }, { attempts++; SpeechResult.Error("mic") }, { fail() }, { fallback++ })
        assertEquals(3, attempts)
        assertEquals(1, fallback)
    }

    @Test fun manualDarkDoesNotStartSpeechAndDuplicateReportsDoNotToggle() {
        val display = SpokenDisplay()
        display.report(true)
        assertFalse(display.confirmed)
        display.request(true)
        assertFalse(display.confirmed)
        display.report(true)
        display.report(true)
        assertTrue(display.confirmed)
        display.report(false)
        assertFalse(display.confirmed)
        assertFalse(display.requested)
        display.request(true)
        display.request(false)
        display.report(true)
        assertFalse(display.confirmed)
    }

    @Test fun continuousSpeechKeepsTheConversationAcrossModeChanges() = runTest {
        val phrases = ArrayDeque(listOf("JSOS, nur Sprache", "Was kommt morgen?", "JSOS, Dark Mode aus",
            "JSOS, Voice aus", "JSOS, lies das vor", "JSOS, Gespräch beenden", "Do not send"))
        var running = true
        val sent = mutableListOf<String>()
        val handled = mutableListOf<HudVoiceMode>()
        runHudContinuousConversation(
            stillCurrent = { running },
            listen = { SpeechResult.Text(phrases.removeFirst()) },
            ask = { sent += it; HudConversationResult.Continue },
            draft = { fail("control became a draft") },
            reportError = { fail(it) },
            control = { text ->
                HudVoiceMode.parse(text)?.let {
                    handled += it
                    if (it == HudVoiceMode.End) running = false
                    true
                } ?: false
            },
        )
        assertEquals(listOf("Was kommt morgen?"), sent)
        assertEquals(listOf(HudVoiceMode.AudioOnly, HudVoiceMode.Reveal, HudVoiceMode.Text,
            HudVoiceMode.ReadLast, HudVoiceMode.End), handled)
        assertEquals("Do not send", phrases.single())
    }

    @Test fun onlyOneMicrophonePathIsActiveWhileWaitingForTextOrReadingAloud() {
        val display = SpokenDisplay()
        fun listen(recording: Boolean = false, busy: Boolean = false) =
            display.needsListener(conversation = true, reading = false, recording = recording, busy = busy)
        assertFalse(listen())
        display.request(true)
        assertFalse(listen())
        display.report(true)
        assertTrue(listen())
        assertFalse(listen(recording = true))
        assertFalse(listen(busy = true))
        display.request(false)
        assertFalse(listen())
        assertTrue(display.needsListener(true, true, false, false))
        assertFalse(display.needsListener(false, true, false, false))
    }

    @Test fun commandDuringUnconfirmedLongSpeechRemainsOnlyADraft() = runTest {
        val drafts = mutableListOf<String>()
        runHudContinuousConversation(
            stillCurrent = { true },
            listen = { SpeechResult.Text("JSOS, nur Sprache", requiresConfirmation = true) },
            ask = { error("Unexpected send") },
            draft = drafts::add,
            reportError = { fail(it) },
            control = { error("Incomplete utterance must not execute") },
        )
        assertEquals(listOf("JSOS, nur Sprache"), drafts)
    }
}
