package com.jsos.glasses

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HudNavigationIdleTest {
    @Test
    fun unchangedRouteDocumentsDoNotResetIdleAndTheFirstInputRevealsTheHud() = runTest {
        val states = mutableListOf<Boolean>()
        val idle = HudNavigationIdle(backgroundScope, timeoutMs = { 10_000L }, present = { states.add(it) })
        idle.setEligible(true)
        advanceTimeBy(9_000)
        idle.setEligible(true)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf(true), states)
        assertTrue(idle.onInput())
        assertFalse(idle.onInput())
        assertEquals(listOf(true, false), states)
        idle.setEligible(false)
        advanceTimeBy(11_000)
        assertEquals(listOf(true, false), states)
    }

    @Test
    fun routeEndAndPromptsRestoreTheFullHudWithoutAStaleTimer() = runTest {
        val states = mutableListOf<Boolean>()
        val idle = HudNavigationIdle(backgroundScope, timeoutMs = { 10L }, present = { states.add(it) })
        idle.setEligible(true)
        advanceTimeBy(10)
        runCurrent()
        idle.setEligible(false)
        advanceTimeBy(20)
        assertEquals(listOf(true, false), states)
    }
}
