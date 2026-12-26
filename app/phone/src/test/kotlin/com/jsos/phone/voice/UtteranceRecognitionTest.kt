package com.jsos.phone.voice

import com.jsos.phone.audio.GlassesAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin

class UtteranceRecognitionTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() = scope.cancel()

    private fun frame(amplitude: Int): ByteArray {
        val buffer = ByteBuffer.allocate(Utterance.FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        repeat(Utterance.FRAME_BYTES / 2) { i ->
            buffer.putShort((amplitude * sin(2 * PI * 200 * i / Utterance.SAMPLE_RATE)).toInt().toShort())
        }
        return buffer.array()
    }

    /** Plays a short sentence: quiet, speech, quiet - on the caller's thread, as fast as it can. */
    private inner class Speaker : PcmCapture {
        var stops = 0

        override fun start(
            onFrame: (ByteArray) -> Unit,
            onFailed: (String) -> Unit,
        ): Boolean {
            (List(20) { frame(40) } + List(40) { frame(4_000) } + List(60) { frame(40) }).forEach(onFrame)
            return true
        }

        override fun stop() {
            stops++
        }
    }

    private class Scripted(
        private val outcome: Transcript,
        private val problem: String? = null,
    ) : Transcriber {
        override val id = "scripted"
        override val label = "SCRIPTED"
        val heard = CopyOnWriteArrayList<Pair<String, List<String>>>()

        override fun unavailable() = problem

        override suspend fun transcribe(
            utterance: Utterance,
            language: String,
            vocabulary: List<String>,
        ): Transcript {
            heard += language to vocabulary
            return outcome
        }
    }

    @Test
    fun meterUsesRealFramesAndEndsBeforeTranscription() {
        val levels = mutableListOf<Float?>()
        val finished = CountDownLatch(1)
        val engine = UtteranceRecognition({ Scripted(Transcript.Text("Antwort")) }, Speaker(), { emptyList() }, scope)
        engine.listenWithLevel("de-DE", onLevel = { levels += it }) { finished.countDown() }
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        assertEquals(0f, levels.first())
        assertTrue(levels.filterNotNull().any { it > .5f })
        assertNull(levels.last())
        assertEquals(1, levels.count { it == null })
    }

    private fun recognize(
        transcriber: Transcriber,
        capture: PcmCapture = Speaker(),
        partials: MutableList<String> = mutableListOf(),
    ): SpeechResult {
        val latch = CountDownLatch(1)
        var result: SpeechResult? = null
        UtteranceRecognition({ transcriber }, capture, { listOf("Assist", "Review", "Workspace") }, scope)
            .listen("de-DE", onPartial = { partials += it }) {
                result = it
                latch.countDown()
            }
        assertTrue(latch.await(5, TimeUnit.SECONDS))
        return result!!
    }

    @Test
    fun `the whole sentence goes to the recogniser with the language and the words, the text comes back`() {
        val transcriber = Scripted(Transcript.Text("Assist, mach das Licht an."))
        val partials = mutableListOf<String>()
        assertEquals(SpeechResult.Text("Assist, mach das Licht an."), recognize(transcriber, partials = partials))
        assertEquals(listOf("de" to listOf("Assist", "Review", "Workspace")), transcriber.heard)
        assertEquals(listOf(UtteranceRecognition.HEARING), partials)
    }

    @Test
    fun finishInNoiseRetriesOnlyAnOfflineRecordingAndRequiresReview() {
        lateinit var feed: (ByteArray) -> Unit
        val capture = object : PcmCapture {
            override fun start(onFrame: (ByteArray) -> Unit, onFailed: (String) -> Unit): Boolean {
                feed = onFrame
                return true
            }
            override fun stop() = Unit
        }
        var calls = 0
        var buffer: ByteArray? = null
        val service = object : Transcriber {
            override val id = "test"
            override val label = "test"
            override fun unavailable(): String? = null
            override suspend fun transcribe(utterance: Utterance, language: String, vocabulary: List<String>): Transcript {
                buffer = utterance.pcm
                if (++calls == 1) throw java.io.IOException()
                return Transcript.Text("Bitte nur als Entwurf")
            }
        }
        val engine = UtteranceRecognition({ service }, capture, { emptyList() }, scope)
        val done = CountDownLatch(1)
        var outcome: SpeechResult? = null
        engine.dictate("de", null, {}) { outcome = it; done.countDown() }
        repeat(75) { feed(frame(4_000)) }
        assertTrue(engine.finishDraft())
        assertTrue(!engine.finishDraft())
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(SpeechResult.Text("Bitte nur als Entwurf", requiresConfirmation = true), outcome)
        assertEquals(2, calls)
        assertTrue(checkNotNull(buffer).all { it == 0.toByte() })
    }

    @Test
    fun longDictationShowsCompletedWordsButOnlyFinalizesAfterTheLastPause() {
        lateinit var feed: (ByteArray) -> Unit
        val capture = object : PcmCapture {
            override fun start(onFrame: (ByteArray) -> Unit, onFailed: (String) -> Unit): Boolean {
                feed = onFrame
                return true
            }
            override fun stop() = Unit
        }
        val firstPreview = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val partials = CopyOnWriteArrayList<String>()
        val transcripts = listOf("Der erste Teil.", "Der zweite Teil.").iterator()
        val transcriber = object : Transcriber {
            override val id = "scripted"
            override val label = "SCRIPTED"
            override fun unavailable(): String? = null
            override suspend fun transcribe(utterance: Utterance, language: String, vocabulary: List<String>) =
                Transcript.Text(transcripts.next())
        }
        val engine = UtteranceRecognition({ transcriber }, capture, { emptyList() }, scope)
        var result: SpeechResult? = null

        engine.dictate("de", onLevel = null, onPartial = {
            if (it != UtteranceRecognition.HEARING) {
                partials += it
                firstPreview.countDown()
            }
        }) {
            result = it
            finished.countDown()
        }
        val loud = frame(4_000)
        val quiet = frame(40)
        repeat(420) { feed(loud) }
        repeat(50) { feed(quiet) }
        assertTrue(firstPreview.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("Der erste Teil."), partials.toList())
        assertEquals(1L, finished.count)

        repeat(80) { feed(loud) }
        repeat(120) { feed(quiet) }
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        assertEquals(SpeechResult.Text("Der erste Teil. Der zweite Teil."), result)
    }

    @Test
    fun `invented sentences are nothing heard, failures say why, a missing key does not listen`() {
        assertEquals(SpeechResult.Empty, recognize(Scripted(Transcript.Text("Untertitel im Auftrag des ZDF"))))
        assertEquals(
            SpeechResult.Error("OpenAI refused (HTTP 401)"),
            recognize(Scripted(Transcript.Failed("OpenAI refused (HTTP 401)"))),
        )
        val speaker = Speaker()
        val keyless = Scripted(Transcript.Text("x"), problem = "OpenAI needs its key (Settings, Voice).")
        assertEquals(SpeechResult.Error("OpenAI needs its key (Settings, Voice)."), recognize(keyless, speaker))
        assertTrue(keyless.heard.isEmpty())
    }

    @Test
    fun `a capture that cannot hear through the glasses says so and nothing is recognised`() {
        val transcriber = Scripted(Transcript.Text("x"))
        val deaf =
            object : PcmCapture {
                override fun start(
                    onFrame: (ByteArray) -> Unit,
                    onFailed: (String) -> Unit,
                ): Boolean {
                    Thread { onFailed(GlassesAudio.MIC_MISSING) }.start()
                    return true
                }

                override fun stop() = Unit
            }
        assertEquals(SpeechResult.Error(GlassesAudio.MIC_MISSING), recognize(transcriber, deaf))
        assertTrue(transcriber.heard.isEmpty())
    }

    @Test
    fun `the choice decides who listens, an unknown one is the phone`() {
        val phone = FakeSpeechRecognition()
        val transcriber = Scripted(Transcript.Text("Hallo"))
        var choice = "scripted"
        val chosen =
            ChosenSpeechRecognition(phone, { listOf(transcriber) }, { choice }, Speaker(), { emptyList() }, scope)
        val latch = CountDownLatch(1)
        chosen.listen("de-DE") { latch.countDown() }
        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertEquals(1, transcriber.heard.size)
        assertEquals(0, phone.languages.size)

        choice = "gone"
        chosen.listen("de-DE") {}
        assertEquals(1, phone.languages.size)
    }
}
