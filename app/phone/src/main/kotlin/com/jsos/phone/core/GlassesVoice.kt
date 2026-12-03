package com.jsos.phone.core

/**
 * What the glasses' voice button does (JSOS 2.x `GlassesVoiceButtonMode`): [COMMAND] dictates a
 * message into the input row, [LIVE] starts or ends a Live Talk call. 2.x starts in COMMAND.
 */
enum class GlassesVoiceMode(
    val id: String,
) {
    COMMAND("command"),
    LIVE("live"),
    ;

    companion object {
        fun fromId(id: String?): GlassesVoiceMode = entries.firstOrNull { it.id == id } ?: COMMAND
    }
}

/** Words that, said alone, act on the input row instead of being dictated (2.x voice commands). */
enum class DictationCommand {
    SEND,
    CLEAR,
    ;

    companion object {
        private val SEND_WORDS = setOf("senden", "send", "abschicken", "schick ab", "schicken")
        private val CLEAR_WORDS = setOf("löschen", "loeschen", "clear", "abbrechen", "verwerfen")

        /** The command [text] is, or null when it is text to dictate. */
        fun of(text: String): DictationCommand? {
            val said =
                text
                    .trim()
                    .trimEnd('.', '!', '?')
                    .trim()
                    .lowercase()
            return when (said) {
                in SEND_WORDS -> SEND
                in CLEAR_WORDS -> CLEAR
                else -> null
            }
        }
    }
}
