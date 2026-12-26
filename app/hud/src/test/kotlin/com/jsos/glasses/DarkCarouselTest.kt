package com.jsos.glasses

import com.jsos.core.protocol.DarkAction
import com.jsos.core.protocol.DarkControls
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DarkCarouselTest {
    @Test fun micPointFollowsCaptureInsteadOfTheConversationFlag() {
        val state = DarkControls("pair", "peer", true, false, false, false, false)
        assertFalse(darkMicrophoneVisible(null))
        assertTrue(darkMicrophoneVisible(state.copy(mic = true)))
        assertFalse(darkMicrophoneVisible(state))
        assertFalse(darkMicrophoneVisible(state.copy(listening = false)))
    }

    @Test fun inputAndTimeout() = runTest {
        val menu = DarkCarousel(this) { testScheduler.currentTime }
        val state = DarkControls("a", "b", false, false, false, false, true)
        var lights = 0
        assertNull(menu.tap(state) { lights++ })
        menu.swipe(false)
        assertEquals(0, lights)
        assertEquals(DarkAction.LIGHT, menu.focus)
        menu.swipe(true)
        val command = requireNotNull(menu.tap(state) { lights++ })
        assertEquals(DarkAction.LISTEN, command.action)
        assertFalse(state.copy(token = "new").permits(command))
        menu.swipe(false)
        menu.swipe(false)
        assertEquals(DarkAction.QUIET, menu.focus)
        assertNull(menu.tap(null) { lights++ })
        menu.swipe(true)
        testScheduler.advanceTimeBy(5_001)
        assertNull(menu.focus)
        assertNull(menu.tap(state) { lights++ })
        assertEquals(0, lights)
        menu.swipe(true)
        menu.tap(null) { lights++ }
        assertEquals(1, lights)
    }
}
