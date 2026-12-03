package com.jsos.phone.tts

import com.jsos.phone.audio.SpeechMotionFrame

/** A speech synthesiser: Android's built-in engine now, ElevenLabs or the gateway later. */
interface TtsEngine {
    /** Human-readable provider name for the TTS card ("Android"). */
    val provider: String

    /** True once the engine can speak in the configured language. */
    val ready: Boolean

    /**
     * Speaks [text]; earlier utterances are dropped. [onDone] fires when playback ends or fails
     * (with [interrupted] true when another speak or stop cut it short).
     */
    fun speak(
        text: String,
        onDone: (interrupted: Boolean) -> Unit = {},
    )

    /** Motion belongs only to this utterance. Silent providers leave the callback untouched. */
    fun speakTracked(
        text: String,
        voice: String?,
        onMotion: (SpeechMotionFrame) -> Unit,
        onDone: (interrupted: Boolean) -> Unit,
    ) = speakAs(text, voice, onDone)

    fun stop()

    fun release()

    /** Speaks [text] with [voice] (a voice of the chosen provider) instead of the chosen one. */
    fun speakAs(
        text: String,
        voice: String?,
        onDone: (interrupted: Boolean) -> Unit = {},
    ) = speak(text, onDone)
}
