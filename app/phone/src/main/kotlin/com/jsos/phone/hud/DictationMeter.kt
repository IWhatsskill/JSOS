package com.jsos.phone.hud

import android.os.SystemClock
import com.jsos.phone.core.AttachmentOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

data class MeterTurn(val id: Long, val owner: AttachmentOwner?, val source: String) {
    internal companion object {
        private val serial = AtomicLong()
        fun nextId(): Long = serial.incrementAndGet()
    }
}
internal data class MeterReading(val turn: Long, val level: Float, val observedAtMs: Long)

/** A transient visual sample for the active dictation; callbacks can arrive on the audio thread. */
internal class DictationMeter(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private val active = MutableStateFlow<MeterTurn?>(null)
    private val samples = MutableStateFlow<MeterReading?>(null)
    val activeTurn = active.asStateFlow()
    val reading = samples.asStateFlow()
    private var lastPublished: Long? = null
    private var peak = 0f

    @Synchronized
    fun begin(owner: AttachmentOwner?, source: String): MeterTurn {
        samples.value = null
        lastPublished = null
        peak = 0f
        return MeterTurn(MeterTurn.nextId(), owner, source).also { active.value = it }
    }

    /** null is the end of microphone capture, including waiting for a remote transcription. */
    @Synchronized
    fun accept(turn: MeterTurn, level: Float?) {
        if (active.value !== turn) return
        if (level == null) { end(turn); return }
        if (!level.isFinite()) return
        val time = now()
        peak = maxOf(peak, level.coerceIn(0f, 1f))
        val last = lastPublished
        if (last != null && time - last < 80) return
        samples.value = MeterReading(turn.id, peak, time)
        lastPublished = time
        peak = 0f
    }

    @Synchronized
    fun end(turn: MeterTurn?) {
        if (turn == null || active.value !== turn) return
        active.value = null
        samples.value = null
        peak = 0f
        lastPublished = null
    }

    @Synchronized
    fun invalidateUnless(owner: AttachmentOwner?) {
        active.value?.takeIf { it.owner != owner }?.let(::end)
    }
}
