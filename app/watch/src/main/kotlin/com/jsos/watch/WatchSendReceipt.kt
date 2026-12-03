package com.jsos.watch

import com.jsos.core.protocol.WatchAction
import com.jsos.core.protocol.WatchWire
import java.util.UUID

/** One id per unconfirmed draft. Only an in-flight flag survives process death, never speech or session data. */
internal class WatchSendReceipt(
    previouslyInterrupted: Boolean,
    private val marker: (Boolean) -> Boolean,
) {
    var reviewRequired = previouslyInterrupted
        private set
    private var sent: WatchAction? = null

    fun dispatch(context: String, text: String, write: (WatchAction) -> Boolean): WatchAction? {
        if (reviewRequired) return null
        val old = sent
        if (old != null && (old.context != context || old.value != text)) return null
        val action = old ?: WatchAction(UUID.randomUUID().toString(),context,WatchWire.SEND,text)
        // The small non-content flag must reach disk before a possibly successful carrier write.
        if (old == null && !marker(true)) return null
        if (!write(action)) {
            if (old == null) marker(false)
            return null
        }
        sent = action
        return action
    }

    fun acknowledge(id: String): WatchAction? {
        val action = sent?.takeIf { it.id == id } ?: return null
        clear()
        return action
    }

    fun interrupt() {
        if (sent != null) {
            reviewRequired = true
            sent = null
        }
    }

    fun clear() {
        if (sent == null && !reviewRequired) return
        sent = null
        reviewRequired = false
        marker(false)
    }
}
