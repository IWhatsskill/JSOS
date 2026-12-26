package com.jsos.phone.core

import com.jsos.phone.voice.SpeechResult
import java.util.Locale
import kotlinx.coroutines.delay

/** Device commands are complete utterances, never matches inside a longer message. */
internal enum class HudVoiceMode {
    Speak, Text, ReadLast, Start, End, Hide, Reveal, ShowChat, AudioOnly, QuietOn, QuietOff;

    companion object {
        private val separators = Regex("""[\s,.:;!?…\-–—]+""")
        private val address = Regex("""^(?:hey |hallo |ok |okay )?(?:jsos|j sos|j s o s) """)
        fun parse(input: String, addressed: Boolean = false): HudVoiceMode? {
            if (input.length > 100 || input.any { it in "\"'„“”«»‹›" }) return null
            val cleaned = separators.replace(input.lowercase(Locale.ROOT), " ").trim()
            val command = cleaned.replaceFirst(address, "")
            if (addressed && command == cleaned) return null
            return when (command.removePrefix("bitte ").removeSuffix(" bitte")) {
                "nicht stören", "nicht stören an", "nicht stören ein", "nicht stoeren", "nicht storen",
                "ruhemodus an", "do not disturb", "do not disturb on" -> QuietOn
                "nicht stören aus", "nicht stoeren aus", "nicht storen aus",
                "ruhemodus aus", "do not disturb off" -> QuietOff
                "sprich", "voice an", "voice ein", "voice on", "vorlesen an",
                "text und sprache", "text und stimme", "text und voice" -> Speak
                "voice aus", "voice off", "vorlesen aus", "nur text" -> Text
                "lies das vor", "lies das einmal vor", "lies die letzte antwort vor", "lies mir das vor" -> ReadLast
                "lass uns reden", "lass uns sprechen", "gespräch starten", "gespraech starten" -> Start
                "gespräch beenden", "gespraech beenden", "beende das gespräch", "gespräch aus" -> End
                "dark mode an", "dark mode on", "dark mode ein", "darkmode an", "darkmode ein", "darkmode on",
                "dunkelmodus an", "dunkelmodus ein", "display aus" -> Hide
                "dark mode aus", "dark mode off", "darkmode aus", "darkmode off", "dunkelmodus aus",
                "display an", "display ein", "hud an" -> Reveal
                "zeig mir den chat", "zeige mir den chat", "zeig den chat" -> ShowChat
                "nur sprache", "nur voice", "nur stimme" -> AudioOnly
                else -> null
            }
        }
    }
}

/** A spoken blank is temporary. Neither the saved ring preference nor the saved TTS state owns it. */
internal class SpokenDisplay {
    var requested = false
        private set
    var confirmed = false
        private set

    fun request(hide: Boolean) {
        requested = hide
        if (!hide) confirmed = false
    }

    /** Full chat capture, calls and extension microphones always take precedence. */
    fun needsListener(
        conversation: Boolean, reading: Boolean, recording: Boolean, busy: Boolean,
    ): Boolean = !recording && !busy && (confirmed || (conversation && reading))

    fun report(dark: Boolean) {
        if (!dark) request(false)
        confirmed = dark && requested
    }
}

/** Only approved commands can leave this loop. In particular no fallback to chat or to a draft. */
internal suspend fun listenForHudControls(
    eligible: () -> Boolean,
    listen: suspend () -> SpeechResult,
    execute: (HudVoiceMode) -> Unit,
    failed: () -> Unit,
) {
    var errors = 0
    while (eligible()) {
        val result = listen()
        if (!eligible()) return
        if (result is SpeechResult.Error) {
            if (++errors >= 3) {
                failed()
                return
            }
            delay(600)
            continue
        }
        errors = 0
        if (result is SpeechResult.Text && !result.requiresConfirmation) {
            val command = HudVoiceMode.parse(result.text, addressed = true)
            if (command != null) execute(command)
        }
        if (eligible()) delay(180)
    }
}
