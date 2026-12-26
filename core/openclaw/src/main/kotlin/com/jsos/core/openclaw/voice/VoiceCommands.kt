package com.jsos.core.openclaw.voice

/** What a spoken utterance turned into. */
sealed interface VoiceResult {
    /** Ordinary words are preserved. Only explicit symbol commands are converted. */
    data class Text(
        val text: String,
    ) : VoiceResult

    /** A local action ("take photo", "scroll up"); never sent to the gateway. */
    data class Command(
        val command: String,
    ) : VoiceResult

    data object Empty : VoiceResult
}

/**
 * Turns recognised speech into terminal-friendly text, ported from JSOS 2.x
 * `VoiceCommandHandler`: whole-word replacements for spoken punctuation (English and German)
 * and a fixed set of local commands recognised at the start of an utterance.
 */
object VoiceCommands {
    fun interpret(spoken: String): VoiceResult {
        val trimmed = spoken.trim()
        if (trimmed.isEmpty()) return VoiceResult.Empty
        val lower = trimmed.lowercase()
        SPECIAL_COMMANDS.firstOrNull { lower == it || (it != "foto" && it != "take photo" && lower.startsWith("$it ")) }?.let {
            return VoiceResult.Command(it)
        }
        var text = trimmed
        for ((word, symbol) in WORD_MAPPINGS) {
            text =
                text.replace(
                    Regex("(?<![\\p{L}\\p{N}])${Regex.escape(word)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE),
                    Regex.escapeReplacement(symbol),
                )
        }
        // Spoken symbols arrive as separate words; attach them the way they are typed.
        if (text == trimmed) return VoiceResult.Text(trimmed)
        text = JOIN_BOTH.replace(text, "$1")
        text = JOIN_AFTER.replace(text, "$1")
        text = JOIN_BEFORE.replace(text, "$1")
        text = text.replace(Regex(" +\\n *| *\\n +"), "\n")
        return VoiceResult.Text(text.trim().ifEmpty { return VoiceResult.Empty })
    }

    /** "/" and "@" sit between words without spaces: "a/b", "name@host". */
    private val JOIN_BOTH = Regex("\\s*([/@])\\s*")

    /** Prefix symbols take the following word: "-la", "#tag", "\$HOME", "(x". */
    private val JOIN_AFTER = Regex("([\\-_#\\$(\\[{])\\s+")

    /** Punctuation takes the preceding word: "Hallo.", "a, b", "50%", "x)". */
    private val JOIN_BEFORE = Regex("\\s+([.,;:%)\\]}])")

    /** Longest phrases first so "forward slash" wins over "slash". */
    val WORD_MAPPINGS: List<Pair<String, String>> =
        listOf(
            "forward slash" to "/",
            "back slash" to "\\",
            "backslash" to "\\",
            "slash" to "/",
            "schrägstrich" to "/",
            "bindestrich" to "-",
            "underscore" to "_",
            "unterstrich" to "_",
            "at sign" to "@",
            "dollar sign" to "$",
            "caret" to "^",
            "ampersand" to "&",
            "and sign" to "&",
            "asterisk" to "*",
            "open paren" to "(",
            "close paren" to ")",
            "klammer auf" to "(",
            "klammer zu" to ")",
            "open bracket" to "[",
            "close bracket" to "]",
            "open brace" to "{",
            "close brace" to "}",
            "backtick" to "`",
            "single quote" to "'",
            "anführungszeichen" to "\"",
            "gleichheitszeichen" to "=",
            "newline" to "\n",
            "neue zeile" to "\n",
        ).sortedByDescending { it.first.length }

    val SPECIAL_COMMANDS: Set<String> =
        setOf(
            "escape",
            "scroll up",
            "scroll down",
            "take screenshot",
            "take photo",
            "foto",
            "switch mode",
            "navigate mode",
            "scroll mode",
            "command mode",
        )
}
