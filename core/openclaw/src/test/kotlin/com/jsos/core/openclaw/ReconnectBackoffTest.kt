package com.jsos.core.openclaw

import org.junit.jupiter.api.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReconnectBackoffTest {
    @Test
    fun `doubles up to the cap and jitters at most twenty percent`() {
        val backoff = ReconnectBackoff(baseMs = 1_000, maxMs = 15_000, random = Random(42))
        val delays = List(6) { backoff.nextDelayMs() }
        val bases = listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 15_000L)

        delays.zip(bases).forEach { (delay, base) ->
            assertTrue(delay >= base && delay <= base + base / 5, "delay $delay outside [$base, ${base + base / 5}]")
        }

        backoff.reset()
        val first = backoff.nextDelayMs()
        assertTrue(first in 1_000L..1_200L)
        assertEquals(6, delays.size)
    }
}
