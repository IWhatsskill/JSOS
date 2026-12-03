package com.jsos.watch

import org.junit.Assert.*
import org.junit.Test

class WatchSendReceiptTest {
    @Test fun failedRetryAfterLostAckRetainsItsIdAcrossOtherResponses() {
        var flag = false
        val tracked = WatchSendReceipt(false) { flag = it; true }
        val first = requireNotNull(tracked.dispatch("chat","words") { true })
        assertTrue(flag)
        assertNull(tracked.acknowledge("output-action"))
        assertNull(tracked.dispatch("chat","words") { assertEquals(first.id,it.id); false })
        assertTrue(flag)
        assertEquals(first,tracked.dispatch("chat","words") { true })
        assertNull(tracked.dispatch("chat","new words") { true })
        assertEquals(first,tracked.acknowledge(first.id))
        assertFalse(flag)
    }

    @Test fun changedPeerOrRestartCannotReplayUntilReviewed() {
        var disk = false
        val tracker = WatchSendReceipt(false) { disk = it; true }
        tracker.dispatch("one","words") { true }
        tracker.interrupt()
        assertTrue(tracker.reviewRequired)
        assertNull(tracker.dispatch("two","words") { fail(); true })
        val restored = WatchSendReceipt(disk) { disk = it; true }
        assertTrue(restored.reviewRequired)
        assertNull(restored.dispatch("one","words") { fail(); true })
        restored.clear()
        assertFalse(disk)
        assertNotNull(restored.dispatch("one","words") { true })
    }
}
