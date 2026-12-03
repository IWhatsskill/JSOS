package com.jsos.phone.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PhoneMeasurementsTest {
    private class Fixture(scope: TestScope) {
        var clock = 1_000_000L
        var available = true
        val sent = mutableListOf<Triple<String, String, Boolean>>()
        var speedClosed = false
        val meter = PhoneMeasurements(scope.backgroundScope, {
            flow {
                try { emit(PhoneMeasurementState("speed", "0 km/h", "Pixel · GPS", clock)); kotlinx.coroutines.awaitCancellation() }
                finally { speedClosed = true }
            }
        }, { PhoneMeasurementState("pressure", "120/80 mmHg", "Health Connect", clock - 10_000) },
            { id, start -> sent += Triple(id, "pulse", start); available },
            { id, metric, start -> sent += Triple(id, metric, start); available },
            { clock })
    }

    @Test fun previousSourceIsStoppedAndLateOrCrossSourceRepliesAreIgnored() = runTest {
        val f = Fixture(this)
        f.meter.select("spo2"); runCurrent()
        val r1 = f.sent.single().first
        f.meter.ringResult("spo2", r1, null, 0, "progress")
        assertNull(f.meter.state.value.observedAtMs)
        f.meter.select("pulse"); runCurrent()
        assertTrue(f.sent.contains(Triple(r1, "spo2", false)))
        val r2 = f.sent.last().first
        f.meter.ringResult("spo2", r1, 96, f.clock, "ok")
        f.meter.ringResult("ring_pulse", r2, 80, f.clock, "ok")
        assertEquals("–", f.meter.state.value.value)
        f.meter.watchPulse(r2, 260, f.clock, "ok")
        assertEquals("260 bpm", f.meter.state.value.value)
        assertEquals(f.clock, f.meter.state.value.observedAtMs)
        f.meter.watchPulse(r2, 88, f.clock, "ok")
        assertEquals("260 bpm", f.meter.state.value.value)
        f.meter.select(null); runCurrent()
        assertEquals(PhoneMeasurementState(), f.meter.state.value)
    }

    @Test fun aNewManualRequestRejectsAnOldOrImpossibleValueAndTimesOut() = runTest {
        val f = Fixture(this)
        f.meter.select("spo2"); runCurrent()
        f.meter.ringResult("spo2", f.sent.last().first, 101, f.clock, "ok")
        assertNull(f.meter.state.value.observedAtMs)
        f.meter.select("spo2"); runCurrent()
        f.meter.ringResult("spo2", f.sent.last().first, 98, f.clock - 120_000L, "ok")
        assertNull(f.meter.state.value.observedAtMs)
        f.meter.select("ring_pulse"); runCurrent()
        val id = f.sent.last().first
        advanceTimeBy(48_001L); runCurrent()
        assertEquals("R08 · Kein Endwert", f.meter.state.value.detail)
        assertTrue(f.sent.contains(Triple(id, "ring_pulse", false)))
        f.meter.ringResult("ring_pulse", id, 80, f.clock, "ok")
        assertNull(f.meter.state.value.observedAtMs)
        f.available = false
        f.meter.select("pulse"); runCurrent()
        assertEquals("Watch · Nicht verbunden", f.meter.state.value.detail)
    }

    @Test fun switchingToLastBloodPressureEndsGpsAndPreservesOriginalRecordTime() = runTest {
        val f = Fixture(this)
        f.meter.select("speed"); runCurrent()
        assertEquals("0 km/h", f.meter.state.value.value)
        f.meter.select("pressure"); runCurrent()
        assertTrue(f.speedClosed)
        assertEquals(f.clock - 10_000, f.meter.state.value.observedAtMs)
        f.meter.select(null); runCurrent()
        assertEquals(PhoneMeasurementState(), f.meter.state.value)
    }
}
