package com.jsos.phone.audio

import android.os.SystemClock
import com.jsos.core.openclaw.TalkState
import com.jsos.core.openclaw.isRunning
import com.jsos.core.protocol.HudTalkFrame
import com.jsos.phone.hud.HudPlayoutTurns
import com.jsos.transport.rokid.HudLinkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The AudioTrack worker only publishes here. Bluetooth I/O runs on the link's main scope. */
internal class TalkVisualOutput(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private data class Timed(val frame: SpeechMotionFrame, val at: Long)
    private enum class Source { LIVE, READING }
    private data class Route(val ready: HudLinkState.Ready?, val source: Source?)

    private val liveFrames = MutableStateFlow<Timed?>(null)
    private val readingFrames = MutableStateFlow<Timed?>(null)
    fun offer(frame: SpeechMotionFrame) { liveFrames.value = Timed(frame, now()) }
    fun offerReading(frame: SpeechMotionFrame?) { readingFrames.value = frame?.let { Timed(it, now()) } }

    /** Only transitions leave the audio worker. Ignore short gaps between syllables, never a clear. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val audibleLive = liveFrames.map { sample ->
        when {
            sample == null || sample.frame.reset -> null
            else -> sample.frame.level > 0.025f
        }
    }.distinctUntilChanged().transformLatest { sound ->
        if (sound == false) delay(100L)
        emit(sound == true)
    }.distinctUntilChanged()

    /** Only source changes are published; individual amplitudes are read on demand. */
    val playoutTurns = combine(
        liveFrames.map { it?.frame?.measuredGeneration() }.distinctUntilChanged(),
        readingFrames.map { it?.frame?.measuredGeneration() }.distinctUntilChanged(),
        ::HudPlayoutTurns,
    )

    private fun SpeechMotionFrame.measuredGeneration() = generation.takeIf { measured && !reset }

    fun measuredLevel(reading: Boolean, generation: Long): Float {
        val sample = (if (reading) readingFrames else liveFrames).value ?: return 0f
        val frame = sample.frame
        return frame.level.takeIf { frame.measuredGeneration() == generation && it.isFinite() &&
            now() - sample.at in 0..MAX_FRAME_AGE }?.coerceIn(0f, 1f) ?: 0f
    }

    fun attach(
        scope: CoroutineScope,
        link: StateFlow<HudLinkState>,
        talk: StateFlow<TalkState>,
        enabled: StateFlow<Boolean>,
        local: () -> String,
        send: (HudTalkFrame) -> Boolean,
    ) = scope.launch {
        var serial = 0L
        var wireGeneration = 0L
        var lastSource: Source? = null
        var lastGeneration = 0L
        val reading = readingFrames.map { it != null }.distinctUntilChanged()
        fun source(call: TalkState, on: Boolean, hasReading: Boolean): Source? = when {
            !on -> null
            call == TalkState.Listening || call == TalkState.Speaking -> Source.LIVE
            hasReading && !call.isRunning -> Source.READING
            else -> null
        }
        combine(link, talk, enabled, reading) { state, call, on, hasReading ->
            Route((state as? HudLinkState.Ready)?.takeIf { it.talkVisual != null }, source(call, on, hasReading))
        }.distinctUntilChanged().collectLatest { route ->
            val ready = route.ready ?: return@collectLatest
            val owner = local()
            if (owner.isEmpty() || ready.peerSession.isEmpty()) return@collectLatest
            val latest = if (route.source == Source.READING) readingFrames else liveFrames
            var previous: HudTalkFrame? = null
            var lastSentAt = Long.MIN_VALUE
            fun publish(heartbeat: Boolean): Boolean {
                if (link.value != ready || local() != owner) return true
                val at = now()
                val packet = latest.value
                val frame = packet?.frame
                val active = route.source != null && route.source == source(talk.value, enabled.value, readingFrames.value != null)
                if (active) {
                    val generation = frame?.generation ?: 0L
                    if (lastSource != route.source || lastGeneration != generation) {
                        // Each producer counts locally. The receiver requires one shared, monotonic generation.
                        if (lastSource != null || generation != 0L) wireGeneration = maxOf(wireGeneration + 1L, generation)
                        lastSource = route.source
                        lastGeneration = generation
                    }
                }
                val audible = active && packet != null && at - packet.at in 0..MAX_FRAME_AGE && !packet.frame.reset && packet.frame.level > 0.025f
                val data = HudTalkFrame(
                    owner, ready.peerSession, 0, wireGeneration, active, audible,
                    if (audible) frame!!.level else 0f,
                    if (audible) frame!!.brightness else 0.5f,
                    if (audible) frame!!.noisiness else 0f,
                )
                val old = previous
                if (!heartbeat && old != null && old.generation == data.generation && old.speaking == audible && old.present == active) {
                    if (!audible || at - lastSentAt < MIN_INTERVAL) return true
                }
                // A conflated collector can see the first frame after a cut before it saw the cut itself.
                if (audible && old?.speaking == true && old.generation != data.generation) {
                    send(data.resting().copy(sequence = ++serial))
                }
                if (send(data.copy(sequence = ++serial))) {
                    previous = data
                    lastSentAt = at
                    return true
                }
                return false
            }
            suspend fun synchronize(heartbeat: Boolean) {
                if (publish(heartbeat)) return
                // A quiet/reset frame may be the last one. Retry the latest state briefly,
                // without ever retrying an old mouth pose or blocking the audio worker.
                val sample = latest.value?.frame
                if (route.source != null && sample != null && !sample.reset && sample.level > 0.025f) return
                repeat(2) {
                    delay(30L)
                    if (publish(true)) return
                }
            }
            synchronize(true)
            if (route.source == null) return@collectLatest
            coroutineScope {
                launch { latest.collectLatest { synchronize(false) } }
                while (isActive) {
                    delay(KEEPALIVE)
                    synchronize(true)
                }
            }
        }
    }

    private companion object {
        const val MIN_INTERVAL = 40L
        const val MAX_FRAME_AGE = 130L
        const val KEEPALIVE = 700L
    }
}
