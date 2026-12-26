package com.jsos.glasses

import com.jsos.core.protocol.HudCommandKinds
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

    @Test fun spokenDisplayCommandsBelongOnlyToTheCurrentConnection() {
        for (dark in listOf(true, false)) {
            val value = HudCommandKinds.voiceDisplayValue(dark, "core", "hud")
            assertEquals(dark, HudCommandKinds.voiceDisplayTarget(value, "core", "hud"))
            assertNull(HudCommandKinds.voiceDisplayTarget(value, "other", "hud"))
            assertNull(HudCommandKinds.voiceDisplayTarget(value, "core", "other"))
            assertNull(HudCommandKinds.voiceDisplayTarget(value, "coreh", "ud"))
            assertNull(HudCommandKinds.voiceDisplayTarget(value, "", ""))
            assertNull(HudCommandKinds.voiceDisplayTarget("on", "core", "hud"))
        }
    }
}
