package com.jsos.phone.voice

import kotlin.math.log10

/** Visual full scale. Android's relative recognizer dB and signed PCM16 RMS use different units. */
internal object SpeechMicLevel {
    fun android(rmsDb: Float): Float? = rmsDb.takeIf { it.isFinite() }?.let { (it / 12f).coerceIn(0f, 1f) }

    fun pcm16(rms: Double): Float {
        if (!rms.isFinite() || rms <= 0.0) return 0f
        val dbfs = 20 * log10(rms / 32768.0)
        return ((dbfs + 56) / 40).coerceIn(0.0, 1.0).toFloat()
    }
}
