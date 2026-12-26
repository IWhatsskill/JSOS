package com.jsos.phone.core

import com.jsos.phone.hud.DictationMeter
import com.jsos.phone.hud.MeterTurn
import com.jsos.phone.voice.SpeechRecognition
import com.jsos.phone.voice.SpeechResult
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Bind a glasses dictation to the recipient that opened the microphone. */
internal class HudDictationCapture(private val speech: SpeechRecognition, private val meter: DictationMeter = DictationMeter()) {
    private val meterTurn = AtomicReference<MeterTurn?>(null)
    private val generation = AtomicLong()

    fun listen(
        language: String?,
        questionReply: ((String?, String?) -> Unit)?,
        meterChat: Boolean = false,
        meterOwner: AttachmentOwner? = null,
        onChatPartial: (String) -> Unit,
        onFinished: () -> Unit,
        onChatResult: (SpeechResult) -> Unit,
        onQuestionLevel: ((Float) -> Unit)? = null,
    ) {
        val turn = generation.incrementAndGet()
        val token = if (meterChat && questionReply == null) meter.begin(meterOwner, "hud") else null
        meter.end(meterTurn.getAndSet(token))
        val receiveLevel: ((Float?) -> Unit)? = when {
            token != null -> { sample -> meter.accept(token, sample) }
            questionReply != null && onQuestionLevel != null -> { sample ->
                if (sample != null && sample.isFinite() && generation.get() == turn) onQuestionLevel(sample)
            }
            else -> null
        }
        val partial: (String) -> Unit = { words ->
            if (questionReply == null && generation.get() == turn) onChatPartial(words)
        }
        val finished: (SpeechResult) -> Unit = { result ->
            if (generation.compareAndSet(turn, turn + 1)) {
                meterTurn.compareAndSet(token, null)
                meter.end(token)
                onFinished()
                if (questionReply == null) {
                    onChatResult(result)
                } else {
                    when (result) {
                        is SpeechResult.Text -> questionReply(result.text, null)
                        SpeechResult.Empty -> questionReply(null, null)
                        is SpeechResult.Error -> questionReply(null, "Diktat fehlgeschlagen: ${result.message}")
                    }
                }
            }
        }
        if (questionReply == null) speech.dictate(language, receiveLevel, partial, finished)
        else speech.listenWithLevel(language, receiveLevel, partial, finished)
    }

    fun finishDraft(): Boolean = speech.finishDraft()

    fun stop() {
        generation.incrementAndGet()
        meter.end(meterTurn.getAndSet(null))
        speech.stop()
    }
}
