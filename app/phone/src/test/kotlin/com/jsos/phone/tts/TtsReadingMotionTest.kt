package com.jsos.phone.tts

import com.jsos.phone.audio.SpeechMotionFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsReadingMotionTest {
    @Test
    fun clipSilenceAndConstantDeviceBiasDoNotOpenTheMouth() {
        for (dc in listOf(0, 75, 128, 255)) {
            assertEquals(0f, clipWaveform(ByteArray(128) { dc.toByte() }, 1).level, 0f)
        }
        val speech = clipWaveform(ByteArray(128) { if (it % 4 < 2) 102 else 152.toByte() }, 2)
        assertTrue(speech.measured)
        assertTrue(speech.level > .5f)
        assertTrue(speech.noisiness > 0f)
    }

    @Test
    fun androidSynthesisBuffersOnlyDriveTheirMatchingPlaybackFrames() {
        val audio = DeviceSpeechEnvelope(sampleRate = 8000, channels = 2)
        assertEquals(null, audio.at(1, 1))
        val buffer = ByteArray(3 * 256 * 4)
        for (frame in 256 until 512) {
            buffer[frame * 4 + 1] = if (frame % 2 == 0) 48 else -48
        }
        audio.accept(buffer.copyOfRange(0, 713))
        audio.accept(buffer.copyOfRange(713, buffer.size))
        assertEquals(0f, audio.at(100, 2)!!.level, 0f)
        assertTrue(audio.at(300, 3)!!.level > .5f)
        assertEquals(0f, audio.at(700, 4)!!.level, 0f)
        assertEquals(0f, audio.at(900, 5)!!.level, 0f)
    }

    @Test
    fun androidWordMarksAnchorMotionAndLeavePausesQuiet() {
        val timing = TtsMouthTiming("hallo  du")
        timing.word(1, 2, 650L)
        assertTrue(timing.at(650L, 1).level > .5f)
        assertEquals(0f, timing.at(800L, 2).level, 0f)
        timing.word(8, 9, 900L)
        assertTrue(timing.at(900L, 3).brightness < .25f)
        timing.word(90, 100, 1000L)
        assertEquals(0f, timing.at(1100L, 4).level, 0f)
    }

    @Test
    fun clipClockFallbackFollowsPlaybackDurationAndClosesAtTheEnd() {
        val timing = TtsMouthTiming("a u")
        assertTrue(!timing.at(50, 1, 900).measured)
        assertTrue(timing.at(50, 1, 900).level > .5f)
        assertEquals(0f, timing.at(380, 2, 900).level, 0f)
        assertTrue(timing.at(650, 3, 900).brightness < .25f)
        assertEquals(0f, timing.at(900, 4, 900).level, 0f)
    }

    @Test
    fun unconfiguredCloudVoiceUsesTheActualDeviceEventsAndCutsStaleMotion() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val events = mutableListOf<(SpeechMotionFrame) -> Unit>()
        val device = object : TtsEngine {
            override val ready = true
            override val provider = "test"
            override fun speak(text: String, onDone: (Boolean) -> Unit) = error("Expected tracked speech")
            override fun speakTracked(text: String, voice: String?, onMotion: (SpeechMotionFrame) -> Unit, onDone: (Boolean) -> Unit) {
                events += onMotion
            }
            override fun stop() = Unit
            override fun release() = Unit
        }
        val clips = object : AudioClipPlayer {
            override fun play(clip: ByteArray, onDone: (Boolean) -> Unit) = error("No cloud clip expected")
            override fun stop() = Unit
        }
        val engine = SwitchingTtsEngine({ TtsSettings(provider = TtsProvider.OPENAI) }, device, CloudSpeech(), clips, scope)
        try {
            val readings = mutableListOf<String>()
            val sample = SpeechMotionFrame(0, 1, .6f)
            engine.speakTracked("first", null, { readings += "first" }) {}
            assertTrue(readings.isEmpty())
            events[0](sample)
            engine.speakTracked("second", null, { readings += "second" }) {}
            events[0](sample)
            events[1](sample)
            engine.stop()
            events[1](sample)
            assertEquals(listOf("first", "second"), readings)
        } finally {
            engine.release()
            scope.cancel()
        }
    }
}
