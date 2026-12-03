package com.jsos.core.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AckTrackerTest {
    private var now = 0L
    private val tracker = AckTracker(clock = { now })

    @Test
    fun `acknowledged sequences leave the books, unknown ones are reported`() {
        tracker.expect(1)
        tracker.expect(2)

        assertTrue(tracker.acknowledge(1))
        assertFalse(tracker.acknowledge(7))
        assertEquals(1, tracker.outstandingCount)
    }

    @Test
    fun `overdue lists what waited too long and keeps it outstanding`() {
        tracker.expect(1)
        now = 500
        tracker.expect(2)
        now = 1_400

        assertEquals(listOf(1L), tracker.overdue(timeoutMs = 1_000))
        assertEquals(2, tracker.outstandingCount)
        tracker.forget(1)
        assertEquals(1, tracker.outstandingCount)
        tracker.clear()
        assertEquals(0, tracker.outstandingCount)
    }
}
