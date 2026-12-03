package com.jsos.watch

import org.junit.Assert.*
import org.junit.Test

class WatchDictationTicketTest {
    @Test fun delayedResultCannotConsumeNewDictationAndDuplicatesAreIgnored() {
        val routing = WatchDictationTicket()
        val target = "phone" to "session"
        val first = requireNotNull(routing.open(target))
        assertNull(routing.open(target))
        routing.clear()
        val second = requireNotNull(routing.open(target))
        assertNull(routing.consume(first,target))
        assertEquals(target,routing.consume(second,target))
        assertNull(routing.consume(second,target))
    }

    @Test fun relinkOrSessionChangeDropsSpokenWords() {
        val routing = WatchDictationTicket()
        val target = "phone" to "session"
        assertNull(routing.consume(requireNotNull(routing.open(target)), "other" to "session"))
        assertNull(routing.consume(requireNotNull(routing.open(target)), "phone" to "new"))
        assertNull(routing.consume(requireNotNull(routing.open(target)), null))
    }
}
