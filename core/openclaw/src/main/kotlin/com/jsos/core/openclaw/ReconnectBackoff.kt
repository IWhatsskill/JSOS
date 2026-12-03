package com.jsos.core.openclaw

import kotlin.random.Random

/**
 * Delays between reconnect attempts: 1, 2, 4, 8 s ... capped, each with up to 20 % jitter so
 * many phones do not hammer one gateway in step. JSOS 2.x used a flat 3 s; Nexus learnt the
 * hard way that an unjittered fixed delay is the wrong shape.
 */
class ReconnectBackoff(
    private val baseMs: Long = 1_000,
    private val maxMs: Long = 15_000,
    private val random: Random = Random.Default,
) {
    private var attempt = 0

    /** Retries since the last success. */
    val attempts: Int get() = attempt

    fun nextDelayMs(): Long {
        val raw = (baseMs shl attempt.coerceAtMost(10)).coerceAtMost(maxMs)
        attempt++
        val jitter = (raw * 0.2 * random.nextDouble()).toLong()
        return raw + jitter
    }

    fun reset() {
        attempt = 0
    }
}
