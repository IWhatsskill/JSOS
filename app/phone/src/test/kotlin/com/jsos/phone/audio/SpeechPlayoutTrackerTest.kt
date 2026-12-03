package com.jsos.phone.audio

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechPlayoutTrackerTest {
    @Test
    fun queuedSamplesDoNotMoveTheMouthBeforeTheSpeakerAdvances() {
        val tracker = SpeechPlayoutTracker()
        val epoch = tracker.reset().generation
        val n = SpeechPlayoutTracker.WINDOW_FRAMES
        val pcm = tone(n * 2, 220.0)
        tracker.accept(epoch, pcm, 0, pcm.size)
        assertNull(tracker.at(0))
        val first = requireNotNull(tracker.at(1))
        assertTrue(first.level > 0.1f)
        assertEquals(epoch, first.generation)
        assertNull(tracker.at(n / 2))
        val second = requireNotNull(tracker.at(n))
        assertTrue(second.sequence > first.sequence)
        assertEquals(0f, requireNotNull(tracker.at(n * 2)).level, 0f)
        assertFalse(tracker.needsPolling)
        assertNull(tracker.at(n * 2))
    }

    @Test
    fun clearInvalidatesOldGenerationAndCannotReplayLatePreviouslyAcceptedSound() {
        val tracker = SpeechPlayoutTracker()
        val generation = tracker.reset().generation
        val pcm = tone(1000, 220.0)
        tracker.accept(generation, pcm, 0, pcm.size)
        assertTrue(requireNotNull(tracker.at(32)).level > 0f)
        val clear = tracker.reset(32)
        assertTrue(clear.reset)
        assertTrue(clear.generation > generation)
        assertEquals(0f, clear.level, 0f)
        tracker.rebase(0)
        tracker.accept(generation, pcm, 0, pcm.size)
        assertNull(tracker.at(0))
        assertFalse(tracker.needsPolling)
        tracker.accept(clear.generation, pcm, 0, pcm.size)
        val audible = requireNotNull(tracker.at(16))
        assertTrue(audible.level > 0f)
        assertFalse(audible.reset)
        assertTrue(audible.sequence > clear.sequence)
    }

    @Test
    fun partialWritesAndSilenceUseOnlyTheAcceptedPcmRegion() {
        val tracker = SpeechPlayoutTracker()
        val epoch = tracker.reset().generation
        val n = SpeechPlayoutTracker.WINDOW_FRAMES
        val pcm = tone(n * 2, 220.0) + ByteArray(n * 2)
        tracker.accept(epoch, pcm, n * 2, n)
        tracker.accept(epoch, pcm, n * 3, n)
        tracker.accept(epoch, pcm, n * 4, n * 2)
        assertTrue(requireNotNull(tracker.at(1)).level > 0f)
        assertEquals(0f, requireNotNull(tracker.at(n + 1)).level, 0f)
        assertNull(tracker.at(n * 2))
    }

    @Test
    fun fricativesAreDistinguishedFromLowPitchedVoicedSoundAtComparableLevel() {
        fun sample(hz: Double): SpeechMotionFrame {
            val tracker = SpeechPlayoutTracker()
            val epoch = tracker.reset().generation
            val pcm = tone(768, hz)
            tracker.accept(epoch, pcm, 0, pcm.size)
            return requireNotNull(tracker.at(12))
        }
        val low = sample(160.0)
        val high = sample(4050.0)
        assertTrue(high.brightness > low.brightness + 0.35f)
        assertTrue(high.noisiness > low.noisiness + 0.35f)
        assertEquals(low.level, high.level, 0.05f)
    }

    @Test
    fun anUnsignedCounterWrapAndLatePollDoNotResurrectAnOldWindow() {
        val tracker = SpeechPlayoutTracker()
        val epoch = tracker.reset(-4).generation
        val pcm = tone(768 * 3, 300.0)
        tracker.accept(epoch, pcm, 0, pcm.size)
        assertTrue(requireNotNull(tracker.at(1)).level > 0f)
        assertEquals(0f, requireNotNull(tracker.at(768 * 3 - 4)).level, 0f)
        assertFalse(tracker.needsPolling)
    }

    private fun tone(samples: Int, hz: Double): ByteArray =
        ByteArray(samples * 2).also { bytes ->
            for (i in 0 until samples) {
                val value = (6000 * sin(2 * PI * hz * i / 24000)).toInt()
                bytes[i * 2] = value.toByte()
                bytes[i * 2 + 1] = (value shr 8).toByte()
            }
        }
}
