package com.jsos.phone.tts

import com.jsos.phone.audio.SpeechMotionFrame
import kotlin.math.abs
import kotlin.math.sqrt

/** Approximate mouth posture when a speech engine exposes a playback clock but no waveform. */
internal class TtsMouthTiming(private val text: String, speed: Float = 1f) {
    private val charMillis = 65f / speed.coerceIn(0.5f, 2f)
    private var first = 0
    private var limit = text.length
    private var anchor = 0L

    /** Android calls this as the audio for this span reaches the speaker. */
    fun word(start: Int, end: Int, at: Long) {
        if (start !in text.indices || end !in start + 1..text.length) return
        first = start
        limit = end
        anchor = at
    }

    fun at(position: Long, sequence: Long, clipDuration: Long = 0): SpeechMotionFrame {
        val step = if (clipDuration > 0 && text.isNotEmpty()) clipDuration.toFloat() / text.length else charMillis
        val index = first + ((position - anchor).coerceAtLeast(0) / step).toInt()
        val c = text.getOrNull(index)?.takeIf { index < limit }?.lowercaseChar()
        val (level, bright, noisy) = when (c) {
            null, 'm', 'b', 'p' -> Triple(0f, .5f, 0f)
            'a', 'ä' -> Triple(.85f, .45f, .1f)
            'o', 'u', 'ö', 'ü' -> Triple(.55f, .12f, .1f)
            'e', 'i', 'y' -> Triple(.58f, .83f, .1f)
            's', 'z', 'f', 'v', 'x' -> Triple(.28f, .75f, .85f)
            else -> if (c.isLetterOrDigit()) Triple(.36f, .5f, .25f) else Triple(0f, .5f, 0f)
        }
        return SpeechMotionFrame(0, sequence, level, bright, noisy, measured = false)
    }
}

/** Android's Visualizer returns centred unsigned PCM8 for the individual playing session. */
internal fun clipWaveform(wave: ByteArray, sequence: Long, count: Int = wave.size): SpeechMotionFrame {
    if (count == 0) return SpeechMotionFrame(0, sequence)
    var sum = 0L
    var squares = 0.0
    var slope = 0
    var crossings = 0
    var previous = 0
    for (i in 0 until count) {
        val sample = (wave[i].toInt() and 255) - 128
        sum += sample
        squares += sample * sample
        if (i > 0) {
            slope += abs(sample - previous)
            if ((sample >= 0) != (previous >= 0)) crossings++
        }
        previous = sample
    }
    val mean = sum.toDouble() / count
    val rms = sqrt((squares / count - mean * mean).coerceAtLeast(0.0))
    val level = ((rms - 1.0) / 22.0).coerceIn(0.0, 1.0).toFloat()
    if (level <= .025f) return SpeechMotionFrame(0, sequence)
    val pairs = (count - 1).coerceAtLeast(1)
    val brightness = ((slope / pairs.toDouble() / rms - .05) / .78).coerceIn(0.0, 1.0).toFloat()
    val noise = ((crossings / pairs.toDouble() - .018) / .29).coerceIn(0.0, 1.0).toFloat()
    return SpeechMotionFrame(0, sequence, level, brightness, noise)
}

/**
 * A device TTS engine may deliver PCM before it speaks. Only small envelope windows are kept.
 * Playback position comes from onStart and onRangeStart; synthesising a buffer emits nothing.
 */
internal class DeviceSpeechEnvelope(
    val sampleRate: Int,
    channels: Int,
) {
    private val frameBytes = channels * 2
    private val windowFrames = (sampleRate * 32 / 1000).coerceAtLeast(1)
    private val window = ByteArray(windowFrames)
    private var frameByte = 0
    private var used = 0
    private val levels = ArrayList<SpeechMotionFrame>()

    @Synchronized
    fun accept(pcm: ByteArray) {
        if (levels.size >= MAX_WINDOWS) return
        for (byte in pcm) {
            // The high byte of the first PCM16LE channel, converted to centred unsigned PCM8.
            // Keep the frame cursor across arbitrarily split PCM callbacks.
            if (frameByte == 1) {
                window[used++] = (byte.toInt() xor 0x80).toByte()
                if (used == windowFrames) {
                    levels += clipWaveform(window, 0)
                    used = 0
                    if (levels.size >= MAX_WINDOWS) return
                }
            }
            if (++frameByte == frameBytes) frameByte = 0
        }
    }

    @Synchronized
    fun at(frame: Long, sequence: Long): SpeechMotionFrame? {
        if ((levels.isEmpty() && used == 0) || frame < 0) return null
        val index = frame / windowFrames
        if (index >= MAX_WINDOWS) return null
        val complete = levels.getOrNull(index.toInt())
        if (complete != null) return complete.copy(sequence = sequence)
        if (index.toInt() == levels.size && frame % windowFrames < used) {
            return clipWaveform(window, sequence, used)
        }
        // PCM has not reached this playback position yet, or the provider has reached its tail.
        return SpeechMotionFrame(0, sequence)
    }

    private companion object {
        const val MAX_WINDOWS = 37_500 // Twenty minutes, well beyond a regular chat reply.
    }
}
