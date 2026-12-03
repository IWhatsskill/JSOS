package com.jsos.phone.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Android's on-device / Google speech recogniser as in JSOS 2.x's fallback path: a fresh
 * recogniser per attempt (the platform one gets stuck after errors), partial results, and
 * "no speech" reported as [SpeechResult.Empty]. Everything touches the recogniser on the main
 * thread as the platform requires.
 */
class AndroidSpeechRecognizer(
    context: Context,
    private val log: (String) -> Unit = {},
) : SpeechRecognition {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var meter: ((Float?) -> Unit)? = null

    override val available: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(appContext)

    override fun listen(
        languageTag: String?,
        onPartial: (String) -> Unit,
        onResult: (SpeechResult) -> Unit,
    ) = listenWithLevel(languageTag, null, onPartial, onResult)

    override fun listenWithLevel(
        languageTag: String?,
        onLevel: ((Float?) -> Unit)?,
        onPartial: (String) -> Unit,
        onResult: (SpeechResult) -> Unit,
    ) {
        main.post {
            destroyRecognizer()
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                onResult(SpeechResult.Error("Speech recognition unavailable"))
                return@post
            }
            val fresh = SpeechRecognizer.createSpeechRecognizer(appContext)
            recognizer = fresh
            meter = onLevel
            fresh.setRecognitionListener(listener(fresh, onPartial, onResult))
            val intent =
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    languageTag?.let {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, it)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, it)
                    }
                }
            runCatching { fresh.startListening(intent) }
                .onFailure {
                    log("speech start failed: ${it.javaClass.simpleName}")
                    destroyRecognizer()
                    onResult(SpeechResult.Error("Speech recognition failed to start"))
                }
        }
    }

    override fun stop() {
        main.post { destroyRecognizer() }
    }

    private fun endMeter() {
        val listener = meter
        meter = null
        listener?.invoke(null)
    }

    private fun destroyRecognizer() {
        val old = recognizer
        recognizer = null
        endMeter()
        old?.let { runCatching { it.destroy() } }
    }

    private fun listener(
        owner: SpeechRecognizer,
        onPartial: (String) -> Unit,
        onResult: (SpeechResult) -> Unit,
    ) = object : RecognitionListener {
        private var done = false

        private fun finish(result: SpeechResult) {
            if (done || recognizer !== owner) return
            done = true
            recognizer = null
            endMeter()
            runCatching { owner.destroy() }
            onResult(result)
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            if (!done && recognizer === owner) SpeechMicLevel.android(rmsdB)?.let { meter?.invoke(it) }
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            if (recognizer === owner) endMeter()
        }

        override fun onEvent(
            eventType: Int,
            params: Bundle?,
        ) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            if (done || recognizer !== owner) return
            partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let(onPartial)
        }

        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            finish(if (text.isBlank()) SpeechResult.Empty else SpeechResult.Text(text))
        }

        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> finish(SpeechResult.Empty)
                else -> {
                    log("speech error $error")
                    finish(SpeechResult.Error(describe(error)))
                }
            }
        }

        private fun describe(error: Int): String =
            when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                SpeechRecognizer.ERROR_CLIENT -> "Recogniser client error"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission missing"
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recogniser busy"
                SpeechRecognizer.ERROR_SERVER -> "Recognition server error"
                else -> "Recognition error $error"
            }
    }
}
