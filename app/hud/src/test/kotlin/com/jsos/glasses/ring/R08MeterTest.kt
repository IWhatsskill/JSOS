package com.jsos.glasses.ring

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class R08MeterTest {
    private class Fixture(scope: CoroutineScope) {
        val packets = mutableListOf<ByteArray>()
        val readings = mutableListOf<RingReading>()
        var canSubscribe = true
        var sendOk = true
        val meter = R08Meter(scope, { valid, ready -> if (valid()) ready(canSubscribe) },
            { bytes, valid, sent, failed ->
                if (valid()) {
                    packets += bytes
                    if (sendOk) sent() else failed()
                }
            }, clock = { 12345L })
        fun begin(metric: RingMetric, id: String = "probe") = meter.start(id, metric, readings::add)
        fun response(op: Int, metric: RingMetric, a: Int, b: Int): ByteArray =
            ByteArray(16).apply {
                this[0] = op.toByte()
                this[1] = metric.type.toByte()
                this[2] = a.toByte()
                this[3] = b.toByte()
                this[15] = (op + metric.type + a + b).toByte()
            }
    }

    @Test fun oxygenAcceptsMatchingFreshFinalOnly() = runTest {
        val f = Fixture(this)
        f.begin(RingMetric.OXYGEN)
        assertArrayEquals(f.response(0x69, RingMetric.OXYGEN, 0x25, 0), f.packets.single())
        f.meter.received(f.response(0x69, RingMetric.OXYGEN, 0, 0))
        f.meter.received(f.response(0x69, RingMetric.PULSE, 0, 66))
        f.meter.received(f.response(0x69, RingMetric.OXYGEN, 0, 95).apply { this[15]++ })
        f.meter.received(f.response(0x6a, RingMetric.OXYGEN, 98, 0))
        assertEquals(listOf(RingReading("progress")), f.readings)
        advanceTimeBy(25_000); runCurrent()
        assertArrayEquals(f.response(0x6a, RingMetric.OXYGEN, 0, 0), f.packets.last())
        f.meter.received(f.response(0x6a, RingMetric.OXYGEN, 98, 0))
        f.meter.received(f.response(0x6a, RingMetric.OXYGEN, 98, 0))
        assertEquals(listOf(RingReading("progress"), RingReading("ok", 98, 12345)), f.readings)
    }

    @Test fun pulseProgressWithoutEndValueTimesOutAfterTwoFinalRequests() = runTest {
        val f = Fixture(this)
        f.begin(RingMetric.PULSE)
        f.meter.received(f.response(0x69, RingMetric.PULSE, 0, 0))
        advanceTimeBy(31_250); runCurrent()
        assertEquals(listOf(0x69, 0x6a, 0x6a), f.packets.map { it[0].toInt() })
        assertEquals(listOf(RingReading("progress"), RingReading("timeout")), f.readings)
        f.meter.received(f.response(0x6a, RingMetric.PULSE, 78, 0))
        assertEquals("timeout", f.readings.last().status)
    }

    @Test fun earlyPulseSuccessIsDeliveredOnceAndRequiresNoHistory() = runTest {
        val f = Fixture(this)
        f.begin(RingMetric.PULSE)
        f.meter.received(f.response(0x69, RingMetric.PULSE, 0, 74))
        f.meter.received(f.response(0x69, RingMetric.PULSE, 0, 75))
        f.meter.received(f.response(0x6a, RingMetric.PULSE, 76, 0))
        assertArrayEquals(f.response(0x6a, RingMetric.PULSE, 74, 0), f.packets.last())
        assertEquals(listOf(RingReading("progress"), RingReading("ok", 74, 12345)), f.readings)
    }

    @Test fun stopAndDisconnectDiscardLateSamples() = runTest {
        val f = Fixture(this)
        f.begin(RingMetric.PULSE)
        f.meter.stop("different")
        assertEquals(1, f.packets.size)
        f.meter.stop("probe")
        f.begin(RingMetric.OXYGEN, "second")
        assertEquals("busy", f.readings.last().status)
        f.meter.received(f.response(0x69, RingMetric.PULSE, 0, 75))
        f.meter.received(f.response(0x6a, RingMetric.PULSE, 75, 0))
        f.begin(RingMetric.OXYGEN, "second")
        f.meter.disconnected()
        f.meter.received(f.response(0x69, RingMetric.OXYGEN, 0, 98))
        assertEquals(listOf("progress","busy","progress","unavailable"), f.readings.map { it.status })
        assertTrue(f.readings.all { it.value == null })
    }

    @Test fun permissionTransportAndContactErrorsAreNotMeasurements() = runTest {
        val f = Fixture(this)
        f.canSubscribe = false
        f.begin(RingMetric.OXYGEN)
        assertTrue(f.packets.isEmpty())
        f.canSubscribe = true
        f.sendOk = false
        f.begin(RingMetric.PULSE)
        f.sendOk = true
        f.begin(RingMetric.OXYGEN)
        f.meter.received(f.response(0x69, RingMetric.OXYGEN, 1, 0))
        assertEquals(listOf("progress","unavailable","progress","error","progress","not_worn"), f.readings.map { it.status })
        assertTrue(f.readings.all { it.value == null })
        f.meter.disconnected()
    }

    @Test fun sensorFallbackReusesExistingConnectionOrOpensExactlyOneKnownBond() {
        var finds = 0
        val opened = mutableListOf<String>()
        val find = { finds++; "existing" }
        val connect = { value: String -> opened += value; true }
        assertTrue(useBondedMeasurementConnection(true, true, find, connect))
        assertFalse(useBondedMeasurementConnection(false, false, find, connect))
        assertEquals(0, finds)
        assertFalse(useBondedMeasurementConnection<String>(false, true, { null }, connect))
        assertTrue(opened.isEmpty())
        assertTrue(useBondedMeasurementConnection(false, true, find, connect))
        assertEquals(1, finds)
        assertEquals(listOf("existing"), opened)
    }

    @Test fun aConnectingFallbackWaitsForItsNotificationsBeforeStarting() = runTest {
        lateinit var done: (Boolean) -> Unit
        var sent = 0
        val readings = mutableListOf<RingReading>()
        val meter = R08Meter(this, { _, callback -> done = callback }, { _, valid, dispatch, _ ->
            if (valid()) { sent++; dispatch() }
        })
        meter.start("bonded", RingMetric.OXYGEN, readings::add)
        advanceTimeBy(6_000); runCurrent()
        assertEquals(0, sent)
        done(true)
        assertEquals(1, sent)
        assertEquals(listOf(RingReading("progress")), readings)
        meter.disconnected()
    }

    @Test fun cancellingWhileSubscribingDoesNotStartLater() = runTest {
        lateinit var done: (Boolean) -> Unit
        var submitted = false
        val readings = mutableListOf<RingReading>()
        val meter = R08Meter(this, { _, callback -> done = callback }, { _, _, _, _ -> submitted = true })
        meter.start("wait", RingMetric.OXYGEN, readings::add)
        meter.stop("wait")
        done(true)
        assertFalse(submitted)
        assertEquals(listOf(RingReading("progress")), readings)
    }
}
