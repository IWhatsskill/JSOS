package com.jsos.phone.hud

import com.jsos.core.hud.document.HudCompanionPhase
import com.jsos.core.openclaw.AgentActivity
import com.jsos.phone.core.AttachmentOwner
import com.jsos.extension.phone.ExtensionHudView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The chat that owns Core Live Talk's actual microphone and playout. */
data class HudLiveVoice(val owner: AttachmentOwner, val audible: Boolean)

/** A generation exists only when that player's current motion came from its own audio. */
data class HudPlayoutTurns(val live: Long? = null, val reading: Long? = null)

internal data class PlayoutOwner(val reading: HudReadingSource?, val generation: Long)

internal fun ExtensionHudView.displayedVoicePhase(): HudCompanionPhase {
    val state = companion ?: if (awaitingReply ?: busy) HudCompanionPhase.THINKING else HudCompanionPhase.IDLE
    if (awaitingReply != null) return state
    val answer = entries.lastOrNull()
    return if (state == HudCompanionPhase.THINKING && answer != null && !answer.own && answer.streaming && answer.text.isNotBlank())
        HudCompanionPhase.IDLE else state
}

internal fun companionPhase(
    dictating: Boolean,
    reading: Boolean,
    live: HudLiveVoice?,
    app: ExtensionHudView?,
    activity: AgentActivity,
): HudCompanionPhase = when {
    dictating -> HudCompanionPhase.LISTENING
    live != null -> if (live.audible) HudCompanionPhase.SPEAKING else HudCompanionPhase.LISTENING
    app?.companion == HudCompanionPhase.LISTENING -> HudCompanionPhase.LISTENING
    reading -> HudCompanionPhase.SPEAKING
    app != null -> app.displayedVoicePhase()
    activity == AgentActivity.Thinking -> HudCompanionPhase.THINKING
    else -> HudCompanionPhase.IDLE
}

/** Only the visible source is sampled. Replacing the owner or playback generation changes the wire turn. */
internal class HudVoiceMeter(private val scope: CoroutineScope) {
    private var provider: StateFlow<Float>? = null
    private var playout: PlayoutOwner? = null
    private var lease: Lease? = null
    private data class Lease(val read: Channel<Unit>, val job: Job)
    private var owner: AttachmentOwner? = null
    private var turn = 0L
    private var level: (() -> Float)? = null

    fun bind(next: AttachmentOwner?, stream: StateFlow<Float>? = null, voice: PlayoutOwner? = null,
             read: (() -> Float)? = null): Long {
        val key = next.takeIf { read != null }
        if (key != owner || stream !== provider || playout != voice) {
            lease?.job?.cancel()
            lease = null
            provider = stream
            playout = voice
            owner = key
            turn = if (key != null) MeterTurn.nextId() else 0L
        }
        level = read.takeIf { key != null }
        return turn
    }

    fun sample(request: Long, now: Long): MeterReading? {
        if (request <= 0 || request != turn) return null
        provider?.let(::activate)
        return level?.invoke()?.takeIf(Float::isFinite)?.let { MeterReading(turn, it.coerceIn(0f, 1f), now) }
    }

    /** Active only while a visible HUD polls. Never feed audio-rate changes into the document. */
    private fun activate(stream: StateFlow<Float>) {
        lease?.takeIf { it.job.isActive }?.let {
            if (it.read.trySend(Unit).isSuccess) return
        }
        val refresh = Channel<Unit>(Channel.CONFLATED)
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val collectLevel = launch(start = CoroutineStart.UNDISPATCHED) { stream.collect {} }
            try {
                while (withTimeoutOrNull(600L) { refresh.receive() } != null) { /* renewed by a read */ }
            } finally {
                collectLevel.cancel()
                refresh.close()
            }
        }
        lease = Lease(refresh, job)
    }
}
