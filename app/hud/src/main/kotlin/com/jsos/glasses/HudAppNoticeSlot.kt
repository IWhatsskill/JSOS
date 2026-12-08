package com.jsos.glasses

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import com.jsos.core.protocol.HudAppNoticeBody
import com.jsos.core.protocol.HudAppNoticePacket
import com.jsos.core.protocol.LinkState
import com.jsos.design.hud.render.HUD_APP_NOTICE_SLIDE_MS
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
    var current: HudAppNoticeBody? by mutableStateOf(null)
        private set
    var leaving: HudAppNoticeBody? by mutableStateOf(null)
        private set

    private var timer: Job? = null
    private var exitTimer: Job? = null
    private val consumed = linkedMapOf<String, Long>()

    fun accept(packet: HudAppNoticePacket) {
        if (!packet.matches(owner, peer)) return
        val notice = packet.notice
        if (notice.removed) {
            if (notice.clearsAll || current?.id == notice.id) clear()
            return
        }
        val received = now()
        val remaining = notice.remainingMs(received)
        consumed.entries.removeAll { it.value <= received }
        if (remaining == 0L || current == notice || notice.id in consumed) return
        if (!notice.actionable && current?.let { it.actionable && it.remainingMs(received) > 0 } == true) return
        timer?.cancel()
        clearExit()
        current = notice
        publish(notice)
        timer = scope.launch {
            delay(remaining)
            if (current === notice) clear()
        }
    }

    fun isActionable(id: String): Boolean =
        current?.let { it.id == id && it.actionable && it.remainingMs(now()) > 0L } == true

    /** Detach the action synchronously. An exiting card is only paint and cannot take input. */
    fun consume(id: String, slideAway: Boolean) {
        val notice = current?.takeIf { it.id == id } ?: return
        val received = now()
        val remaining = notice.remainingMs(received)
        if (!notice.actionable || remaining == 0L) return
        consumed[id] = received + remaining
        if (consumed.size > 32) consumed.remove(consumed.keys.first())
        clear()
        val scale = scope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (slideAway && scale > 0f) {
            leaving = notice
            exitTimer = scope.launch {
                delay(minOf(remaining, (HUD_APP_NOTICE_SLIDE_MS * scale).toLong()))
                if (leaving === notice) leaving = null
            }
        }
    }

    fun clear() {
        timer?.cancel()
        timer = null
        clearExit()
        if (current == null) return
        current = null
        publish(null)
    }

    private fun clearExit() {
        exitTimer?.cancel()
        exitTimer = null
        leaving = null
    }
}

@Composable
internal fun rememberAppNotice(link: HudLink, ready: LinkState.Ready, interactive: () -> Boolean): HudAppNoticeSlot {
    val owner = ready.peer.session
    val peer = link.localSession
    val scope = rememberCoroutineScope()
    val eligible by rememberUpdatedState(interactive)
    val currentReady by rememberUpdatedState(ready)
    val slot = remember(owner, peer) { HudAppNoticeSlot(scope, owner, peer) {} }
    LaunchedEffect(slot) {
        try {
            link.appNotices.collect { packet ->
                if (!eligible() || link.state.value !== currentReady) {
                    slot.clear()
                    return@collect
                }
                slot.accept(packet)
            }
        } finally {
            slot.clear()
        }
    }
    return slot
}
