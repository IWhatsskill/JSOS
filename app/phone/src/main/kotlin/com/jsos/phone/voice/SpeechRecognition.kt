package com.jsos.phone.voice

/** One recognition attempt's outcome. */
sealed interface SpeechResult {
    data class Text(
        val text: String,
        val requiresConfirmation: Boolean = false,
    ) : SpeechResult

    /** Nothing was said in time; not an error. */
    data object Empty : SpeechResult

    data class Error(
        val message: String,
    ) : SpeechResult
}

/** One-shot speech recognition; Agent Wake chains attempts. Callbacks may arrive on any thread. */
interface SpeechRecognition {
    val available: Boolean

    fun listen(
        languageTag: String?,
        onPartial: (String) -> Unit = {},
        onResult: (SpeechResult) -> Unit,
    )

    /** Meter-capable engines emit normalized samples and null when capture ends. */
    fun listenWithLevel(
        languageTag: String?,
        onLevel: ((Float?) -> Unit)?,
        onPartial: (String) -> Unit = {},
        onResult: (SpeechResult) -> Unit,
    ) = listen(languageTag, onPartial, onResult)

    /** Chat dictation may publish completed segments before the user finishes speaking. */
    fun dictate(
        languageTag: String?,
        onLevel: ((Float?) -> Unit)?,
        onPartial: (String) -> Unit = {},
        onResult: (SpeechResult) -> Unit,
    ) = listenWithLevel(languageTag, onLevel, onPartial, onResult)

    /** Finish recording and return a draft for review. Unsupported recognizers can only cancel. */
    fun finishDraft(): Boolean = false

    fun stop()
}
