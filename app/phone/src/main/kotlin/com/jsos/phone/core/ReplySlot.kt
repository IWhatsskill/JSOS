package com.jsos.phone.core

import com.jsos.transport.rokid.HudLinkState

internal class PendingReply(
    val id: String,
    val ready: HudLinkState.Ready,
    val label: String,
    val selection: String,
    val key: String?,
    val app: String?,
    val conversation: Any?,
    val window: Pair<Long, Long>?,
    val expires: Long,
)

/** Main-thread single slot. A late acknowledgement never consumes the replacement. */
internal class ReplySlot {
    var current: PendingReply? = null

    fun claim(id: String, peer: HudLinkState.Ready?, selection: String, now: Long): PendingReply? {
        val item = current?.takeIf { it.id == id } ?: return null
        current = null
        return item.takeIf { it.ready === peer && it.selection == selection && now <= it.expires }
    }
}
