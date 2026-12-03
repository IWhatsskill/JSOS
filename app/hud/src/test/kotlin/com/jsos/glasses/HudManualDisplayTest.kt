package com.jsos.glasses

import org.junit.Assert.*
import org.junit.Test

class HudManualDisplayTest {
    @Test fun remoteControlReturnsObservedModeForRepeatedAndDisallowedRequests() {
        assertEquals(false, manualDisplayReport(false, true, allowed = false, reportCurrent = true))
        assertEquals(true, manualDisplayReport(false, true, allowed = true, reportCurrent = true))
        assertEquals(true, manualDisplayReport(true, true, allowed = true, reportCurrent = true))
        assertEquals(false, manualDisplayReport(true, false, allowed = true, reportCurrent = true))
        assertNull(manualDisplayReport(false, false, allowed = true, reportCurrent = false))
    }
}
