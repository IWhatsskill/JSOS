package com.jsos.design.phone.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatContextStateTest {
    @Test
    fun percentageUsesOnlyFreshBoundSessionCapacity() {
        val live = ChatContextState(modelWindow = 100000L, sessionWindow = 2000L, usedTokens = 500L, fresh = true)
        assertEquals(25, live.usedPercent(true))
        assertEquals(0, live.copy(usedTokens = 0L).usedPercent(true))
        assertNull(live.copy(sessionWindow = null).usedPercent(true))
        assertNull(live.copy(usedTokens = 2001L).usedPercent(true))
        assertNull(live.copy(fresh = false).usedPercent(true))
        assertNull(live.copy(fresh = null).usedPercent(true))
        assertNull(live.usedPercent(false))
    }
}
