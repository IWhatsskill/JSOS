package com.jsos.phone.tts

import com.jsos.phone.audio.SpeechMotionFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * The reading voice the user chose: the device engine, or a cloud voice with the device engine
 * behind it. A cloud voice that is not set up, or that fails (network, key, quota), never leaves
 * a reply unread: the device voice takes it and [onFallback] says why.
 */
class SwitchingTtsEngine(
    private val settings: () -> TtsSettings,
    private val device: TtsEngine,
    private val cloud: CloudSpeech,
    private val player: AudioClipPlayer,
    private val scope: CoroutineScope,
    private val onFallback: (String) -> Unit = {},
    private val log: (String) -> Unit = {},
) : TtsEngine {
    private val realtime by lazy { RealtimeTtsClient() }
    private val streamingPlayer = StreamingTtsPlayer(log)
    private val generation = AtomicLong()
    private var job: Job? = null

    override val provider: String get() = settings().provider.label

    override val ready: Boolean get() = settings().provider != TtsProvider.DEVICE || device.ready

    override fun speak(
        text: String,
        onDone: (interrupted: Boolean) -> Unit,
    ) = say(text, null, null, onDone)

    override fun speakAs(
        text: String,
        voice: String?,
        onDone: (interrupted: Boolean) -> Unit,
    ) = say(text, voice, null, onDone)

    override fun speakTracked(
        text: String,
        voice: String?,
        onMotion: (SpeechMotionFrame) -> Unit,
        onDone: (Boolean) -> Unit,
    ) = say(text, voice, onMotion, onDone)

    /** A voice of the chosen provider for this text only; one the provider lacks is ignored. */
    private fun TtsSettings.withVoice(voice: String?): TtsSettings =
        when {
            voice.isNullOrBlank() -> this
            provider == TtsProvider.ELEVENLABS -> copy(elevenLabsVoiceId = voice)
            provider == TtsProvider.OPENAI && voice in TtsCatalog.openAiVoices(openAiModel) -> copy(openAiVoice = voice)
            else -> this
        }

    @Synchronized
    private fun say(
        text: String,
        voice: String?,
        onMotion: ((SpeechMotionFrame) -> Unit)?,
        onDone: (interrupted: Boolean) -> Unit,
    ) {
        val gen = generation.incrementAndGet()
        cutCurrent()
        val motion: ((SpeechMotionFrame) -> Unit)? = onMotion?.let { sink ->
            { frame -> if (gen == generation.get()) sink(frame) }
        }
        val chosen = settings().withVoice(voice)
        if (chosen.provider == TtsProvider.DEVICE) {
            speakDevice(text, motion, onDone)
            return
        }
        if (!chosen.usable) {
            log("tts ${chosen.provider.label} not set up, device voice")
            speakDevice(text, motion, onDone)
            return
        }
        if (chosen.provider == TtsProvider.OPENAI && chosen.openAiModel == TtsCatalog.REALTIME_OPENAI_MODEL) {
            speakRealtime(chosen, text, gen, motion, onDone)
            return
        }
        job =
            scope.launch {
                try {
                    val clip = cloud.synthesize(chosen, text)
                    synchronized(this@SwitchingTtsEngine) {
                        if (gen == generation.get()) {
                            if (motion == null) player.play(clip, onDone) else player.playTracked(clip, text, motion, onDone)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failed: Exception) {
                    synchronized(this@SwitchingTtsEngine) {
                        if (gen != generation.get()) return@launch
                        val reason = failed.message ?: failed.javaClass.simpleName
                        log("tts ${chosen.provider.label} failed: $reason, device voice")
                        onFallback(reason)
                        speakDevice(text, motion, onDone)
                    }
                }
            }
    }

    private fun speakRealtime(
        chosen: TtsSettings,
        text: String,
        gen: Long,
        motion: ((SpeechMotionFrame) -> Unit)?,
        onDone: (Boolean) -> Unit,
    ) {
        val finished = AtomicBoolean()
        val done: (Boolean) -> Unit = { interrupted ->
            if (finished.compareAndSet(false, true)) onDone(interrupted)
        }
        val request =
            scope.launch {
                var playbackStarted = false
                try {
                    log("OpenAI Realtime TTS request")
                    streamingPlayer.play(
                        realtime.stream(chosen.openAiKey, chosen.openAiModel, chosen.openAiVoice, text, chosen.speed),
                        onMotion = motion,
                    ) {
                        playbackStarted = true
                        log("OpenAI Realtime TTS audio started")
                    }
                    val interrupted = gen != generation.get()
                    if (!interrupted) log("OpenAI Realtime TTS audio completed")
                    done(interrupted)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failed: Exception) {
                    if (gen != generation.get() || playbackStarted) {
                        if (gen == generation.get()) log("OpenAI Realtime TTS ended during playback")
                        done(true)
                    } else {
                        val reason = failed.message ?: "Realtime audio unavailable"
                        val fallbackStarted =
                            synchronized(this@SwitchingTtsEngine) {
                                if (gen != generation.get()) {
                                    false
                                } else {
                                    log("OpenAI Realtime TTS failed before playback, device voice")
                                    onFallback(reason)
                                    speakDevice(text, motion) { interrupted -> scope.launch { done(interrupted) } }
                                    true
                                }
                            }
                        if (!fallbackStarted) done(true)
                    }
                }
            }
        request.invokeOnCompletion { cause ->
            if (cause is CancellationException) done(true)
        }
        job = request
    }

    private fun speakDevice(text: String, motion: ((SpeechMotionFrame) -> Unit)?, done: (Boolean) -> Unit) {
        if (motion == null) device.speak(text, done) else device.speakTracked(text, null, motion, done)
    }

    @Synchronized
    override fun stop() {
        generation.incrementAndGet()
        cutCurrent()
    }

    override fun release() {
        stop()
        device.release()
    }

    private fun cutCurrent() {
        job?.cancel()
        job = null
        streamingPlayer.stop()
        player.stop()
        device.stop()
    }
}
