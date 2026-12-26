package com.jsos.phone.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import com.jsos.core.openclaw.PcmBacklog
import com.jsos.core.openclaw.TalkAudioInput
import com.jsos.core.openclaw.TalkAudioOutput
import com.jsos.core.openclaw.TalkSession
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Microphone for Live Talk: VOICE_COMMUNICATION source at 24 kHz mono PCM16 with echo
 * cancellation and noise suppression when the device offers them (as in JSOS 2.x).
 * The caller guarantees the RECORD_AUDIO permission before [start].
 */
class AndroidTalkAudioInput(
    private val log: (String) -> Unit = {},
) : TalkAudioInput {
    private var record: AudioRecord? = null
    private var worker: Thread? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    @Volatile private var running = false

    @SuppressLint("MissingPermission") // VoiceViewModel starts Live Talk only with RECORD_AUDIO granted.
    override fun start(onFrame: (ByteArray) -> Unit) {
        stop()
        val minBuffer =
            AudioRecord.getMinBufferSize(
                TalkSession.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        check(minBuffer > 0) { "AudioRecord buffer unavailable" }
        val audioRecord =
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                TalkSession.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer * 2, TalkSession.FRAME_BYTES * 4),
            )
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            error("AudioRecord init failed")
        }
        record = audioRecord
        enableEffects(audioRecord.audioSessionId)
        audioRecord.startRecording()
        log("AudioRecord ready: ${TalkSession.SAMPLE_RATE} Hz, state ${audioRecord.recordingState}")
        running = true
        worker =
            thread(name = "jsos-talk-mic") {
                val buffer = ByteArray(TalkSession.FRAME_BYTES)
                while (running) {
                    val read = audioRecord.read(buffer, 0, buffer.size)
                    if (read > 0) onFrame(buffer.copyOf(read)) else Thread.sleep(IDLE_SLEEP_MS)
                }
            }
    }

    override fun stop() {
        running = false
        worker?.join(JOIN_MS)
        worker = null
        echoCanceler?.release()
        echoCanceler = null
        noiseSuppressor?.release()
        noiseSuppressor = null
        record?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        record = null
    }

    private fun enableEffects(sessionId: Int) {
        val aec = AcousticEchoCanceler.isAvailable()
        val ns = NoiseSuppressor.isAvailable()
        log("audio effects: aec available=$aec, ns available=$ns")
        if (AcousticEchoCanceler.isAvailable()) {
            runCatching {
                AcousticEchoCanceler.create(sessionId)?.also {
                    it.enabled = true
                    echoCanceler = it
                }
            }.onFailure { log("echo canceller unavailable") }
        }
        if (NoiseSuppressor.isAvailable()) {
            runCatching {
                NoiseSuppressor.create(sessionId)?.also {
                    it.enabled = true
                    noiseSuppressor = it
                }
            }.onFailure { log("noise suppressor unavailable") }
        }
    }

    private companion object {
        const val IDLE_SLEEP_MS = 10L
        const val JOIN_MS = 500L
    }
}

