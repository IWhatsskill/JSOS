package com.jsos.phone.hud

import com.jsos.phone.core.ReplacedNotices
import org.junit.Assert.*
import org.junit.Test

class ReplacedNoticesTest {
    @Test fun firstGestureStaysBoundAndCannotReplay() {
        val notices = ReplacedNotices<String>()
        notices.retain("a", "original", 5000, 100)
        notices.retain("b", "replacement", 5100, 200)
        assertEquals("original", notices.take("a", 500))
        assertNull(notices.take("a", 501))
        assertNull(notices.take("missing", 502))
        assertEquals("replacement", notices.take("b", 503))
    }

    @Test fun expiryGraceAndClearFailClosed() {
        val notices = ReplacedNotices<String>()
        notices.retain("a", "original", 220, 100)
        notices.retain("b", "replacement", 5000, 200)
        assertNull(notices.take("a", 220))
        assertNull(notices.take("b", 1400))
        notices.retain("c", "third", 5000, 1500)
        notices.clear()
        assertNull(notices.take("c", 1600))
    }
}
