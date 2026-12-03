package com.jsos.glasses.ring

import com.jsos.core.protocol.HudRingMeasure
import com.jsos.core.protocol.HudRingResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RingMeasureBridgeTest {
    private val request = HudRingMeasure("test-1", "core", "hud", "spo2")

    @Test fun duplicateStartForeignSessionAndLateIpcAreDiscarded() = runTest {
        val delivered = mutableListOf<HudRingMeasure>()
        val sent = mutableListOf<HudRingResult>()
        val bridge = RingMeasureBridge(this, delivered::add, sent::add)
        bridge.bind("core", "hud")
        bridge.accept(1, request.copy(peer = "old"))
        bridge.accept(2, request)
        bridge.accept(2, request)
        bridge.accept(3, request)
        bridge.report(request.copy(owner = "old").result(RingReading("ok", 99, 123)))
        bridge.report(request.result(RingReading("progress")))
        bridge.report(request.result(RingReading("progress")))
        assertEquals(listOf("progress"), sent.map { it.status })
        bridge.bind("other", "hud2")
        bridge.report(request.result(RingReading("ok", 99, 123)))
        assertEquals(listOf(request, request.copy(stop = true)), delivered)
        assertEquals(listOf("progress"), sent.map { it.status })
    }

    @Test fun missingRingProcessTimesOutAndScansNothing() = runTest {
        val delivered = mutableListOf<HudRingMeasure>()
        val sent = mutableListOf<HudRingResult>()
        val bridge = RingMeasureBridge(this, delivered::add, sent::add)
        bridge.bind("core", "hud")
        bridge.accept(3, request)
        advanceTimeBy(5_000); runCurrent()
        assertEquals(listOf(request, request.copy(stop = true)), delivered)
        assertEquals("unavailable", sent.single().status)
        assertNull(sent.single().value)
        bridge.report(request.result(RingReading("ok", 99, 123)))
        assertEquals(1, sent.size)
    }

    @Test fun stoppedRequestDoesNotClearANewerOne() = runTest {
        val delivered = mutableListOf<HudRingMeasure>()
        val sent = mutableListOf<HudRingResult>()
        val bridge = RingMeasureBridge(this, delivered::add, sent::add)
        val second = request.copy(requestId = "test-2", metric = "ring_pulse")
        bridge.bind("core", "hud")
        bridge.accept(9, request)
        bridge.accept(10, request.copy(stop = true))
        bridge.accept(11, second)
        bridge.accept(12, request.copy(stop = true))
        bridge.report(request.result(RingReading("ok", 98, 123)))
        bridge.report(second.result(RingReading("ok", 65, 123)))
        assertEquals(listOf(request, request.copy(stop = true), second), delivered)
        assertEquals(listOf(second.result(RingReading("ok", 65, 123))), sent)
    }
}
