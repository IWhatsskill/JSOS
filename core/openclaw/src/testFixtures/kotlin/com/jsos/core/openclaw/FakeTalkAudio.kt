package com.jsos.core.openclaw

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Microphone stand-in: the test pushes frames. */
class FakeTalkAudioInput : TalkAudioInput {
    @Volatile private var onFrame: ((ByteArray) -> Unit)? = null
    val starts = AtomicInteger(0)
    val stops = AtomicInteger(0)

    override fun start(onFrame: (ByteArray) -> Unit) {
        this.onFrame = onFrame
        starts.incrementAndGet()
    }

    override fun stop() {
        onFrame = null
        stops.incrementAndGet()
    }

    /** Delivers one frame as the microphone thread would; returns false when not capturing. */
    fun push(frame: ByteArray): Boolean {
        val handler = onFrame ?: return false
        handler(frame)
        return true
    }

    companion object {
        fun quietFrame(bytes: Int = TalkSession.FRAME_BYTES): ByteArray = ByteArray(bytes)

        /** A loud square wave well above the barge-in threshold. */
        fun loudFrame(bytes: Int = TalkSession.FRAME_BYTES): ByteArray =
            ByteArray(bytes) { i -> if ((i / 2) % 2 == 0) 0x10 else 0x27 }
    }
}

/** Speaker stand-in: records what was written and cleared. */
class FakeTalkAudioOutput : TalkAudioOutput {
    val written = CopyOnWriteArrayList<ByteArray>()
    val clears = AtomicInteger(0)
    val starts = AtomicInteger(0)
    val stops = AtomicInteger(0)

    @Volatile var buffered = false
    override fun hasPendingAudio() = buffered

    override fun start() {
        starts.incrementAndGet()
    }

    override fun write(pcm: ByteArray) {
        written += pcm
    }

    override fun clear() {
        buffered = false
        clears.incrementAndGet()
    }

    override fun stop() {
        stops.incrementAndGet()
    }
}
