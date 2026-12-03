package com.jsos.phone.voice

/** One recognition attempt's outcome. */
sealed interface SpeechResult {
    data class Text(
        val text: String,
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

    fun stop()
}
