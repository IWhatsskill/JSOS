package com.jsos.phone.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Recognition of one utterance by a [Transcriber]: the microphone until the speaker stops (the
 * glasses' microphone while Core routes to them), then the whole utterance to the recogniser with
 * the vocabulary, then [TranscriptGuard]. No silent fallback to another recogniser: when the
 * chosen one fails, the wearer hears why and speaks again (accuracy first).
 */
class UtteranceRecognition(
    private val transcriber: () -> Transcriber,
    private val capture: PcmCapture,
    private val vocabulary: () -> List<String>,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
) : SpeechRecognition {
    private val turn = AtomicInteger()
    private var job: Job? = null
    private val levelSink = AtomicReference<((Float?) -> Unit)?>(null)

    override val available: Boolean get() = transcriber().unavailable() == null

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
        stop()
        val chosen = transcriber()
        chosen.unavailable()?.let {
            onResult(SpeechResult.Error(it))
            return
        }
        val mine = turn.incrementAndGet()
        levelSink.set(onLevel)
        fun endMeter() {
            if (onLevel != null && levelSink.compareAndSet(onLevel, null)) onLevel(null)
        }
        val detector = UtteranceDetector()
        var reported = false
        // Frames still arriving after the end must not start a second recognition.
        var ended = false

        fun finish(result: SpeechResult) {
            if (turn.compareAndSet(mine, mine + 1)) {
                endMeter()
                capture.stop()
                onResult(result)
            }
        }
        val started =
            capture.start(
                onFrame = { frame ->
                    if (turn.get() != mine || ended) return@start
                    val step = detector.feed(frame)
                    onLevel?.invoke(SpeechMicLevel.pcm16(detector.frameRms))
                    if (step is UtteranceDetector.Step.Done ||
                        step == UtteranceDetector.Step.NoSpeech ||
                        step == UtteranceDetector.Step.TooLong
                    ) {
                        ended = true
                        endMeter()
                    }
                    when (step) {
                        UtteranceDetector.Step.Waiting -> Unit
                        UtteranceDetector.Step.Speaking ->
                            if (!reported) {
                                reported = true
                                // Words are coming; their text follows once the speaker stopped.
                                onPartial(HEARING)
                            }
                        UtteranceDetector.Step.NoSpeech -> finish(SpeechResult.Empty)
                        UtteranceDetector.Step.TooLong -> finish(SpeechResult.Error("That was longer than 45 seconds."))
                        is UtteranceDetector.Step.Done -> {
                            capture.stop()
                            job = scope.launch { transcribe(mine, chosen, step.utterance, languageTag, ::finish) }
                        }
                    }
                },
                onFailed = { problem -> finish(SpeechResult.Error(problem)) },
            )
        if (!started) finish(SpeechResult.Error("The microphone could not be opened."))
    }

    private suspend fun transcribe(
        mine: Int,
        chosen: Transcriber,
        utterance: Utterance,
        languageTag: String?,
        finish: (SpeechResult) -> Unit,
    ) {
        val words = vocabulary()
        val outcome = chosen.transcribe(utterance, transcriptionLanguage(languageTag), words)
        if (turn.get() != mine) return
        log("recognition ${chosen.id}: ${utterance.durationMs} ms -> ${outcome::class.simpleName}")
        finish(
            when (outcome) {
                is Transcript.Text ->
                    TranscriptGuard.clean(outcome.text, words)?.let { SpeechResult.Text(it) }
                        ?: SpeechResult.Empty
                Transcript.NoSpeech -> SpeechResult.Empty
                is Transcript.Failed -> SpeechResult.Error(outcome.message)
            },
        )
    }

    override fun stop() {
        turn.incrementAndGet()
        levelSink.getAndSet(null)?.invoke(null)
        capture.stop()
        job?.cancel()
        job = null
    }

    companion object {
        /** What the input row shows while words are heard and not yet recognised. */
        const val HEARING = "…"
    }
}

/**
 * The recogniser the user chose in Settings: the phone's own, or a [Transcriber] (OpenAI,
 * ElevenLabs, or one an extension adds). An unknown or missing choice is the phone's.
 */
class ChosenSpeechRecognition(
    private val phone: SpeechRecognition,
    private val transcribers: () -> List<Transcriber>,
    private val choice: () -> String,
    capture: PcmCapture,
    vocabulary: () -> List<String>,
    scope: CoroutineScope,
    log: (String) -> Unit = {},
) : SpeechRecognition {
    private val utterances =
        UtteranceRecognition(
            transcriber = { current() ?: error("no transcriber chosen") },
            capture = capture,
            vocabulary = vocabulary,
            scope = scope,
            log = log,
        )

    private fun current(): Transcriber? = transcribers().firstOrNull { it.id == choice() }

    private fun active(): SpeechRecognition = if (current() != null) utterances else phone
    private var lastEngine: SpeechRecognition? = null

    override val available: Boolean get() = active().available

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
        val selected = active()
        if (lastEngine !== selected) lastEngine?.stop()
        lastEngine = selected
        selected.listenWithLevel(languageTag, onLevel, onPartial, onResult)
    }

    override fun stop() {
        lastEngine = null
        utterances.stop()
        phone.stop()
    }

    companion object {
        const val PHONE = "phone"
    }
}
