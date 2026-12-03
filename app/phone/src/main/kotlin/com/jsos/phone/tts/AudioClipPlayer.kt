package com.jsos.phone.tts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.Looper
import com.jsos.phone.audio.SpeechMotionFrame
import java.io.File

/** Plays one finished audio clip (MP3 from a cloud voice); a new clip or [stop] cuts the last. */
interface AudioClipPlayer {
    fun play(
        clip: ByteArray,
        onDone: (interrupted: Boolean) -> Unit,
    )

    fun playTracked(
        clip: ByteArray,
        text: String,
        onMotion: (SpeechMotionFrame) -> Unit,
        onDone: (Boolean) -> Unit,
    ) = play(clip, onDone)

    fun stop()
}

/**
 * [AudioClipPlayer] on `MediaPlayer`, like JSOS 2.x: the clip goes to a cache file for as long
 * as it plays and is deleted right after. Same audio attributes as the device voice.
 */
class MediaClipPlayer(
    private val context: Context,
    private val log: (String) -> Unit = {},
) : AudioClipPlayer {
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var file: File? = null
    private var done: ((Boolean) -> Unit)? = null
    private var visualizer: Visualizer? = null

    override fun play(
        clip: ByteArray,
        onDone: (interrupted: Boolean) -> Unit,
    ) = playClip(clip, "", null, onDone)

    override fun playTracked(
        clip: ByteArray,
        text: String,
        onMotion: (SpeechMotionFrame) -> Unit,
        onDone: (Boolean) -> Unit,
    ) = playClip(clip, text, onMotion, onDone)

    private fun playClip(
        clip: ByteArray,
        text: String,
        onMotion: ((SpeechMotionFrame) -> Unit)?,
        onDone: (Boolean) -> Unit,
    ) {
        main.post {
            end(interrupted = true)
            val cached =
                runCatching {
                    File.createTempFile("tts_", ".mp3", context.cacheDir).also { target ->
                        try {
                            target.writeBytes(clip)
                        } catch (failure: Exception) {
                            target.delete()
                            throw failure
                        }
                    }
                }
            val target =
                cached.getOrElse {
                    log("tts clip not cached (${it.javaClass.simpleName})")
                    onDone(true)
                    return@post
                }
            file = target
            done = onDone
            val next = MediaPlayer()
            player = next
            next.setAudioAttributes(
                AudioAttributes
                    .Builder()
                    // As 2.x: the voice follows the communication device (TTS OUT: glasses or phone).
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            next.setOnCompletionListener { source ->
                if (player === source) end(interrupted = false)
            }
            next.setOnErrorListener { source, what, extra ->
                if (player === source) {
                    log("tts clip error $what/$extra")
                    end(interrupted = true)
                }
                true
            }
            runCatching {
                next.setDataSource(target.absolutePath)
                next.prepare()
                next.start()
                if (onMotion != null) observeClip(next, text, onMotion)
            }.onFailure {
                log("tts clip not played (${it.javaClass.simpleName})")
                end(interrupted = true)
            }
        }
    }

    /** Never attach to session 0 (the global output) or request an extra runtime permission. */
    private fun observeClip(source: MediaPlayer, text: String, sink: (SpeechMotionFrame) -> Unit) {
        val session = source.audioSessionId
        val permission = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
        if (session > 0 && permission == PackageManager.PERMISSION_GRANTED) {
            visualizer = runCatching { Visualizer(session) }.getOrNull()
        }
        val capture = visualizer
        val wave = if (capture == null) null else runCatching {
            val size = Visualizer.getCaptureSizeRange()[0]
            check(capture.setCaptureSize(size) == Visualizer.SUCCESS)
            check(capture.setEnabled(true) == Visualizer.SUCCESS)
            ByteArray(size)
        }.getOrNull()
        val timing = TtsMouthTiming(text)
        val duration = source.duration.toLong()
        var lastPosition = 0L
        var sequence = 0L
        main.post(object : Runnable {
            override fun run() {
                if (player !== source) return
                val position = runCatching { source.currentPosition.toLong() }.getOrDefault(lastPosition)
                if (position > lastPosition && runCatching { source.isPlaying }.getOrDefault(false)) {
                    lastPosition = position
                    val captured = wave != null && capture != null &&
                        runCatching { capture.getWaveForm(wave) == Visualizer.SUCCESS }.getOrDefault(false)
                    sequence++
                    sink(if (captured) clipWaveform(checkNotNull(wave), sequence) else timing.at(position, sequence, duration))
                }
                main.postDelayed(this, 40L)
            }
        })
    }

    override fun stop() {
        main.post { end(interrupted = true) }
    }

    private fun end(interrupted: Boolean) {
        visualizer?.let { effect -> runCatching { effect.release() } }
        visualizer = null
        player?.let {
            runCatching { it.stop() }
            it.release()
        }
        player = null
        file?.delete()
        file = null
        val callback = done
        done = null
        callback?.invoke(interrupted)
    }
}
