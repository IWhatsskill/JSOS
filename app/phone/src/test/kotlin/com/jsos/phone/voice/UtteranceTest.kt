package com.jsos.phone.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class UtteranceTest {
    /** One 20 ms frame: a 200 Hz tone of [amplitude] (0 = silence). */
    private fun frame(amplitude: Int): ByteArray {
        val samples = Utterance.FRAME_BYTES / 2
        val buffer = ByteBuffer.allocate(Utterance.FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        repeat(
            samples,
        ) { i -> buffer.putShort((amplitude * sin(2 * PI * 200 * i / Utterance.SAMPLE_RATE)).toInt().toShort()) }
        return buffer.array()
    }

    private val quiet = frame(40)
    private val loud = frame(4_000)

    @Test
    fun `speech is found with half a second before it, it ends after quiet and keeps 0,3 s of it`() {
        val detector = UtteranceDetector()
        repeat(50) { assertEquals(UtteranceDetector.Step.Waiting, detector.feed(quiet)) }
        var step: UtteranceDetector.Step = UtteranceDetector.Step.Waiting
        repeat(50) { step = detector.feed(loud) }
        assertEquals(UtteranceDetector.Step.Speaking, step)
        assertTrue(detector.heard)
        repeat(44) { assertEquals(UtteranceDetector.Step.Speaking, detector.feed(quiet)) }
        val done = detector.feed(quiet) as UtteranceDetector.Step.Done
        // 25 frames before the start (22 quiet, 3 loud), 47 loud, 15 of the 45 quiet: 87 frames.
        assertEquals(87 * 20, done.utterance.durationMs)
    }

    @Test
    fun `ten seconds without speech is no speech, 45 seconds of it is too long`() {
        val silent = UtteranceDetector()
        var step: UtteranceDetector.Step = UtteranceDetector.Step.Waiting
        repeat(500) { step = silent.feed(quiet) }
        assertEquals(UtteranceDetector.Step.NoSpeech, step)

        val talker = UtteranceDetector()
        var last: UtteranceDetector.Step = UtteranceDetector.Step.Waiting
        repeat(2_300) { if (last != UtteranceDetector.Step.TooLong) last = talker.feed(loud) }
        assertEquals(UtteranceDetector.Step.TooLong, last)
    }

    @Test
    fun `long dictation keeps a short pause and stages at the safety limit`() {
        val detector = UtteranceDetector(dictation = true)
        repeat(420) { detector.feed(loud) }
        val pause = List(50) { detector.feed(quiet) }
        assertEquals(1, pause.count { it is UtteranceDetector.Step.Segment })
        assertTrue(pause.none { it is UtteranceDetector.Step.Done })
        val continuation = generateSequence { detector.feed(loud) }
            .take(6_001)
            .first { it is UtteranceDetector.Step.Done } as UtteranceDetector.Step.Done
        assertTrue(continuation.atLimit)
        assertTrue(continuation.utterance.pcm.isNotEmpty())
    }

    @Test
    fun loudOnsetAndImpulsesNeverTurnContinuedSpeechIntoSilence() {
        val speech = listOf(1_100, 1_500, 2_000, 2_600, 3_000).map(::frame)
        val peaks = listOf(6_000, 12_000, 20_000, 30_000).map(::frame)
        for (long in listOf(false, true)) repeat(300) { sample ->
            val mic = UtteranceDetector(dictation = long)
            repeat(24) { mic.feed(quiet) }
            val high = peaks[sample % peaks.size]
            repeat(3 + sample % 12) { mic.feed(high) }
            val regular = speech[sample % speech.size]
            repeat(190) { index ->
                val next = if (index == 30 || index == 84 || index == 125) high else regular
                assertEquals(UtteranceDetector.Step.Speaking, mic.feed(next))
            }
            val tail = if (long) 120 else 45
            repeat(tail - 1) { assertEquals(UtteranceDetector.Step.Speaking, mic.feed(quiet)) }
            assertTrue(mic.feed(quiet) is UtteranceDetector.Step.Done)
        }
    }

    @Test
    fun aLouderBackgroundBelowSpeechStillEndsTheRecording() {
        for (long in listOf(false, true)) {
            val mic = UtteranceDetector(dictation = long)
            repeat(25) { mic.feed(quiet) }
            repeat(54) { mic.feed(loud) }
            val background = frame(760)
            val end = (1..200).firstOrNull { mic.feed(background) is UtteranceDetector.Step.Done }
            assertTrue(end != null && end >= if (long) 120 else 45)
        }
    }

    @Test
    fun `the WAV carries 24 kHz mono 16-bit PCM with consistent sizes`() {
        val wav = Utterance(ByteArray(4_800)).wav()
        val header = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals(wav.size - 8, header.getInt(4))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals(1, header.getShort(22).toInt())
        assertEquals(24_000, header.getInt(24))
        assertEquals(48_000, header.getInt(28))
        assertEquals(16, header.getShort(34).toInt())
        assertEquals(4_800, header.getInt(40))
        assertEquals(100, Utterance(ByteArray(4_800)).durationMs)
    }
}
