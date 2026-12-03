package com.jsos.core.protocol

/**
 * Remembers which of our envelopes still wait for the peer's [LinkTypes.ACK]. The link layer
 * decides what to do with overdue ones (resend, or mark the link as degraded); this class only
 * keeps the books, so it is testable without time passing for real.
 */
class AckTracker(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val outstanding = LinkedHashMap<Long, Long>()

    val outstandingCount: Int get() = outstanding.size

    fun expect(seq: Long) {
        outstanding[seq] = clock()
    }

    /** True when the sequence was outstanding. */
    fun acknowledge(seq: Long): Boolean = outstanding.remove(seq) != null

    /** Sequence numbers that waited longer than [timeoutMs]; they stay outstanding. */
    fun overdue(timeoutMs: Long): List<Long> {
        val now = clock()
        return outstanding.filterValues { now - it > timeoutMs }.keys.toList()
    }

    fun forget(seq: Long) {
        outstanding.remove(seq)
    }

    fun clear() = outstanding.clear()
}
