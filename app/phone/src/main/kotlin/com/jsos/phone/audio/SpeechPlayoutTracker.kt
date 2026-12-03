package com.jsos.phone.audio

import kotlin.math.abs
import kotlin.math.sqrt

/** Acoustic features for one position of Core Live Talk's speaker, never microphone PCM. */
data class SpeechMotionFrame(
    val generation: Long,
    val sequence: Long,
    val level: Float = 0f,
    val brightness: Float = 0.5f,
    val noisiness: Float = 0f,
    /** Explicit clear, stop, or new stream. Consumers must discard older work immediately. */
    val reset: Boolean = false,
    /** False for a word-clock-only estimate when the engine supplies no actual waveform. */
    val measured: Boolean = true,
)

/** Called under the speaker lock. All positions are in mono PCM16 frames. */
internal class SpeechPlayoutTracker {
    var generation = 0L
        private set
    private var sequence = 0L
    private var submitted = 0L
    private var played = 0L
    private var lastRawHead = 0L
    private val windows = ArrayDeque<Window>()
    private var presented: Window? = null
    private var audible = false

    val needsPolling: Boolean get() = windows.isNotEmpty() || audible

    fun reset(rawHead: Int = 0): SpeechMotionFrame {
        generation++
        sequence = 0
        submitted = 0
        rebase(rawHead)
        windows.clear()
        presented = null
        audible = false
        return SpeechMotionFrame(generation, sequence, reset = true)
    }

    /** Position where the newly flushed hardware buffer begins. */
    fun rebase(rawHead: Int) {
        played = 0
        lastRawHead = rawHead.toLong() and UINT_MASK
    }

    /** Only bytes accepted by AudioTrack.write are accounted for. */
    fun accept(epoch: Long, pcm: ByteArray, offset: Int, length: Int) {
        if (epoch != generation) return
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            val tail = windows.lastOrNull()
            val window = if (tail == null || tail.samples == WINDOW_FRAMES) {
                Window(submitted).also {
                    windows.addLast(it)
                    if (windows.size > MAX_WINDOWS) windows.removeFirst()
                }
            } else tail
            val count = minOf((end - i) / 2, WINDOW_FRAMES - window.samples)
            val next = i + count * 2
            while (i < next) {
                val sample = (pcm[i].toInt() and 255) or (pcm[i + 1].toInt() shl 8)
                window.add(sample)
                i += 2
            }
            submitted += count
        }
    }

    /** Observe the unsigned playback head. A late/past window is never replayed to catch up. */
    fun at(rawHead: Int): SpeechMotionFrame? {
        val raw = rawHead.toLong() and UINT_MASK
        val delta = raw - lastRawHead
        played = when {
            delta >= 0 -> played + delta
            delta < -HALF_UINT -> played + delta + UINT_MASK + 1
            else -> raw // Some devices report their post-flush zero on a later read.
        }.coerceAtMost(submitted)
        lastRawHead = raw
        while (windows.isNotEmpty() && windows.first().end <= played) windows.removeFirst()
        val window = windows.firstOrNull()?.takeIf { played > 0 && played >= it.start }
        if (presented === window) return null
        presented = window
        val next = window?.frame(generation, sequence + 1) ?: SpeechMotionFrame(generation, sequence + 1)
        if (!audible && next.level == 0f) return null
        audible = next.level > 0f
        sequence++
        return next
    }

    private class Window(val start: Long) {
        var samples = 0
        val end: Long get() = start + samples
        private var squares = 0.0
        private var slope = 0L
        private var crossings = 0
        private var last = 0

        fun add(sample: Int) {
            squares += sample.toDouble() * sample
            if (samples > 0) {
                slope += abs(sample - last)
                if ((sample >= 0) != (last >= 0)) crossings++
            }
            samples++
            last = sample
        }

        fun frame(epoch: Long, seq: Long): SpeechMotionFrame {
            val rms = sqrt(squares / samples)
            val level = ((rms - 180.0) / 4500.0).coerceIn(0.0, 1.0).toFloat()
            if (level <= 0.025f) return SpeechMotionFrame(epoch, seq)
            val pairs = (samples - 1).coerceAtLeast(1)
            val confidence = ((level - 0.025f) / 0.16f).coerceIn(0f, 1f)
            val bright = ((slope.toDouble() / pairs / rms - 0.05) / 0.78).coerceIn(0.0, 1.0).toFloat()
            val noise = ((crossings.toDouble() / pairs - 0.018) / 0.29).coerceIn(0.0, 1.0).toFloat()
            return SpeechMotionFrame(epoch, seq, level, 0.5f + ((bright - 0.5f) * confidence), noise * confidence)
        }
    }

    companion object {
        const val WINDOW_FRAMES = 768 // 32 ms at the relay's 24 kHz
        private const val MAX_WINDOWS = 160
        private const val UINT_MASK = 0xffff_ffffL
        private const val HALF_UINT = 0x8000_0000L
    }
}
