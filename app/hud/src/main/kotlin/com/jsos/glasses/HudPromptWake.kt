package com.jsos.glasses

/** Only a newly displayed prompt can wake from a document. Responses use the separate live-event path. */
internal class HudPromptWake {
    private var last: Pair<String, Long>? = null

    fun accept(peer: String, window: Long?, manuallyDark: Boolean): Boolean {
        val next = window?.let { peer to it }
        val newCard = next != null && next != last
        last = next
        return newCard && !manuallyDark
    }
}
