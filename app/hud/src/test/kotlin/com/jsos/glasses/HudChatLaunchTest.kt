package com.jsos.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HudChatLaunchTest {
    @Test
    fun onlyARequestedOpenSendsAnInput() {
        val launch = HudChatLaunch()
        launch.onLink("core", "hud")
        assertNull(launch.prepareInput(12))
        launch.request()
        assertEquals(13L, launch.prepareInput(12))
        assertNull(launch.prepareInput(12))
        assertEquals(13L, launch.input)
        assertFalse(launch.confirm(12))
        assertTrue(launch.confirm(13))
        assertFalse(launch.pending)
    }

    @Test
    fun brieflyLosingTheSameLinkKeepsTheOriginalRequestNumber() {
        val launch = HudChatLaunch()
        launch.request()
        assertNull(launch.prepareInput(6))
        launch.onLink("core", "hud")
        assertEquals(7L, launch.prepareInput(6))
        launch.onLink(null, "hud")
        launch.onLink("core", "hud")
        assertEquals(7L, launch.input)
    }

    @Test
    fun aNewLinkReseedsOnlyAnUnfinishedLaunch() {
        val launch = HudChatLaunch()
        launch.request()
        launch.onLink("core", "hud")
        assertEquals(5L, launch.prepareInput(4))
        launch.onLink("anotherCore", "hud")
        assertNull(launch.input)
        assertEquals(2L, launch.prepareInput(1))
        assertTrue(launch.confirm(2))
        launch.onLink("anotherCore", "newHudSession")
        assertNull(launch.prepareInput(0))
    }
}
