package com.jsos.phone.voice

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.jsos.phone.audio.GlassesAudio

/** Microphone frames of 20 ms, 24 kHz mono 16-bit; a fake in tests. */
interface PcmCapture {
    /**
     * False when the microphone cannot be opened. A capture that must hear through the glasses
     * and cannot says why through [onFailed], before any frame.
     */
    fun start(
        onFrame: (ByteArray) -> Unit,
        onFailed: (String) -> Unit = {},
    ): Boolean

    fun stop()
}

/**
 * The phone's microphone at 24 kHz, in 20 ms frames (2.x); it follows the communication device
 * (the glasses while routed). While [glassesOnly] says so (dictation from the glasses), frames flow
 * only once Android records through the glasses' microphone ([glassesInput]); otherwise the
 * capture ends with [GlassesAudio.MIC_MISSING] rather than hear the phone's own (2.x).
 */
class AndroidPcmCapture(
    private val glassesOnly: () -> Boolean = { false },
    private val glassesInput: () -> AudioDeviceInfo? = { null },
) : PcmCapture {
    @Volatile private var record: AudioRecord? = null
    private var reader: Thread? = null

    // The caller checks the microphone permission first (Core says where to grant it).
    @SuppressLint("MissingPermission")
    override fun start(
        onFrame: (ByteArray) -> Unit,
        onFailed: (String) -> Unit,
    ): Boolean {
        stop()
        val min =
            AudioRecord.getMinBufferSize(
                Utterance.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        if (min <= 0) return false
        val opened =
            runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    Utterance.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(min * 2, Utterance.FRAME_BYTES * 4),
                )
            }.getOrNull() ?: return false
        if (opened.state != AudioRecord.STATE_INITIALIZED) {
            opened.release()
            return false
        }
        val mustBeGlasses = glassesOnly()
        if (mustBeGlasses) glassesInput()?.let { opened.setPreferredDevice(it) }
        record = opened
        opened.startRecording()
        reader =
            Thread {
                if (mustBeGlasses && !routedToGlasses(opened)) {
                    if (end(opened)) onFailed(GlassesAudio.MIC_MISSING)
                    return@Thread
                }
                val buffer = ByteArray(Utterance.FRAME_BYTES)
                while (!Thread.currentThread().isInterrupted && record === opened) {
                    val read = opened.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        onFrame(buffer.copyOf(read and -2))
                    } else if (read < 0) {
                        if (end(opened)) onFailed("Audio recording read failed ($read)")
                        break
                    }
                }
            }.apply { start() }
        return true
    }

    private fun routedToGlasses(opened: AudioRecord): Boolean =
        try {
            GlassesAudio.awaitRouted(
                input = { glassesInput()?.id },
                routed = { opened.routedDevice?.id },
                prefer = { id -> glassesInput()?.takeIf { it.id == id }?.let(opened::setPreferredDevice) ?: false },
                wanted = { record === opened && !Thread.currentThread().isInterrupted },
            )
        } catch (_: InterruptedException) {
            false
        }

    override fun stop() {
        end(record ?: return)
    }

    /** Ends [opened] if it is still the running capture; false when someone else ended it first. */
    @Synchronized
    private fun end(opened: AudioRecord): Boolean {
        if (record !== opened) return false
        record = null
        reader?.takeIf { it !== Thread.currentThread() }?.interrupt()
        reader = null
        runCatching { opened.stop() }
        opened.release()
        return true
    }
}
