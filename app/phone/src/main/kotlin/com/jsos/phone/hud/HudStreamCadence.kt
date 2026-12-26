package com.jsos.phone.hud

/** Bounds wait time during a stream even when new snapshots keep arriving. */
internal class HudStreamCadence(
    private val intervalMs: Long,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private var nextPublishAt: Long? = null

    fun delayFor(streaming: Boolean, flush: Boolean): Long {
        if (!streaming) {
            nextPublishAt = null
            return if (flush) 0L else intervalMs
        }
        val now = nowMs()
        if (flush) {
            nextPublishAt = now + intervalMs
            return 0L
        }
        val deadline = nextPublishAt ?: (now + intervalMs).also { nextPublishAt = it }
        return (deadline - now).coerceIn(0L, intervalMs)
    }

    fun published() {
        if (nextPublishAt != null) nextPublishAt = nowMs() + intervalMs
    }
}
