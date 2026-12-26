package com.jsos.phone.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.jsos.phone.audio.SpeechMotionFrame
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Android's `TextToSpeech` (the device's default engine, no key). Initialises lazily on first
 * use, speaks in the gateway locale with assistant audio attributes, and reports completion
 * per utterance id. Texts longer than the engine limit are cut at sentence boundaries.
 */
class AndroidTtsEngine(
    context: Context,
    private val languageTag: () -> String?,
    /** 2.x speed, 1.0 normal. */
    private val speechRate: () -> Float = { 1f },
    private val log: (String) -> Unit = {},
) : TtsEngine {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val counter = AtomicLong(0)

    @Volatile private var tts: TextToSpeech? = null

    @Volatile private var initialised = false

    @Volatile private var languageOk = false

    private class Utterance(
        val id: String,
        val text: String,
        val motion: ((SpeechMotionFrame) -> Unit)?,
        val done: (Boolean) -> Unit,
    ) {
        @Volatile var envelope: DeviceSpeechEnvelope? = null
        var timing: TtsMouthTiming? = null
        var start: Long? = null
        var rangeAt = 0L
        var rangeFrame = 0L
        var sequence = 0L
    }

    @Volatile private var current: Utterance? = null
    private var pending: Utterance? = null
    private var initGeneration = 0L

    private fun initializationFailed(id: Long, retry: Boolean) {
        if (id != initGeneration || initialised) return
        initGeneration++
        runCatching { tts?.shutdown() }
        tts = null
        languageOk = false
        if (pending == null) return
        if (retry) {
            initialise(false)
        } else {
            val failed = pending
            pending = null
            failed?.done?.invoke(true)
        }
    }

    override val provider: String = "Android"

    override val ready: Boolean
        get() = initialised && languageOk

    override fun speak(
        text: String,
        onDone: (interrupted: Boolean) -> Unit,
    ) = queue(text, null, onDone)

    override fun speakTracked(
        text: String,
        voice: String?,
        onMotion: (SpeechMotionFrame) -> Unit,
        onDone: (Boolean) -> Unit,
    ) = queue(text, onMotion, onDone)

    private fun queue(text: String, motion: ((SpeechMotionFrame) -> Unit)?, done: (Boolean) -> Unit) {
        val request = Utterance("jsos-${counter.incrementAndGet()}", text, motion, done)
        main.post {
            val engine = tts
            if (engine == null || !initialised) {
                pending?.done?.invoke(true)
                pending = request
                if (engine == null) initialise()
                return@post
            }
            speakNow(engine, request)
        }
    }

    override fun stop() {
        main.post {
            pending?.done?.invoke(true)
            pending = null
            current?.done?.invoke(true)
            current = null
            tts?.stop()
        }
    }

    override fun release() {
        main.post {
            initGeneration++
            pending = null
            current = null
            tts?.shutdown()
            tts = null
            initialised = false
            languageOk = false
        }
    }

    private fun initialise(retry: Boolean = true) {
        val id = ++initGeneration
        main.postDelayed({ initializationFailed(id, retry) }, 6_000)
        try {
            tts = TextToSpeech(appContext) { status ->
                main.post {
                    if (id != initGeneration) return@post
                    val engine = tts
                    if (status != TextToSpeech.SUCCESS || engine == null) {
                        initializationFailed(id, retry)
                        return@post
                    }
                    try {
                        configure(engine)
                    } catch (_: RuntimeException) {
                        initializationFailed(id, retry)
                        return@post
                    }
                    initialised = true
                    pending?.let { request ->
                        pending = null
                        speakNow(engine, request)
                    }
                }
            }
        } catch (_: RuntimeException) {
            initializationFailed(id, retry)
        }
    }

    private fun configure(engine: TextToSpeech) {
        val locale = languageTag()?.let(Locale::forLanguageTag) ?: Locale.getDefault()
        val result = engine.setLanguage(locale)
        languageOk = result >= TextToSpeech.LANG_AVAILABLE
        if (!languageOk) log("tts language unavailable: ${locale.toLanguageTag()} ($result)")
        engine.setAudioAttributes(
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        engine.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onBeginSynthesis(utteranceId: String?, sampleRateInHz: Int, audioFormat: Int, channelCount: Int) {
                    val request = current?.takeIf { it.id == utteranceId && it.motion != null } ?: return
                    if (audioFormat == AudioFormat.ENCODING_PCM_16BIT && sampleRateInHz in 4_000..192_000 && channelCount in 1..8) {
                        request.envelope = DeviceSpeechEnvelope(sampleRateInHz, channelCount)
                    }
                }

                override fun onAudioAvailable(utteranceId: String?, audio: ByteArray?) {
                    if (audio != null) current?.takeIf { it.id == utteranceId }?.envelope?.accept(audio)
                }

                override fun onStart(utteranceId: String?) {
                    main.post {
                        current?.takeIf { it.id == utteranceId }?.let(::startMotion)
                    }
                }

                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                    main.post word@{
                        val request = current?.takeIf { it.id == utteranceId } ?: return@word
                        val clock = request.start ?: return@word
                        val at = SystemClock.uptimeMillis() - clock
                        request.timing?.word(start, end, at)
                        if (frame > 0) {
                            request.rangeAt = at
                            request.rangeFrame = frame.toLong()
                        }
                    }
                }

                override fun onDone(utteranceId: String?) = finish(utteranceId, interrupted = false)

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = finish(utteranceId, interrupted = true)

                override fun onError(
                    utteranceId: String?,
                    errorCode: Int,
                ) = finish(utteranceId, interrupted = true)

                override fun onStop(
                    utteranceId: String?,
                    interrupted: Boolean,
                ) = finish(utteranceId, interrupted = true)
            },
        )
        log(
            "tts ready: ${engine.defaultEngine ?: "default"}, language ${locale.toLanguageTag()} ok=$languageOk",
        )
    }

    private fun speakNow(
        engine: TextToSpeech,
        request: Utterance,
    ) {
        current?.done?.invoke(true)
        current = request
        val limit = TextToSpeech.getMaxSpeechInputLength()
        val spoken = if (request.text.length <= limit) request.text else trimAtSentence(request.text, limit)
        val rate = speechRate()
        if (request.motion != null) request.timing = TtsMouthTiming(spoken, rate)
        engine.setSpeechRate(rate)
        val result = engine.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, request.id)
        if (result != TextToSpeech.SUCCESS) {
            log("tts speak failed: $result")
            current = null
            request.done(true)
        }
    }

    /** The engine's onStart and word marks refer to the current utterance playing aloud. */
    private fun startMotion(request: Utterance) {
        val sink = request.motion ?: return
        val timing = request.timing ?: return
        if (request.start != null) return
        val start = SystemClock.uptimeMillis()
        request.start = start
        main.post(object : Runnable {
            override fun run() {
                if (current !== request) return
                val elapsed = SystemClock.uptimeMillis() - start
                val sequence = ++request.sequence
                val measured = request.envelope?.let { envelope ->
                    val frame = request.rangeFrame + (elapsed - request.rangeAt) * envelope.sampleRate / 1000
                    envelope.at(frame, sequence)
                }
                sink(measured ?: timing.at(elapsed, sequence))
                main.postDelayed(this, 40L)
            }
        })
    }

    private fun finish(
        utteranceId: String?,
        interrupted: Boolean,
    ) {
        main.post {
            val active = current ?: return@post
            if (utteranceId != active.id) return@post
            current = null
            active.done(interrupted)
        }
    }

    private fun trimAtSentence(
        text: String,
        limit: Int,
    ): String {
        val cut = text.take(limit)
        val end = cut.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'))
        return if (end > limit / 2) cut.substring(0, end + 1) else cut
    }
}
