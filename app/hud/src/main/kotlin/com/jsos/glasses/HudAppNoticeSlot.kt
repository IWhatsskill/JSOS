package com.jsos.glasses

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.jsos.core.protocol.HudAppNoticeBody
import com.jsos.core.protocol.HudAppNoticePacket
import com.jsos.core.protocol.LinkState
import com.jsos.transport.rokid.hud.HudLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One card in the visible Activity. Dismissals never clear a newer, unrelated card. */
internal class HudAppNoticeSlot(
    private val scope: CoroutineScope,
    private val owner: String,
    private val peer: String,
    private val now: () -> Long = System::currentTimeMillis,
    private val publish: (HudAppNoticeBody?) -> Unit,
) {
    private var current: HudAppNoticeBody? = null
    private var timer: Job? = null

    fun accept(packet: HudAppNoticePacket) {
        if (!packet.matches(owner, peer)) return
        val notice = packet.notice
        if (notice.removed) {
            if (notice.clearsAll || current?.id == notice.id) clear()
            return
        }
        val remaining = notice.remainingMs(now())
        if (remaining == 0L || current == notice) return
        timer?.cancel()
        current = notice
        publish(notice)
        timer = scope.launch {
            delay(remaining)
            if (current === notice) clear()
        }
    }

    fun clear() {
        timer?.cancel()
        timer = null
        if (current == null) return
        current = null
        publish(null)
    }

}

@Composable
internal fun rememberAppNotice(link: HudLink, ready: LinkState.Ready, interactive: () -> Boolean): HudAppNoticeBody? {
    val owner = ready.peer.session
    val peer = link.localSession
    var notice by remember(owner, peer) { mutableStateOf<HudAppNoticeBody?>(null) }
    LaunchedEffect(owner, peer) {
        val slot = HudAppNoticeSlot(this, owner, peer) { notice = it }
        try {
            link.appNotices.collect { packet ->
                if (!interactive() || link.state.value !== ready) {
                    slot.clear()
                    return@collect
                }
                slot.accept(packet)
            }
        } finally {
            slot.clear()
        }
    }
    return notice
}