/** Speaker for Live Talk; the producer never waits for a full hardware buffer. */
class AndroidTalkAudioOutput(
    private val log: (String) -> Unit = {},
    private val onSpeechMotion: ((SpeechMotionFrame) -> Unit)? = null,
) : TalkAudioOutput {
    private data class Chunk(val epoch: Long, val pcm: ByteArray)

    private class Playback {
        val queue = LinkedBlockingQueue<Chunk>(PcmBacklog.MAX_PACKETS)
        val backlog = PcmBacklog()
        var dropped = 0L
        var track: AudioTrack? = null
        var worker: Thread? = null
        var writes = 0L
    }

    private val lock = Any()
    private val motion = SpeechPlayoutTracker()
    @Volatile private var active: Playback? = null

    override fun start() {
        stop()
        synchronized(lock) {
            val playback = Playback()
            active = playback
            resetMotion()
            playback.worker = thread(name = "jsos-talk-speaker") { play(playback) }
        }
    }
    override fun hasPendingAudio(): Boolean = active?.backlog?.hasAudio == true


    override fun write(pcm: ByteArray) {
        if (pcm.size < 2) return
        synchronized(lock) {
            val playback = active ?: return
            val accepted = playback.backlog.offer(pcm.size, TalkSession.SAMPLE_RATE) {
                playback.queue.offer(Chunk(motion.generation, pcm))
            }
            if (!accepted) {
                playback.dropped++
                if (playback.dropped == 1L || playback.dropped % 20L == 0L) log("talk audio overflow count=${playback.dropped}")
            }
        }
    }

    override fun clear() {
        synchronized(lock) {
            val playback = active ?: return
            playback.queue.clear()
            playback.backlog.clear()
            // No blocking write can delay this boundary or complete onto the flushed track.
            val track = playback.track
            resetMotion(track?.playbackHeadPosition ?: 0)
            runCatching { track?.pause() }
            runCatching { track?.flush() }
            motion.rebase(track?.playbackHeadPosition ?: 0)
            runCatching { track?.play() }
        }
    }

    override fun stop() {
        val worker = synchronized(lock) {
            val playback = active ?: return
            active = null
            playback.queue.clear()
            playback.backlog.clear()
            resetMotion()
            playback.track?.let {
                runCatching { it.pause() }
                runCatching { it.flush() }
                runCatching { it.release() }
            }
            playback.track = null
            playback.worker?.also { it.interrupt() }
        }
        if (worker != Thread.currentThread()) worker?.join(JOIN_MS)
    }

    // Runs only from this player; callbacks must publish/enqueue without doing network I/O.
    private fun resetMotion(head: Int = 0) {
        val reset = motion.reset(head)
        onSpeechMotion?.invoke(reset)
    }

    private fun play(playback: Playback) {
        var pending: Chunk? = null
        var offset = 0
        try {
            while (active === playback) {
                // A drained producer can still have audio queued in the device.
                if (pending == null) {
                    val wait = synchronized(lock) { if (onSpeechMotion != null && motion.needsPolling) HEAD_POLL_MS else IDLE_POLL_MS }
                    pending = playback.queue.poll(wait, TimeUnit.MILLISECONDS)
                    offset = 0
                }
                val chunk = pending
                val track = synchronized(lock) {
                    if (active !== playback) return
                    playback.track?.also { observeHead(it) }
                }
                if (chunk == null) continue
                val out = track ?: attachTrack(playback, chunk.epoch)
                val size = chunk.pcm.size and -2
                val written = synchronized(lock) {
                    if (active !== playback || chunk.epoch != motion.generation || out == null) {
                        -1
                    } else {
                        // A route change can pause an otherwise valid streaming track.
                        if (out.playState != AudioTrack.PLAYSTATE_PLAYING && runCatching { out.play() }.isFailure) return@synchronized -1
                        // Bounded writes keep clear responsive even for a full 64 KiB relay chunk.
                        val n = out.write(chunk.pcm, offset, minOf(size - offset, WRITE_BYTES), AudioTrack.WRITE_NON_BLOCKING)
                        if (n > 0) {
                            if (onSpeechMotion != null) motion.accept(chunk.epoch, chunk.pcm, offset, n)
                            playback.writes++
                            if (playback.writes == 1L || playback.writes % WRITE_LOG_EVERY == 0L) {
                                log("speaker write #" + playback.writes + " " + n + " bytes, playState=" + out.playState)
                            }
                        } else if (n < 0) {
                            log("AudioTrack write failed: " + n)
                        }
                        n
                    }
                }
                when {
                    written < 0 -> pending = null
                    written == 0 -> Thread.sleep(RETRY_MS)
                    else -> {
                        offset += written
                        if (offset >= size) pending = null
                    }
                }
                if (pending == null) synchronized(lock) {
                    if (chunk.epoch == motion.generation) playback.backlog.consumed(chunk.pcm.size, TalkSession.SAMPLE_RATE)
                }
            }
        } catch (_: InterruptedException) {
            // stop() retires this playback object before interrupting its worker.
            Thread.currentThread().interrupt()
        }
    }

    private fun observeHead(track: AudioTrack) {
        val sink = onSpeechMotion ?: return
        if (motion.needsPolling) motion.at(track.playbackHeadPosition)?.let(sink)
    }

    private fun attachTrack(playback: Playback, epoch: Long): AudioTrack? {
        val minBuffer = AudioTrack.getMinBufferSize(
            TalkSession.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) { log("AudioTrack buffer unavailable"); return null }
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(TalkSession.SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(minBuffer * 4)
                .build()
        }.getOrElse { log("AudioTrack init failed: " + it.javaClass.simpleName); return null }
        synchronized(lock) {
            if (active === playback && epoch == motion.generation && track.state == AudioTrack.STATE_INITIALIZED && runCatching { track.play() }.isSuccess) {
                playback.track = track
                log("AudioTrack ready: " + TalkSession.SAMPLE_RATE + " Hz, buffer " + minBuffer * 4)
                return track
            }
            runCatching { track.release() }
            return null
        }
    }

    private companion object {
        const val HEAD_POLL_MS = 12L
        const val IDLE_POLL_MS = 200L
        const val RETRY_MS = 4L
        const val JOIN_MS = 500L
        const val WRITE_BYTES = SpeechPlayoutTracker.WINDOW_FRAMES * 2
        const val WRITE_LOG_EVERY = 100L
    }
}
