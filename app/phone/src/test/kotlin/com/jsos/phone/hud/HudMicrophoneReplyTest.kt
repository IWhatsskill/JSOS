package com.jsos.phone.hud

import com.jsos.core.protocol.HudMicrophoneRead
import org.junit.Assert.*
import org.junit.Test

class HudMicrophoneReplyTest {
    @Test fun returnsMeasuredEnergyOnlyForTheCurrentFreshSample() {
        val read = HudMicrophoneRead("core", "hud", 8, 12345L)
        val sample = MeterReading(8, .734f, 900L)
        assertEquals(73, read.latestLevel(8, sample, 1000).percent)
        assertEquals(0, read.latestLevel(8, sample.copy(level = 0f), 900).percent)
        assertEquals(0, read.latestLevel(8, sample.copy(level = Float.NaN), 900).percent)
        assertEquals(0, read.latestLevel(9, sample, 900).percent)
        assertEquals(0, read.latestLevel(null, sample, 900).percent)
        assertEquals(0, read.latestLevel(8, sample, 1100).percent)
        assertEquals(0, read.latestLevel(8, sample, 899).percent)
        assertEquals(0, read.latestLevel(8, null, 900).percent)
    }
}
