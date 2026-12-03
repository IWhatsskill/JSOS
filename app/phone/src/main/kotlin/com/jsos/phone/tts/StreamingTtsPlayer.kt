package com.jsos.phone.tts

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import com.jsos.phone.audio.SpeechMotionFrame
import com.jsos.phone.audio.SpeechPlayoutTracker
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Plays streamed mono 24 kHz PCM16LE through the current Android communication route. */
internal class StreamingTtsPlayer(private val log: (String) -> Unit = {}) {
    private val playbackLock = Any()
    private var current: Playback? = null

    suspend fun play(
        chunks: Flow<ByteArray>,
        onMotion: ((SpeechMotionFrame) -> Unit)? = null,
        onStarted: () -> Unit,
    ) {
        coroutineScope {
            val playback = Playback(coroutineContext.job, log, onMotion)
            val callbackContext = coroutineContext.minusKey(Job)
            replacePlayback(playback)
            try {
                withContext(Dispatchers.IO) {
                    val monitor = if (onMotion != null) launch { playback.trackMotion() } else null
                    try {
                        playback.stream(chunks) { withContext(callbackContext) { onStarted() } }
                    } finally {
                        monitor?.cancel()
                    }
                }
            } finally {
                playback.close()
                synchronized(playbackLock) {
                    if (current === playback) current = null
                }
            }
        }
    }

    fun stop() {
        replacePlayback(null)
    }

    private fun replacePlayback(replacement: Playback?) {
        synchronized(playbackLock) {
            current?.cancel()
            current = replacement
        }
    }

    private class Playback(
        private val job: Job,
        private val log: (String) -> Unit,
        private val onMotion: ((SpeechMotionFrame) -> Unit)?,
    ) {
        private val motion = onMotion?.let { SpeechPlayoutTracker() }

        suspend fun trackMotion() {
            while (true) {
                val frame = synchronized(lock) {
                    val audio = track
                    if (audio != null && motion?.needsPolling == true) motion.at(audio.playbackHeadPosition) else null
                }
                if (frame != null) onMotion?.invoke(frame)
                delay(POLL_MS)
            }
        }

        // A stopped utterance must never release the track installed by another play call.
        private val lock = Any()
        private var track: AudioTrack? = null
        private var started = false

        suspend fun stream(
            chunks: Flow<ByteArray>,
            onStarted: suspend () -> Unit,
        ) {
            var writtenFrames = 0L
            var tailByte: Byte? = null

            suspend fun enqueue(
                bytes: ByteArray,
                start: Int,
                count: Int,
            ) {
                var offset = start
                val end = start + count
                var progressAt = SystemClock.elapsedRealtime()
                while (offset < end) {
                    currentCoroutineContext().ensureActive()
                    val written = write(bytes, offset, end - offset)
                    if (written == 0) {
                        if (SystemClock.elapsedRealtime() - progressAt >= STALL_TIMEOUT_MS) {
                            throw IOException("Speech audio queue stopped accepting samples")
                        }
                        delay(POLL_MS)
                        continue
                    }
                    val first = writtenFrames == 0L
                    offset += written
                    writtenFrames += written / FRAME_BYTES
                    progressAt = SystemClock.elapsedRealtime()
                    if (first) onStarted()
                }
            }

            chunks.collect { chunk ->
                if (chunk.isEmpty()) return@collect
                var offset = 0
                tailByte?.let { low ->
                    enqueue(byteArrayOf(low, chunk[0]), 0, FRAME_BYTES)
                    offset = 1
                }
                val usable = (chunk.size - offset) / FRAME_BYTES * FRAME_BYTES
                enqueue(chunk, offset, usable)
                tailByte = if (offset + usable < chunk.size) chunk.last() else null
            }
            if (tailByte != null) throw IOException("Speech ended in an incomplete PCM frame")
            if (writtenFrames == 0L) throw IOException("Speech stream returned no PCM audio")

            val lastSpeechFrame = writtenFrames
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                val pending = lastSpeechFrame - framesPlayed()
                val padding = legacyPaddingFrames(pending)
                if (padding > 0) {
                    val silence = ByteArray(padding * FRAME_BYTES)
                    enqueue(silence, 0, silence.size)
                }
            }
            drain(lastSpeechFrame)
        }

        private fun write(
            bytes: ByteArray,
            offset: Int,
            count: Int,
        ): Int = synchronized(lock) {
            job.ensureActive()
            val audio = track ?: createTrack().also { track = it }
            val written = audio.write(bytes, offset, count, AudioTrack.WRITE_NON_BLOCKING)
            if (written < 0 || written > count || written % FRAME_BYTES != 0) {
                throw IOException("Speech audio write failed ($written)")
            }
            if (written > 0) motion?.let { it.accept(it.generation, bytes, offset, written) }
            if (written > 0 && !started) {
                audio.play()
                started = true
            }
            written
        }

        private fun framesPlayed(): Long = synchronized(lock) {
            job.ensureActive()
            val audio = checkNotNull(track)
            Integer.toUnsignedLong(audio.playbackHeadPosition)
        }

        private fun legacyPaddingFrames(pending: Long): Int = synchronized(lock) {
            job.ensureActive()
            if (pending <= 0) return@synchronized 0
            // Older Android versions cannot lower the buffer level needed to start playback.
            (checkNotNull(track).bufferSizeInFrames - pending).coerceAtLeast(0L).toInt()
        }

        private suspend fun drain(lastSpeechFrame: Long) {
            var previous = -1L
            var progressAt = SystemClock.elapsedRealtime()
            while (true) {
                currentCoroutineContext().ensureActive()
                val played = framesPlayed()
                if (played >= lastSpeechFrame) return
                val now = SystemClock.elapsedRealtime()
                if (played != previous) {
                    previous = played
                    progressAt = now
                } else if (now - progressAt >= STALL_TIMEOUT_MS) {
                    throw IOException("Speech audio stopped before all samples played")
                }
                delay(POLL_MS)
            }
        }

        fun cancel() {
            job.cancel()
            close()
        }

        fun close() {
            synchronized(lock) {
                val audio = track ?: return
                track = null
                runCatching { audio.pause() }
                runCatching { audio.flush() }
                runCatching { audio.release() }
                    .onFailure { log("Streaming TTS release failed: " + it.javaClass.simpleName) }
            }
        }

        private fun createTrack(): AudioTrack {
            val channel = AudioFormat.CHANNEL_OUT_MONO
            val encoding = AudioFormat.ENCODING_PCM_16BIT
            val minBuffer = AudioTrack.getMinBufferSize(SAMPLE_RATE, channel, encoding)
            if (minBuffer <= 0) throw IOException("Speech audio buffer unavailable ($minBuffer)")
            val audio =
                AudioTrack
                    .Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    ).setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(channel)
                            .setEncoding(encoding)
                            .build(),
                    ).setBufferSizeInBytes(minBuffer)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            try {
                if (audio.state != AudioTrack.STATE_INITIALIZED) throw IOException("Speech audio track unavailable")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audio.setStartThresholdInFrames(1)
                return audio
            } catch (error: Exception) {
                runCatching { audio.release() }
                throw error
            }
        }
    }

    private companion object {
        const val SAMPLE_RATE = 24_000
        const val FRAME_BYTES = 2
        const val POLL_MS = 10L
        const val STALL_TIMEOUT_MS = 3_000L
    }
}
