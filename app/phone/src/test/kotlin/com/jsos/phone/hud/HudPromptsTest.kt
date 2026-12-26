package com.jsos.phone.hud

import com.jsos.core.hud.document.ListPanel
import com.jsos.core.openclaw.ApprovalKind
import com.jsos.core.openclaw.PendingApproval
import com.jsos.core.openclaw.PendingQuestion
import com.jsos.core.openclaw.QuestionItem
import com.jsos.core.openclaw.QuestionOption
import com.jsos.core.protocol.HudInputKinds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class HudPromptsTest {
    // These unit tests drive the current card directly. Router tests exercise the real display binding.
    private fun HudPrompts.handle(kind: String): Boolean = handle(kind) { _, _ -> true }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val waiting = MutableStateFlow<List<PendingApproval>>(emptyList())
    private val asked = MutableStateFlow<List<PendingQuestion>>(emptyList())
    private val calls = CopyOnWriteArrayList<String>()

    /** What the gateway says to the next decision or answer; null takes it. */
    private var refusal: String? = null
    private var connection = "core" to "glasses"
    private var micFree = true
    private lateinit var reply: (String?, String?) -> Unit
    private val prompts =
        HudPrompts(
            approvals = waiting,
            questions = asked,
            decide = { id, decision ->
                calls += "decide $id $decision"
                refusal
            },
            answer = { id, answers ->
                calls += "answer $id $answers"
                refusal
            },
            cancel = { id ->
                calls += "cancel $id"
                refusal
            },
            voiceConnection = { connection },
            onSpeak = { callback ->
                reply = callback
                calls += "listen"
                micFree
            },
            onStopSpeaking = { calls += "stop listening" },
            scope = scope,
        )

    @Test
    fun localPhoneChoicesNeedAMarkAndExpireWithoutReachingTheGateway() {
        var now = 0L
        var connected = true
        val chooser = LocalHudChoices(scope) { now }
        val calls = mutableListOf<Int>()
        fun offer(): String {
            assertTrue(chooser.show("Telefon?", listOf("Mobil", "Festnetz"), { connected }) { calls.add(it) })
            return checkNotNull(chooser.question.value).id
        }
        val first = offer()
        val second = offer()
        chooser.accept(first, mapOf(first to listOf("Mobil")))
        assertTrue(calls.isEmpty())
        chooser.accept(second, mapOf(second to listOf("Festnetz")))
        chooser.accept(second, mapOf(second to listOf("Festnetz")))
        assertEquals(listOf(1), calls)
        val old = offer()
        now += 45_001
        chooser.accept(old, mapOf(old to listOf("Mobil")))
        val stale = offer()
        connected = false
        chooser.accept(stale, mapOf(stale to listOf("Festnetz")))
        assertEquals(listOf(1), calls)
        assertNull(chooser.question.value)
    }

    @Test
    fun localCallCardCannotConfirmByDoubleTapAlone() = runBlocking<Unit> {
        val id = "local-call-test"
        asked.value = listOf(PendingQuestion(id, listOf(QuestionItem(id, "Anruf", "Nummer?",
            listOf(QuestionOption("Mobil"), QuestionOption("Festnetz")))), expiresAtMs = later))
        prompts.handle(HudInputKinds.BACK)
        assertTrue(calls.isEmpty())
        assertTrue(card().lines.any { it.contains("Antwort") })
        prompts.handle(HudInputKinds.NEWEST)
        prompts.handle(HudInputKinds.NEWER)
        prompts.handle(HudInputKinds.BACK)
        assertTrue(calls.isEmpty())
        prompts.handle(HudInputKinds.NEWEST)
        prompts.handle(HudInputKinds.BACK)
        withTimeout(2_000) { while (calls.isEmpty()) delay(10) }
        assertTrue(calls.single().contains("Festnetz"))
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private val later = System.currentTimeMillis() + 600_000

    private fun exec(
        id: String = "e1",
        decisions: List<String> = listOf("allow-once", "allow-always", "deny"),
    ) = PendingApproval(
        id = id,
        kind = ApprovalKind.EXEC,
        command = "git push origin main",
        cwd = "/work/demo",
        host = "gateway",
        agentId = "review",
        warning = "Pushes to the remote",
        decisions = decisions,
        expiresAtMs = later,
    )

    private fun question(
        id: String = "q1",
        multi: Boolean = false,
        secret: Boolean = false,
    ) = PendingQuestion(
        id = id,
        questions =
            listOf(
                QuestionItem(
                    questionId = "color",
                    header = "Colour",
                    question = "Which colour?",
                    options = listOf(QuestionOption("Green"), QuestionOption("Blue", "Like the sky")),
                    multiSelect = multi,
                    isOther = true,
                    isSecret = secret,
                ),
                QuestionItem(
                    questionId = "size",
                    header = "Size",
                    question = "How big?",
                    options = listOf(QuestionOption("Small"), QuestionOption("Large")),
                ),
            ),
        expiresAtMs = later,
    )

    private fun card(): ListPanel = prompts.current()!!

    private fun selected(): String =
        card()
            .rows
            .single { it.selected }
            .primary

    private suspend fun awaitCall(prefix: String): String =
        withTimeout(5_000) {
            while (calls.none { it.startsWith(prefix) }) delay(10)
            calls.last { it.startsWith(prefix) }
        }

    private suspend fun awaitCard(predicate: (ListPanel?) -> Boolean): ListPanel? =
        withTimeout(5_000) {
            while (!predicate(prompts.current())) delay(10)
            prompts.current()
        }

    @Test
    fun cutDetailsOnlyOfferDenialOnHud() {
        waiting.value = listOf(exec().copy(
            requiresPhone = true, detail = "Info", detailTruncated = true,
            description = "More", descriptionTruncated = true,
            decisions = listOf("deny"),
        ))
        assertEquals(listOf("DENY"), card().rows.map { it.primary })
        assertTrue(card().lines.any { it.contains("phone") })
        assertTrue(card().lines.any { it == "Info…" })
        assertTrue(card().lines.any { it == "More…" })
    }

    @Test
    fun `no card, no gestures taken`() {
        assertNull(prompts.current())
        assertFalse(prompts.active)
        assertFalse(prompts.handle(HudInputKinds.NEWEST))
    }

    @Test
    fun `an approval opens on DENY and shows what the agent wants to run`() {
        waiting.value = listOf(exec())

        val card = card()
        assertEquals("EXEC APPROVAL", card.title)
        assertTrue(card.alert)
        // Allow always is never offered on the glasses.
        assertEquals(listOf("ALLOW ONCE", "DENY"), card.rows.map { it.primary })
        assertEquals("DENY", selected())
        assertEquals("AGENT review  HOST gateway", card.lines[0])
        assertTrue(card.lines.contains("$ git push origin main"))
        assertTrue(card.lines.contains("CWD /work/demo"))
        assertTrue(card.lines.contains("! Pushes to the remote"))
        assertTrue(card.lines.last().startsWith("UNTIL "))
        assertEquals("SWIPE select  TAP confirm  2xTAP deny", card.hint)
    }

    @Test
    fun `swipes choose, a tap sends the choice, a refusal stays on the card`() =
        runBlocking<Unit> {
            waiting.value = listOf(exec())
            refusal = "Already resolved"

            assertTrue(prompts.handle(HudInputKinds.OLDER))
            assertEquals("ALLOW ONCE", selected())
            // At the top it stays.
            prompts.handle(HudInputKinds.OLDER)
            assertEquals("ALLOW ONCE", selected())

            prompts.handle(HudInputKinds.NEWEST)
            assertEquals("decide e1 allow-once", awaitCall("decide"))
            val refused = awaitCard { it?.lines?.any { line -> line.startsWith("ERROR") } == true }!!
            assertTrue(refused.lines.contains("ERROR Already resolved"))
            assertEquals("SWIPE select  TAP confirm  2xTAP deny", refused.hint)
        }

    @Test
    fun `a double tap denies at once, a hold does nothing, and the next card opens fresh`() =
        runBlocking<Unit> {
            prompts.start()
            waiting.value = listOf(exec("e1"), exec("e2", decisions = listOf("deny")))
            prompts.handle(HudInputKinds.OLDER)

            prompts.handle(HudInputKinds.VOICE)
            assertTrue(calls.none { it.startsWith("decide") })
            prompts.handle(HudInputKinds.BACK)
            assertEquals("decide e1 deny", awaitCall("decide"))

            // The gateway's event takes it away; the next one opens on its own DENY.
            waiting.value = listOf(exec("e2", decisions = listOf("deny")))
            val next = awaitCard { it?.rows?.size == 1 }!!
            assertEquals(listOf("DENY"), next.rows.map { it.primary })
            assertTrue(next.rows.single().selected)
        }

    @Test
    fun `an approval comes before a question`() {
        asked.value = listOf(question())
        waiting.value = listOf(exec())

        assertEquals("EXEC APPROVAL", card().title)
        waiting.value = emptyList()
        assertEquals("COLOUR 1/2", card().title)
    }

    @Test
    fun `a question is marked, taken with the double tap, and all answers go out at the end`() =
        runBlocking<Unit> {
            asked.value = listOf(question())

            val first = card()
            assertEquals(listOf("Green", "Blue", "Eigene Antwort"), first.rows.map { it.primary })
            assertEquals("Which colour?", first.lines[0])
            assertEquals("Wischen · Tippen wählt · 2× weiter · Halten bricht ab", first.hint)

            // Changing the selected option is still the same page. Confirming it opens the next.
            val start = prompts.currentPage()!!
            prompts.handle(HudInputKinds.NEWER)
            assertEquals(start.step, prompts.currentPage()!!.step)
            prompts.handle(HudInputKinds.MENU)
            val nextPage = prompts.currentPage()!!
            assertEquals(start.id, nextPage.id)
            assertEquals(start.step + 1, nextPage.step)
            val second = nextPage.panel
            assertEquals("SIZE 2/2", second.title)
            assertEquals("Wischen · Tippen wählt · 2× senden · Halten bricht ab", second.hint)

            prompts.handle(HudInputKinds.NEWEST)
            assertEquals("*", card().rows[0].mark)
            prompts.handle(HudInputKinds.MENU)
            assertEquals("answer q1 {color=[Blue], size=[Small]}", awaitCall("answer"))
        }

    @Test
    fun `several answers can be marked where the question takes several`() =
        runBlocking<Unit> {
            asked.value = listOf(question(multi = true))

            prompts.handle(HudInputKinds.NEWEST)
            prompts.handle(HudInputKinds.NEWER)
            prompts.handle(HudInputKinds.NEWEST)
            assertEquals(listOf("*", "*"), card().rows.take(2).map { it.mark })
            // Again: unmarked.
            prompts.handle(HudInputKinds.NEWEST)
            assertEquals(listOf("*", ""), card().rows.take(2).map { it.mark })
            prompts.handle(HudInputKinds.MENU)
            prompts.handle(HudInputKinds.MENU)
            assertEquals("answer q1 {color=[Green], size=[Small]}", awaitCall("answer"))
        }

    @Test
    fun `OTHER has the phone listen, the words become the answer, a tap stops listening`() =
        runBlocking<Unit> {
            asked.value = listOf(question())
            repeat(2) { prompts.handle(HudInputKinds.NEWER) }

            prompts.handle(HudInputKinds.NEWEST)
            assertEquals("listen", calls.last())
            assertEquals("Ich höre zu …", card().rows.last().secondary)
            assertEquals("Tippen beendet das Diktat", card().hint)
            // Swipes wait while it listens.
            prompts.handle(HudInputKinds.OLDER)
            assertEquals("Eigene Antwort", selected())

            reply("  Purple  ", null)
            assertEquals("Purple", card().rows.last().secondary)
            assertEquals("*", card().rows.last().mark)
            reply("more", null)
            assertEquals("Purple", card().rows.last().secondary)

            // Once more, then stopped by a tap.
            prompts.handle(HudInputKinds.NEWEST)
            prompts.handle(HudInputKinds.NEWEST)
            assertEquals("stop listening", calls.last())
            assertTrue(card().lines.contains("Diktat abgebrochen"))

            prompts.handle(HudInputKinds.MENU)
            prompts.handle(HudInputKinds.NEWEST)
            prompts.handle(HudInputKinds.MENU)
            assertEquals("answer q1 {color=[Purple], size=[Small]}", awaitCall("answer"))
        }

    @Test
    fun `a secret is never shown, a busy microphone and nothing heard are said`() {
        asked.value = listOf(question(secret = true))
        repeat(2) { prompts.handle(HudInputKinds.NEWER) }

        micFree = false
        prompts.handle(HudInputKinds.NEWEST)
        assertTrue(card().lines.contains("Mikrofon nicht verfügbar"))

        micFree = true
        prompts.handle(HudInputKinds.NEWEST)
        reply(null, null)
        assertTrue(card().lines.contains("Nichts verstanden"))

        prompts.handle(HudInputKinds.NEWEST)
        reply("open sesame", null)
        assertEquals("****", card().rows.last().secondary)
    }

    @Test
    fun `browsing after marking does not replace the answer`() = runBlocking<Unit> {
        asked.value = listOf(question())
        prompts.handle(HudInputKinds.NEWEST)
        repeat(2) { prompts.handle(HudInputKinds.NEWER) }
        assertEquals("Eigene Antwort", selected())
        prompts.handle(HudInputKinds.MENU)
        prompts.handle(HudInputKinds.MENU)
        assertEquals("answer q1 {color=[Green], size=[Small]}", awaitCall("answer"))
        assertFalse("listen" in calls)
    }

    @Test
    fun `browsing after dictating preserves the wearer's own answer`() = runBlocking<Unit> {
        asked.value = listOf(question())
        repeat(2) { prompts.handle(HudInputKinds.NEWER) }
        prompts.handle(HudInputKinds.NEWEST)
        reply("Purple", null)
        prompts.handle(HudInputKinds.OLDER)
        prompts.handle(HudInputKinds.MENU)
        prompts.handle(HudInputKinds.MENU)
        assertEquals("answer q1 {color=[Purple], size=[Small]}", awaitCall("answer"))
    }

    @Test
    fun `a replaced card and an earlier microphone attempt cannot answer the current card`() {
        asked.value = listOf(question())
        repeat(2) { prompts.handle(HudInputKinds.NEWER) }
        prompts.handle(HudInputKinds.NEWEST)
        val first = reply

        asked.value = listOf(question(id = "q2"))
        first("Wrong card", null)
        repeat(2) { prompts.handle(HudInputKinds.NEWER) }
        prompts.handle(HudInputKinds.NEWEST)
        val second = reply
        prompts.handle(HudInputKinds.NEWEST)
        prompts.handle(HudInputKinds.NEWEST)
        first("Wrong card", null)
        second("Old capture", null)
        assertEquals("Ich höre zu …", card().rows.last().secondary)
        reply("Current answer", null)
        assertEquals("Current answer", card().rows.last().secondary)
    }

    @Test
    fun `dictation begun on an earlier glasses connection or expired card is discarded`() {
        asked.value = listOf(question())
        repeat(2) { prompts.handle(HudInputKinds.NEWER) }
        prompts.handle(HudInputKinds.NEWEST)
        connection = "new core" to "new glasses"
        reply("Old link", null)
        assertEquals("", card().rows.last().mark)
        assertTrue(card().lines.contains("Diktat verworfen"))

        prompts.handle(HudInputKinds.NEWEST)
        asked.value = listOf(question().copy(expiresAtMs = 1))
        reply("Late answer", null)
        assertEquals("", card().rows.last().mark)
        assertTrue(card().lines.contains("Diktat verworfen"))
    }

    @Test
    fun `a hold cancels the question, a double tap on an empty OTHER listens`() =
        runBlocking<Unit> {
            asked.value = listOf(question())
            repeat(2) { prompts.handle(HudInputKinds.NEWER) }
            prompts.handle(HudInputKinds.MENU)
            assertEquals("listen", calls.last())
            prompts.handle(HudInputKinds.VOICE)
            assertEquals("stop listening", calls.last())

            prompts.handle(HudInputKinds.VOICE)
            assertEquals("cancel q1", awaitCall("cancel"))
        }

    @Test
    fun `a card that goes while the phone listens stops the listening`() =
        runBlocking<Unit> {
            prompts.start()
            asked.value = listOf(question())
            repeat(2) { prompts.handle(HudInputKinds.NEWER) }
            prompts.handle(HudInputKinds.NEWEST)

            asked.value = emptyList()
            awaitCall("stop listening")
            assertNull(prompts.current())
        }
}
