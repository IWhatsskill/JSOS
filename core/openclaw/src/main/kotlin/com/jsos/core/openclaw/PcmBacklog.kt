package com.jsos.core.openclaw

/**
 * Budget queued mono PCM16 by playback time, independent of packet size.
 * The player owns the lock and the playback generation. No PCM is copied or preallocated.
 */
class PcmBacklog {
    @Volatile private var queuedUs = 0L
    val hasAudio: Boolean get() = queuedUs > 0L

    private fun duration(bytes: Int, rate: Int): Long =
        (bytes * 500_000L + rate - 1L) / rate

    fun offer(bytes: Int, rate: Int, enqueue: () -> Boolean): Boolean {
        if (bytes < 2 || rate <= 0) return false
        val us = duration(bytes, rate)
        if (queuedUs + us > MAX_US || !enqueue()) return false
        queuedUs += us
        return true
    }

    fun consumed(bytes: Int, rate: Int) {
        queuedUs = (queuedUs - duration(bytes, rate)).coerceAtLeast(0L)
    }

    fun clear() {
        queuedUs = 0L
    }

    companion object {
        // 120 seconds of 10 ms packets, with a second bound for tiny chunks.
        const val MAX_PACKETS = 12_000
        private const val MAX_US = 120_000_000L
    }
}
