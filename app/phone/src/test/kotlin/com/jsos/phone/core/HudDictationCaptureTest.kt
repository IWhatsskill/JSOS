package com.jsos.phone.core

import com.jsos.phone.hud.DictationMeter
import com.jsos.phone.voice.SpeechRecognition
import com.jsos.phone.voice.SpeechResult
import org.junit.Assert.assertEquals
import org.junit.Test

class HudDictationCaptureTest {
    private class Microphone : SpeechRecognition {
        lateinit var partial: (String) -> Unit
        lateinit var result: (SpeechResult) -> Unit
        var level: ((Float?) -> Unit)? = null
        override val available = true

        override fun listen(languageTag: String?, onPartial: (String) -> Unit, onResult: (SpeechResult) -> Unit) {
            partial = onPartial
            result = onResult
        }

        override fun listenWithLevel(languageTag: String?, onLevel: ((Float?) -> Unit)?, onPartial: (String) -> Unit, onResult: (SpeechResult) -> Unit) {
            level = onLevel
            listen(languageTag, onPartial, onResult)
        }
        override fun stop() = Unit
    }

    private val mic = Microphone()
    private val meter = DictationMeter { 120L }
    private val capture = HudDictationCapture(mic, meter)
    private val chat = mutableListOf<String>()
    private var finished = 0

    private fun listen(reply: ((String?, String?) -> Unit)? = null) {
        capture.listen(
            null,
            questionReply = reply,
            meterChat = true,
            meterOwner = AttachmentOwner("gateway", "chat"),
            onChatPartial = { chat += it },
            onFinished = { finished++ },
            onChatResult = { chat += (it as SpeechResult.Text).text },
        )
    }

    @Test
    fun `only the current normal chat can publish a microphone level`() {
        listen()
        val late = checkNotNull(mic.level)
        late(0.7f)
        assertEquals(0.7f, meter.reading.value?.level)
        capture.stop()
        listen { _, _ -> }
        assertEquals(null, mic.level)
        late(1f)
        assertEquals(null, meter.activeTurn.value)
        assertEquals(null, meter.reading.value)
    }

    @Test
    fun `an opted-in question receives valid levels only while it owns capture`() {
        val levels = mutableListOf<Float>()
        val replies = mutableListOf<String?>()
        capture.listen(
            null,
            questionReply = { words, _ -> replies += words },
            meterChat = true,
            meterOwner = AttachmentOwner("gateway", "chat"),
            onChatPartial = { chat += it },
            onFinished = { finished++ },
            onChatResult = { error("question text entered chat") },
            onQuestionLevel = { levels += it },
        )
        val oldLevel = checkNotNull(mic.level)
        oldLevel(null)
        oldLevel(Float.NaN)
        oldLevel(0f)
        mic.partial("private partial")
        oldLevel(0.7f)
        assertEquals(listOf(0f, 0.7f), levels)
        assertEquals(null, meter.activeTurn.value)

        mic.result(SpeechResult.Empty)
        oldLevel(0.9f)
        listen()
        oldLevel(1f)
        assertEquals(listOf(0f, 0.7f), levels)
        assertEquals(listOf<String?>(null), replies)
        assertEquals(emptyList<String>(), chat)
    }

    @Test
    fun `a question keeps its own speech destination even after its card disappears`() {
        val replies = mutableListOf<String?>()
        listen { words, _ -> replies += words }
        mic.partial("private partial")
        mic.result(SpeechResult.Text("private reply"))
        mic.result(SpeechResult.Text("second callback"))

        assertEquals(emptyList<String>(), chat)
        assertEquals(listOf("private reply"), replies)
        assertEquals(1, finished)
    }

    @Test
    fun `stopped question cannot publish a result to the next chat dictation`() {
        listen { _, _ -> error("cancelled question got an answer") }
        val latePartial = mic.partial
        val lateResult = mic.result
        capture.stop()
        listen()
        latePartial("abandoned")
        lateResult(SpeechResult.Text("abandoned"))
        assertEquals(0, finished)

        mic.partial("new partial")
        mic.result(SpeechResult.Text("new message"))
        assertEquals(listOf("new partial", "new message"), chat)
        assertEquals(1, finished)
    }
}
