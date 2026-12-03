package com.jsos.glasses

import org.junit.Assert.assertEquals
import org.junit.Test

class HudBrightnessTest {
    @Test
    fun relativeStepsUseTheCurrentLevelAndStayWithinRokidBounds() {
        assertEquals(1, HudBrightness.nextLevel(1, -1))
        assertEquals(2, HudBrightness.nextLevel(17, 1))
        assertEquals(7, HudBrightness.nextLevel(136, -1))
        assertEquals(15, HudBrightness.nextLevel(255, 1))
    }
}
