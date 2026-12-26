package com.jsos.phone.core

/** Main-thread callbacks kept only while a ring tap can still be in transit. */
internal class ReplacedNotices<T> {
    private data class Entry<T>(val value: T, val until: Long)
    private val entries = linkedMapOf<String, Entry<T>>()

    fun retain(id: String, value: T, expiresAt: Long, now: Long) {
        entries.entries.removeAll { it.value.until <= now }
        if (expiresAt <= now) return
        entries[id] = Entry(value, minOf(expiresAt, now + 1_200L))
        if (entries.size > 32) entries.remove(entries.keys.first())
    }

    fun take(id: String, now: Long): T? = entries.remove(id)?.takeIf { now < it.until }?.value

    fun clear() = entries.clear()
}
