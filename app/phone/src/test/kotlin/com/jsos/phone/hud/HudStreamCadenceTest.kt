package com.jsos.phone.hud

import org.junit.Assert.assertEquals
import org.junit.Test

class HudStreamCadenceTest {
    @Test
    fun frequentSnapshotsDoNotKeepPushingBackTheNextPublication() {
        var now = 100L
        val cadence = HudStreamCadence(intervalMs = 150L, nowMs = { now })
        assertEquals(0L, cadence.delayFor(streaming = true, flush = true))
        cadence.published()
        now = 130
        assertEquals(120L, cadence.delayFor(streaming = true, flush = false))
        now = 210
        assertEquals(40L, cadence.delayFor(streaming = true, flush = false))
        now = 250
        assertEquals(0L, cadence.delayFor(streaming = true, flush = false))
        cadence.published()
        now = 279
        assertEquals(121L, cadence.delayFor(streaming = true, flush = false))
        assertEquals(0L, cadence.delayFor(streaming = false, flush = true))
    }

    @Test
    fun anUnrelatedNonStreamingSnapshotKeepsTheOriginalDebounce() {
        val cadence = HudStreamCadence(intervalMs = 150L, nowMs = { 10L })
        assertEquals(150L, cadence.delayFor(streaming = false, flush = false))
    }
}
