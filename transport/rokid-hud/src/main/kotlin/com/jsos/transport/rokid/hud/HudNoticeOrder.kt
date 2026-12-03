package com.jsos.transport.rokid.hud

import com.jsos.core.protocol.HudAppNoticePacket

/** None of the content is retained. An unknown removal or clear also advances the watermark. */
internal class HudNoticeOrder {
    private var core = ""
    private var hud = ""
    private var lastSeq = -1L

    fun accept(seq: Long, packet: HudAppNoticePacket, owner: String, peer: String, now: Long): HudAppNoticePacket? {
        if (!packet.matches(owner, peer)) return null
        if (owner != core || peer != hud) {
            core = owner
            hud = peer
            lastSeq = -1
        }
        if (seq <= lastSeq) return null
        lastSeq = seq
        return packet.takeIf { it.notice.removed || it.notice.remainingMs(now) > 0 }
    }
}
