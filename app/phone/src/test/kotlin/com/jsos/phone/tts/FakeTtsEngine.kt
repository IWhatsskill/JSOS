package com.jsos.phone.tts

import com.jsos.phone.audio.SpeechMotionFrame
import java.util.concurrent.CopyOnWriteArrayList

/** Synthesiser stand-in: records texts, finishes on request. */
class FakeTtsEngine : TtsEngine {
    val spoken = CopyOnWriteArrayList<String>()
    var stops = 0
    private var onDone: ((Boolean) -> Unit)? = null

    @Volatile
    private var motion: ((SpeechMotionFrame) -> Unit)? = null

    override fun speakTracked(
        text: String,
        voice: String?,
        onMotion: (SpeechMotionFrame) -> Unit,
        onDone: (Boolean) -> Unit,
    ) {
        motion = onMotion
        speakAs(text, voice, onDone)
    }

    fun playFirstWord() { motion?.invoke(SpeechMotionFrame(1, 1, .6f)) }


    override val provider: String = "Fake"
    override val ready: Boolean = true

    override fun speak(
        text: String,
        onDone: (interrupted: Boolean) -> Unit,
    ) {
        this.onDone?.invoke(true)
        spoken += text
        this.onDone = onDone
    }

    override fun stop() {
        stops++
        onDone?.invoke(true)
        onDone = null
    }

    override fun release() = stop()

    fun finish() {
        val completed = onDone
        onDone = null
        completed?.invoke(false)
    }
}
