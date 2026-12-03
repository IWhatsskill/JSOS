package com.jsos.glasses

import org.junit.Assert.*
import org.junit.Test

class HudPromptWakeTest {
    @Test fun plainUpdatesHistoryReplaysAndManualDarkNeverWakeTheDisplay() {
        val wake = HudPromptWake()
        repeat(4) { assertFalse(wake.accept("core", null, false)) }
        assertTrue(wake.accept("core", 7, false))
        assertFalse(wake.accept("core", 7, false))
        assertFalse(wake.accept("core", 8, true))
        assertFalse(wake.accept("core", 8, false))
        assertFalse(wake.accept("core", null, false))
        assertTrue(wake.accept("next-core", 9, false))
    }
}
