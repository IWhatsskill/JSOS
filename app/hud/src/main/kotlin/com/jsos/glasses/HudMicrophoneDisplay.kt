package com.jsos.glasses

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import com.jsos.core.hud.document.HudCompanionPhase
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.protocol.HudMicrophoneLevel
import com.jsos.core.protocol.HudMicrophoneRead
import com.jsos.core.protocol.LinkState
import com.jsos.core.protocol.ProtocolJson
import com.jsos.transport.rokid.hud.HudLink
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Only the visible conversation may read the level for its active input or output. */
internal fun HudDocument.companionMeterTurn(cameraActive: Boolean): Long {
    if (!HudLayouts.isRokidConversation(view.layout)) return 0L
    val turn = when (view.companion) {
        HudCompanionPhase.SPEAKING -> view.speakerTurn.takeIf { view.microphoneTurn == 0L }
        HudCompanionPhase.LISTENING -> view.microphoneTurn.takeIf { view.speakerTurn == 0L }
        null -> view.microphoneTurn.takeIf { !cameraActive && view.speakerTurn == 0L }
        else -> null
    } ?: return 0L
    if (turn <= 0L) return 0L
    val panel = root as? Panel ?: return 0L
    return if (!panel.outlined && panel.children.firstOrNull() is TopStrip && panel.children.none { it is ListPanel }) turn else 0L
}

/** A paused or hidden chat never requests a level. Changing turns creates a silent state immediately. */
@Composable
internal fun rememberCompanionLevel(link: HudLink, ready: LinkState.Ready, turn: Long): State<Float> {
    val owner = ready.peer.session
    val peer = link.localSession
    val level = remember(owner, peer, turn) { mutableFloatStateOf(0f) }
    LaunchedEffect(owner, peer, turn) {
        val replies = link.microphoneLevels.mapNotNull { frame ->
            runCatching { ProtocolJson.codec.decodeFromJsonElement(HudMicrophoneLevel.serializer(), frame.body) }.getOrNull()
        }
        followCompanionLevel(owner, peer, turn, replies, { request ->
            link.state.value === ready && link.localSession == peer && link.readMicrophone(request)
        }, SystemClock::elapsedRealtime) { level.floatValue = it }
    }
    return level
}

/** One request in flight. Drop out-of-order replies instead of queuing recorded levels across a stall. */
internal suspend fun followCompanionLevel(
    owner: String,
    peer: String,
    turn: Long,
    replies: Flow<HudMicrophoneLevel>,
    ask: (HudMicrophoneRead) -> Boolean,
    now: () -> Long,
    publish: (Float) -> Unit,
) = coroutineScope {
    val mailbox = Channel<HudMicrophoneLevel>(Channel.CONFLATED)
    val collector = launch(start = CoroutineStart.UNDISPATCHED) {
        replies.collect { if (it.request.matches(owner, peer, turn)) mailbox.trySend(it) }
    }
    var expiry: Job? = null
    try {
        while (isActive) {
            val read = HudMicrophoneRead(owner, peer, turn, now())
            val next = if (ask(read)) {
                withTimeoutOrNull(HudMicrophoneLevel.LIFETIME_MS) {
                    var value: Float? = null
                    while (value == null) value = mailbox.receive().valueFor(read, now())
                    value
                }
            } else null
            expiry?.cancel()
            publish(next ?: 0f)
            if (next != null && next > 0f) {
                // A missing second reply must not keep the previous amplitude past its original lease.
                expiry = launch {
                    delay((HudMicrophoneLevel.LIFETIME_MS - (now() - read.at)).coerceAtLeast(0L))
                    publish(0f)
                }
            }
            delay((90L - (now() - read.at)).coerceAtLeast(1L))
        }
    } finally {
        expiry?.cancel()
        collector.cancel()
        mailbox.cancel()
        publish(0f)
    }
}
