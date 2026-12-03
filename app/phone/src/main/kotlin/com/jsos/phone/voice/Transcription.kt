package com.jsos.phone.voice

import com.jsos.extension.phone.ExtensionRecognizer
import com.jsos.extension.phone.ExtensionTranscript

/** What a recogniser made of one utterance. */
sealed interface Transcript {
    data class Text(
        val text: String,
    ) : Transcript

    /** Nothing was said, or only what a model makes up from silence. */
    data object NoSpeech : Transcript

    data class Failed(
        val message: String,
    ) : Transcript
}

/** A recogniser for whole utterances (after the speaker stopped): accuracy over speed. */
interface Transcriber {
    /** Stable id for the settings. */
    val id: String

    /** Name on the settings card. */
    val label: String

    /** Why it cannot run now (no key, gateway offline), or null when it can. */
    fun unavailable(): String?

    /**
     * [language] is the speaker's main language ("de", "en"); [vocabulary] the names and words
     * in the user's world that must come out right.
     */
    suspend fun transcribe(
        utterance: Utterance,
        language: String,
        vocabulary: List<String>,
    ): Transcript
}

/** The language part of a tag ("de-DE" -> "de"), German when none is set (2.x). */
fun transcriptionLanguage(tag: String?): String =
    tag
        ?.substringBefore('-')
        ?.lowercase()
        ?.takeIf { it.length in 2..3 }
        ?: "de"

/** the user's recognition settings: the chosen recogniser's id and his own words (comma separated). */
data class RecognitionSettings(
    val choice: String,
    val words: String = "",
)

/** One recogniser to choose; [problem] says why it cannot run now (no key, gateway offline). */
data class RecognitionOption(
    val id: String,
    val label: String,
    val problem: String? = null,
)

/** An extension's recogniser (a gateway plugin, say) as one of Core's. */
class ExtensionTranscriber(
    private val recognizer: ExtensionRecognizer,
) : Transcriber {
    override val id: String get() = recognizer.id
    override val label: String get() = recognizer.label

    override fun unavailable(): String? = runCatching { recognizer.unavailable() }.getOrElse { "not available" }

    override suspend fun transcribe(
        utterance: Utterance,
        language: String,
        vocabulary: List<String>,
    ): Transcript =
        when (
            val outcome =
                runCatching { recognizer.transcribe(utterance.wav(), utterance.durationMs, language, vocabulary) }
                    .getOrElse { ExtensionTranscript.Failed("${recognizer.label} failed") }
        ) {
            is ExtensionTranscript.Text ->
                if (outcome.text.isBlank()) {
                    Transcript.NoSpeech
                } else {
                    Transcript.Text(
                        outcome.text,
                    )
                }
            ExtensionTranscript.NoSpeech -> Transcript.NoSpeech
            is ExtensionTranscript.Failed -> Transcript.Failed(outcome.message)
        }
}
