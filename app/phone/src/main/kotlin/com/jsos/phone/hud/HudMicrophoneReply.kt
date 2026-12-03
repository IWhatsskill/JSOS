package com.jsos.phone.hud

import android.os.SystemClock
import com.jsos.core.protocol.HudMicrophoneLevel
import com.jsos.core.protocol.HudMicrophoneRead
import com.jsos.core.protocol.ProtocolJson
import com.jsos.transport.rokid.GlassesLinkManager
import com.jsos.transport.rokid.HudLinkState
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/** A read sees just the newest measurement in this turn. Quiet, absent or expired input is zero. */
internal fun HudMicrophoneRead.latestLevel(activeTurn: Long?, sample: MeterReading?, now: Long): HudMicrophoneLevel {
    val value = sample?.takeIf {
        turn == activeTurn && it.turn == turn && now - it.observedAtMs in 0..180 && it.level.isFinite()
    }?.level?.coerceIn(0f, 1f) ?: 0f
    return HudMicrophoneLevel(this, (100 * value).roundToInt())
}

/** The same checked scalar channel serves a declared microphone or speaker turn, never both. */
internal fun GlassesLinkManager.answerMicrophoneReads(scope: CoroutineScope, meter: DictationMeter, projection: HudProjection) {
    scope.launch {
        incoming.filter { it.type == HudMicrophoneRead.TYPE }.conflate().collect { envelope ->
            val ready = state.value as? HudLinkState.Ready ?: return@collect
            if (!ready.microphoneLevel) return@collect
            val read = runCatching { ProtocolJson.codec.decodeFromJsonElement(HudMicrophoneRead.serializer(), envelope.body) }
                .getOrNull() ?: return@collect
            if (!read.matches(localSession, ready.peerSession, read.turn) || !projection.showsMeter(ready.peerSession, read.turn)) return@collect
            val now = SystemClock.elapsedRealtime()
            val sample = if (meter.activeTurn.value?.id == read.turn) meter.reading.value
                else projection.liveAudioSample(read.turn, now) ?: return@collect
            val level = read.latestLevel(read.turn, sample, now)
            send(HudMicrophoneLevel.TYPE, ProtocolJson.codec.encodeToJsonElement(HudMicrophoneLevel.serializer(), level))
        }
    }
}
