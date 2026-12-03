package com.jsos.phone.hud

import com.jsos.phone.core.AttachmentOwner
import com.jsos.phone.voice.SpeechMicLevel
import org.junit.Assert.*
import org.junit.Test

class DictationMeterTest {
    @Test fun realSamplesAreBoundedTimedAndScopedAcrossReplacements() {
        var time = 100L
        val meter = DictationMeter { time }
        val a = AttachmentOwner("A", "chat")
        val b = AttachmentOwner("B", "chat")
        val first = meter.begin(a, "hud")
        assertNull(meter.reading.value)
        meter.accept(first, 0f)
        assertEquals(MeterReading(first.id, 0f, 100), meter.reading.value)
        time = 120
        meter.accept(first, 0.9f)
        assertEquals(0f, meter.reading.value?.level)
        time = 180
        meter.accept(first, 0.2f)
        assertEquals(MeterReading(first.id, 0.9f, 180), meter.reading.value)
        val second = meter.begin(b, "phone")
        assertNull(meter.reading.value)
        meter.accept(first, 1f)
        meter.end(first)
        meter.accept(second, Float.NaN)
        assertNull(meter.reading.value)
        assertSame(second, meter.activeTurn.value)
        meter.accept(second, 2f)
        assertEquals(1f, meter.reading.value?.level)
        meter.invalidateUnless(a)
        meter.accept(second, 1f)
        assertNull(meter.activeTurn.value)
        assertNull(meter.reading.value)
    }

    @Test fun recognizerRmsAndSignedPcmHaveDistinctDisplayScales() {
        assertNull(SpeechMicLevel.android(Float.NaN))
        assertEquals(0f, SpeechMicLevel.android(-2f))
        assertEquals(0.5f, SpeechMicLevel.android(6f))
        assertEquals(1f, SpeechMicLevel.android(18f))
        assertEquals(0f, SpeechMicLevel.pcm16(0.0), 0f)
        assertTrue(SpeechMicLevel.pcm16(200.0) < SpeechMicLevel.pcm16(1_000.0))
        assertEquals(1f, SpeechMicLevel.pcm16(32767.0), 0f)
    }
}
