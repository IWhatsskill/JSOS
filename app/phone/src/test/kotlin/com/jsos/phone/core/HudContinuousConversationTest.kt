package com.jsos.phone.core

import com.jsos.phone.voice.SpeechResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HudContinuousConversationTest {
    @Test
    fun `multiple text turns send in sequence after a quiet interval`() = runTest {
        val spoken = ArrayDeque(listOf(SpeechResult.Empty, SpeechResult.Text(" Erstens "), SpeechResult.Text("Zweitens")))
        val sent = mutableListOf<String>()
        runHudContinuousConversation(
            stillCurrent = { true },
            listen = { spoken.removeFirstOrNull() },
            ask = { sent += it; HudConversationResult.Continue },
            draft = { error("Unexpected draft") },
            reportError = { error(it) },
        )
        assertEquals(listOf("Erstens", "Zweitens"), sent)
    }

    @Test
    fun `capture waits for the full spoken reply and STOP cancels the next capture`() = runTest {
        val replyEnded = CompletableDeferred<Unit>()
        var captureCount = 0
        var captureClosed = false
        val conversation = launch {
            runHudContinuousConversation(
                stillCurrent = { true },
                listen = {
                    if (++captureCount == 1) SpeechResult.Text("Erstens")
                    else try { awaitCancellation() } finally { captureClosed = true }
                },
                ask = { replyEnded.await(); HudConversationResult.Continue },
                draft = { error("Unexpected draft") },
                reportError = { error(it) },
            )
        }
        runCurrent()
        assertEquals(1, captureCount)
        replyEnded.complete(Unit)
        runCurrent()
        assertEquals(2, captureCount)
        conversation.cancelAndJoin()
        assertEquals(true, captureClosed)
    }

    @Test
    fun `a chat change during capture never sends to the newly selected chat`() = runTest {
        var current = true
        runHudContinuousConversation(
            stillCurrent = { current },
            listen = { current = false; SpeechResult.Text("Nur für den alten Chat") },
            ask = { error("Unexpected send") },
            draft = { error("Unexpected draft") },
            reportError = { error(it) },
        )
    }

    @Test
    fun `partial long speech that needs confirmation stays a draft`() = runTest {
        val drafts = mutableListOf<String>()
        runHudContinuousConversation(
            stillCurrent = { true },
            listen = { SpeechResult.Text("Langer Satz", requiresConfirmation = true) },
            ask = { error("Unexpected send") },
            draft = { drafts += it },
            reportError = { error(it) },
        )
        assertEquals(listOf("Langer Satz"), drafts)
    }
    @Test fun pauseResumeLongAnswerAndChangeOfOwner() = runTest {
        val gate = kotlinx.coroutines.flow.MutableStateFlow(listeningGate(true, true, false))
        val reasons = mutableListOf<ListeningEnd>()
        var starts = 0
        var live = 0
        val job = launch {
            guardListening(gate, { reasons.add(it) }) {
                starts++
                live++
                try { awaitCancellation() } finally { live-- }
            }
        }
        runCurrent()
        testScheduler.advanceTimeBy(360_000)
        assertEquals(1, live)
        gate.value = listeningGate(true, true, true)
        runCurrent()
        assertEquals(0, live)
        gate.value = ListeningGate.OPEN
        runCurrent()
        gate.value = listeningGate(true, false, false)
        runCurrent()
        assertEquals(0, live)
        testScheduler.advanceTimeBy(10_000)
        gate.value = ListeningGate.OPEN
        runCurrent()
        assertEquals(3, starts)
        assertEquals(1, live)
        gate.value = listeningGate(false, true, false)
        runCurrent()
        assertEquals(listOf(ListeningEnd.CHANGED), reasons)
        assertEquals(0, live)
        job.cancelAndJoin()
    }

    @Test fun longLinkLossEndsWithoutAnyFurtherCapture() = runTest {
        val end = CompletableDeferred<ListeningEnd>()
        val gate = kotlinx.coroutines.flow.MutableStateFlow(ListeningGate.LINK)
        val job = launch { guardListening(gate, { end.complete(it) }) { error("mic") } }
        testScheduler.advanceTimeBy(30_001)
        assertEquals(ListeningEnd.LINK, end.await())
        job.cancelAndJoin()
    }
}
