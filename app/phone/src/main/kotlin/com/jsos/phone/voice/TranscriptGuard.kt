package com.jsos.phone.voice

import java.text.Normalizer
import java.util.Locale

/**
 * What must never come out as the user's words. Speech models trained on subtitles invent whole
 * sentences from silence or noise ("Untertitel im Auftrag des ZDF", "Thanks for watching"), and
 * models given a word list sometimes answer quiet audio with that list. Both are no speech.
 */
object TranscriptGuard {
    /** Whole-utterance phrases known from German and English subtitle hallucinations. */
    private val HALLUCINATIONS =
        listOf(
            "untertitel im auftrag des zdf",
            "untertitel im auftrag des zdf für funk",
            "untertitel der amara org community",
            "untertitelung aufgrund der amara org community",
            "untertitel von stephanie geiges",
            "vielen dank fürs zuschauen",
            "danke fürs zuschauen",
            "copyright wdr",
            "thanks for watching",
            "thank you for watching",
            "subtitles by the amara org community",
            "please subscribe to my channel",
        )

    /** The text to keep, or null when it is not speech. */
    fun clean(
        text: String,
        vocabulary: List<String>,
    ): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val normalized = normalize(trimmed)
        if (normalized.isEmpty()) return null
        if (HALLUCINATIONS.any {
                normalized == it ||
                    normalized.startsWith("$it ") &&
                    normalized.length <= it.length + YEAR_TAIL
            }
        ) {
            return null
        }
        if (isListEcho(normalized, vocabulary)) return null
        return trimmed
    }

    /** Three or more of the given words and nothing else: the list read back, not speech. */
    private fun isListEcho(
        normalized: String,
        vocabulary: List<String>,
    ): Boolean {
        if (vocabulary.size < ECHO_MIN_TERMS) return false
        val terms = vocabulary.map(::normalize).filter { it.isNotEmpty() }.toSet()
        var rest = " $normalized "
        var found = 0
        terms.sortedByDescending { it.length }.forEach { term ->
            val needle = " $term "
            while (needle in rest) {
                rest = rest.replaceFirst(needle, " ")
                found++
            }
        }
        return found >= ECHO_MIN_TERMS && rest.isBlank()
    }

    /** Lower case, no accents on the check, punctuation to spaces, single spaces. */
    internal fun normalize(text: String): String =
        Normalizer
            .normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFC)
            .replace(Regex("[^\\p{L}\\p{N}']+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private const val ECHO_MIN_TERMS = 3

    /** "Copyright WDR 2021" and the like: a year after the phrase. */
    private const val YEAR_TAIL = 5
}
