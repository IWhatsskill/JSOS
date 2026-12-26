package com.jsos.phone.voice

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.sqrt

/** One spoken utterance: 24 kHz mono 16-bit PCM. */
class Utterance(
    val pcm: ByteArray,
) {
    val durationMs: Int get() = (pcm.size * MS_PER_SECOND / (SAMPLE_RATE * 2)).toInt()

    /** The utterance as a WAV file, the format every recogniser here takes. */
    fun wav(): ByteArray {
        val header = ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(WAV_HEADER_BYTES - 8 + pcm.size)
        header.put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(FMT_CHUNK_BYTES)
        header.putShort(1) // PCM
        header.putShort(1) // mono
        header.putInt(SAMPLE_RATE)
        header.putInt(SAMPLE_RATE * 2)
        header.putShort(2)
        header.putShort(BITS_PER_SAMPLE)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcm.size)
        return header.array() + pcm
    }

    companion object {
        const val SAMPLE_RATE = 24_000

        /** 20 ms at 24 kHz, 16-bit mono. */
        const val FRAME_BYTES = 960
        private const val MS_PER_SECOND = 1_000L
        private const val WAV_HEADER_BYTES = 44
        private const val FMT_CHUNK_BYTES = 16
        private const val BITS_PER_SAMPLE: Short = 16
    }
}

/**
 * Finds one utterance in 20 ms frames, with JSOS 2.x's gateway recorder values: it starts after
 * three loud frames over the running noise floor and keeps half a second before them, it ends
 * after 0.9 s of quiet; nothing in 10 s is no speech, more than 45 s is too long. Of the quiet at
 * the end only 0.3 s stays, so no word ending is lost and no silence travels.
 */
class UtteranceDetector(private val dictation: Boolean = false) {
    sealed interface Step {
        data object Waiting : Step

        data object Speaking : Step

        class Segment(val utterance: Utterance) : Step

        class Done(
            val utterance: Utterance,
            val atLimit: Boolean = false,
        ) : Step

        data object NoSpeech : Step

        data object TooLong : Step
    }

    private val preRoll = ArrayDeque<ByteArray>()
    private val pcm = ByteArrayOutputStream()
    private var started = false
    private var voiced = 0
    private var silent = 0
    private var noiseFloor = INITIAL_NOISE_FLOOR
    private var backgroundAtStart = INITIAL_NOISE_FLOOR
    private var peak = 0.0
    private var elapsedMs = 0L
    private var speechMs = 0L
    private var segmentMs = 0L
    private var hasSegment = false

    /** True once speech began (the strip says HEAR). */
    val heard: Boolean get() = started

    internal var frameRms: Double = 0.0
        private set

    fun feed(frame: ByteArray): Step {
        val frameMs = frame.size * FRAME_MS / Utterance.FRAME_BYTES
        elapsedMs += frameMs
        val level = rms(frame)
        frameRms = level
        // Forget a transient in a few hundred milliseconds, even on a long recording.
        peak = max(peak * PEAK_DECAY, level)
        if (!started) {
            preRoll.addLast(frame)
            while (preRoll.size > PRE_ROLL_FRAMES) preRoll.removeFirst()
            val isVoice = level >= max(START_MIN_LEVEL, noiseFloor * START_FACTOR)
            if (!isVoice) noiseFloor = noiseFloor * FLOOR_KEEP + level * (1 - FLOOR_KEEP)
            voiced = if (isVoice) voiced + 1 else 0
            if (voiced >= START_FRAMES) {
                backgroundAtStart = noiseFloor
                started = true
                preRoll.forEach(pcm::write)
                preRoll.clear()
                return Step.Speaking
            }
            return if (elapsedMs >= NO_SPEECH_MS) Step.NoSpeech else Step.Waiting
        }
        pcm.write(frame)
        speechMs += frameMs
        segmentMs += frameMs
        // Never learn normal speech as background after a loud first syllable.
        val ceiling = max(backgroundAtStart, MAX_QUIET_LEVEL / END_FACTOR)
        if (level < peak * 0.42 || level < MAX_QUIET_LEVEL) {
            val target = minOf(level, ceiling)
            noiseFloor += (target - noiseFloor) * if (target > noiseFloor) 0.03 else 0.08
        }
        silent = if (level < max(END_MIN_LEVEL, noiseFloor * END_FACTOR)) silent + 1 else 0
        if (!dictation && speechMs >= MAX_SPEECH_MS) return Step.TooLong
        if (dictation && speechMs >= MAX_DICTATION_MS) {
            return Step.Done(takeUtterance(), atLimit = true)
        }
        val endSilence = if (dictation) DICTATION_END_SILENCE_FRAMES else END_SILENCE_FRAMES
        if (silent >= endSilence) {
            val tail = (endSilence - KEPT_SILENCE_FRAMES) * frame.size
            val utterance = takeUtterance(tail)
            return when {
                utterance.durationMs >= MIN_SPEECH_MS -> Step.Done(utterance)
                hasSegment -> Step.Done(Utterance(ByteArray(0)))
                else -> Step.NoSpeech
            }
        }
        if (dictation && (segmentMs >= MAX_SEGMENT_MS ||
                segmentMs >= MIN_SEGMENT_MS && silent >= SEGMENT_SILENCE_FRAMES)) {
            hasSegment = true
            return Step.Segment(takeUtterance())
        }
        return Step.Speaking
    }

    fun finishDraft(): Step.Done = Step.Done(
        if (started && speechMs >= MIN_SPEECH_MS) takeUtterance() else Utterance(ByteArray(0)),
        atLimit = true,
    )

    private fun takeUtterance(trimBytes: Int = 0): Utterance {
        val audio = pcm.toByteArray()
        pcm.reset()
        segmentMs = 0
        return Utterance(if (trimBytes == 0) audio else audio.copyOf((audio.size - trimBytes).coerceAtLeast(0)))
    }

    private fun rms(frame: ByteArray): Double {
        var squares = 0.0
        var offset = 0
        while (offset + 1 < frame.size) {
            val sample =
                ((frame[offset + 1].toInt() shl BYTE_BITS) or (frame[offset].toInt() and BYTE_MASK))
                    .toShort()
                    .toInt()
            squares += sample.toDouble() * sample
            offset += 2
        }
        return sqrt(squares / max(1, offset / 2))
    }

    private companion object {
        const val FRAME_MS = 20
        const val PRE_ROLL_FRAMES = 25
        const val START_FRAMES = 3
        const val END_SILENCE_FRAMES = 45
        const val DICTATION_END_SILENCE_FRAMES = 120
        const val SEGMENT_SILENCE_FRAMES = 18
        const val MIN_SEGMENT_MS = 8_000L
        const val MAX_SEGMENT_MS = 30_000L
        const val MAX_DICTATION_MS = 120_000L
        const val KEPT_SILENCE_FRAMES = 15
        const val NO_SPEECH_MS = 10_000L
        const val MAX_SPEECH_MS = 45_000L
        const val MIN_SPEECH_MS = 150
        const val INITIAL_NOISE_FLOOR = 120.0
        const val FLOOR_KEEP = 0.97
        const val PEAK_DECAY = 0.90
        const val MAX_QUIET_LEVEL = 600.0
        const val START_MIN_LEVEL = 500.0
        const val START_FACTOR = 2.3
        const val END_MIN_LEVEL = 400.0
        const val END_FACTOR = 1.8
        const val BYTE_BITS = 8
        const val BYTE_MASK = 0xff
    }
}
