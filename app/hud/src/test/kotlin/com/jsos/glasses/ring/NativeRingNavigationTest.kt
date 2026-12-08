package com.jsos.glasses.ring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeRingNavigationTest {
    @Test
    fun `a pending tap cannot follow a window change within the same app`() {
        val input = NativeRingInput()
        val launcher = NativeRingWindow(10, "example.rokid")
        val settings = NativeRingWindow(11, launcher.packageName)
        input.notePage(launcher, "Launcher")
        input.notePage(settings, "Settings")
        input.updateWindow(launcher)
        input.beginSequence()
        assertTrue(input.mayDispatch(launcher))

        assertTrue(input.updateWindow(settings))
        assertEquals("Settings", input.activePage)
        assertFalse(input.mayDispatch(settings))
        input.updateWindow(launcher)
        assertFalse(input.mayDispatch(launcher))

        input.beginSequence()
        assertFalse(input.updateWindow(launcher))
        assertTrue(input.mayDispatch(launcher))
        input.updateWindow(null)
        assertFalse(input.mayDispatch(null))
    }

    @Test
    fun `changing direction preserves each queued step and ignores an old timeout`() {
        val swipes = NativeLauncherSwipes()
        swipes.enqueue(true)
        val first = requireNotNull(swipes.start())
        swipes.enqueue(true)
        swipes.enqueue(false)
        assertNull(swipes.start())

        assertTrue(first.forward)
        assertTrue(swipes.finish(first))
        val second = requireNotNull(swipes.start())
        assertTrue(second.forward)
        assertFalse(swipes.finish(first))
        assertNull(swipes.start())

        assertTrue(swipes.finish(second))
        val third = requireNotNull(swipes.start())
        assertFalse(third.forward)
        assertTrue(swipes.finish(third))
        assertFalse(swipes.hasPending)
    }

    @Test
    fun `leaving the launcher discards queued steps without giving an old callback control`() {
        val swipes = NativeLauncherSwipes()
        swipes.enqueue(true)
        val prior = requireNotNull(swipes.start())
        swipes.enqueue(false)
        swipes.clear()

        assertFalse(swipes.hasPending)
        swipes.enqueue(true)
        val current = requireNotNull(swipes.start())
        assertFalse(swipes.finish(prior))
        assertTrue(swipes.finish(current))
        assertNull(swipes.start())
    }

    @Test
    fun `slightly offset controls form stable rows in either traversal order`() {
        val bounds = mapOf(
            "top-right" to RingFocusBounds(30, 0, 20, 20),
            "top-left" to RingFocusBounds(20, 10, 20, 20),
            "bottom" to RingFocusBounds(10, 20, 20, 20),
        )
        val expected = listOf("top-left", "top-right", "bottom")
        assertEquals(expected, ringReadingOrder(bounds.keys.toList(), bounds::getValue))
        assertEquals(expected, ringReadingOrder(bounds.keys.toList().reversed(), bounds::getValue))
    }
}
