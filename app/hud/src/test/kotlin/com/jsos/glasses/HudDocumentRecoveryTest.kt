package com.jsos.glasses

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HudDocumentRecoveryTest {
    @Test fun droppedRequestAndDroppedFirstAnswerAreRetriedWithoutAnotherPatch() = runTest {
        var requests = 0
        val gate = HudDocumentRecovery(backgroundScope) { requests++ }
        gate.setVisible(true)
        gate.onPeer("first")
        runCurrent()
        assertEquals(1, requests)
        repeat(5) { gate.requestWhole(minRevision = 17) }
        assertFalse(gate.canAccept("first", 16))
        assertTrue(gate.canAccept("first", 17))
        advanceTimeBy(1_000); runCurrent()
        assertEquals(2, requests)
        advanceTimeBy(2_000); runCurrent()
        assertEquals(3, requests)
        gate.receivedWhole("old")
        assertTrue(gate.waiting)
        gate.receivedWhole("first")
        advanceTimeBy(9_000)
        assertFalse(gate.waiting)
        assertEquals(3, requests)
    }

    @Test fun retriesStopWhileHiddenAndNeverCompleteForOldPeer() = runTest {
        var requests = 0
        val gate = HudDocumentRecovery(backgroundScope) { requests++ }
        gate.onPeer("one")
        runCurrent()
        assertEquals(0, requests)
        gate.setVisible(true)
        runCurrent()
        gate.onPeer(null)
        advanceTimeBy(5_000)
        assertEquals(1, requests)
        gate.onPeer("two")
        runCurrent()
        gate.receivedWhole("one")
        gate.setVisible(false)
        advanceTimeBy(10_000)
        assertEquals(2, requests)
        gate.setVisible(true)
        runCurrent()
        assertTrue(gate.waiting)
        assertEquals(3, requests)
    }
}
