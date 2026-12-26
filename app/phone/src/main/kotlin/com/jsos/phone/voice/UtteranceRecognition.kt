package com.jsos.phone.voice

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Recognition of one utterance by a [Transcriber]: the microphone until the speaker stops (the
 * glasses' microphone while Core routes to them), then the whole utterance to the recogniser with
 * the vocabulary, then [TranscriptGuard]. No silent fallback to another recogniser: when the
 * chosen one fails, the wearer hears why and speaks again (the user: accuracy first).
 */
class UtteranceRecognition(
    private val transcriber: () -> Transcriber,
    private val capture: PcmCapture,
    private val vocabulary: () -> List<String>,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
) : SpeechRecognition {
    private val turn = AtomicInteger()
    private val manualEnd = AtomicReference<(() -> Boolean)?>(null)
    override fun finishDraft(): Boolean = manualEnd.getAndSet(null)?.invoke() ?: false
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
    ) = record(languageTag, onLevel, onPartial, onResult, dictation = false)

    override fun dictate(
        languageTag: String?,
        onLevel: ((Float?) -> Unit)?,
        onPartial: (String) -> Unit,
        onResult: (SpeechResult) -> Unit,
    ) = record(languageTag, onLevel, onPartial, onResult, dictation = true)

    private fun record(
        languageTag: String?,
        onLevel: ((Float?) -> Unit)?,
        onPartial: (String) -> Unit,
        onResult: (SpeechResult) -> Unit,
        dictation: Boolean,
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
        val detector = UtteranceDetector(dictation)
        // The duration limit also bounds the queued PCM if a recogniser is slow.
        val parts = Channel<UtteranceDetector.Step>(Channel.UNLIMITED)
        val recognized = AtomicReference("")
        var reported = false
        var ended = false

        fun finish(result: SpeechResult) {
            if (turn.compareAndSet(mine, mine + 1)) {
                manualEnd.set(null)
                parts.close()
                endMeter()
                capture.stop()
                onResult(result)
            }
        }

        job = scope.launch {
            val words = vocabulary()
            val language = transcriptionLanguage(languageTag)
            val passage = mutableListOf<String>()
            var missingWords = false
            for (step in parts) {
                val utterance = when (step) {
                    is UtteranceDetector.Step.Segment -> step.utterance
                    is UtteranceDetector.Step.Done -> step.utterance
                    else -> continue
                }
                if (utterance.pcm.isNotEmpty()) {
                    suspend fun attempt(): Transcript = try {
                        chosen.transcribe(utterance, language, words)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: java.io.IOException) {
                        Transcript.Failed("Network unavailable")
                    } catch (_: Exception) {
                        Transcript.Failed("${chosen.label} failed")
                    }
                    val outcome = try {
                        val first = attempt()
                        if (first is Transcript.Failed && dictation && turn.get() == mine &&
                            Regex("(?i)network|timeout|zeit|verbindung|busy|HTTP 5[0-9][0-9]").containsMatchIn(first.message)
                        ) {
                            kotlinx.coroutines.delay(750L)
                            if (turn.get() != mine) return@launch
                            attempt()
                        } else first
                    } finally {
                        utterance.pcm.fill(0)
                    }
                    if (turn.get() != mine) return@launch
                    log("recognition ${chosen.id}: ${utterance.durationMs} ms -> ${outcome::class.simpleName}")
                    when (outcome) {
                        is Transcript.Text -> {
                            val clean = TranscriptGuard.clean(outcome.text, words)
                            if (clean == null) missingWords = true else passage += clean
                        }
                        Transcript.NoSpeech -> missingWords = true
                        is Transcript.Failed -> {
                            val draft = passage.joinToString(" ")
                            finish(if (draft.isBlank()) SpeechResult.Error(outcome.message)
                                else SpeechResult.Text(draft, requiresConfirmation = true))
                            return@launch
                        }
                    }
                }
                val text = passage.joinToString(" ")
                recognized.set(text)
                if (step is UtteranceDetector.Step.Done) {
                    finish(if (text.isBlank()) SpeechResult.Empty
                        else SpeechResult.Text(text, requiresConfirmation = step.atLimit || missingWords))
                    return@launch
                }
                if (text.isNotBlank()) onPartial(text)
            }
        }
        if (dictation) manualEnd.set {
            synchronized(detector) {
                if (turn.get() != mine || ended) false else {
                    ended = true
                    endMeter()
                    capture.stop()
                    parts.trySend(detector.finishDraft()).isSuccess
                }
            }
        }
        val started = capture.start(
            onFrame = { frame ->
                synchronized(detector) {
                    if (turn.get() != mine || ended) return@synchronized
                    val step = detector.feed(frame)
                    onLevel?.invoke(SpeechMicLevel.pcm16(detector.frameRms))
                    when (step) {
                        UtteranceDetector.Step.Waiting -> Unit
                        UtteranceDetector.Step.Speaking -> if (!reported) {
                            reported = true
                            onPartial(HEARING)
                        }
                        UtteranceDetector.Step.NoSpeech -> finish(SpeechResult.Empty)
                        UtteranceDetector.Step.TooLong -> finish(SpeechResult.Error("That was longer than 45 seconds."))
                        is UtteranceDetector.Step.Segment -> parts.trySend(step)
                        is UtteranceDetector.Step.Done -> {
                            ended = true
                            endMeter()
                            capture.stop()
                            parts.trySend(step)
                        }
                    }
                }
            },
            onFailed = { problem ->
                val draft = recognized.get()
                finish(if (draft.isBlank()) SpeechResult.Error(problem)
                    else SpeechResult.Text(draft, requiresConfirmation = true))
            },
        )
        if (!started) finish(SpeechResult.Error("The microphone could not be opened."))
    }

    override fun stop() {
        turn.incrementAndGet()
        manualEnd.set(null)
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

    override fun dictate(
        languageTag: String?,
        onLevel: ((Float?) -> Unit)?,
        onPartial: (String) -> Unit,
        onResult: (SpeechResult) -> Unit,
    ) {
        val selected = active()
        if (lastEngine !== selected) lastEngine?.stop()
        lastEngine = selected
        selected.dictate(languageTag, onLevel, onPartial, onResult)
    }

    override fun finishDraft(): Boolean = lastEngine?.finishDraft() == true

    override fun stop() {
        lastEngine = null
        utterances.stop()
        phone.stop()
    }

    companion object {
        const val PHONE = "phone"
    }
}
