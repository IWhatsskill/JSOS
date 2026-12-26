package com.jsos.core.openclaw

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveChatSyncTest {
    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = OpenClawClient(
        identity = DeviceIdentity.fromSeed(ByteArray(32) { it.toByte() }, InMemoryIdentityStore()),
        scope = scope,
        requestTimeoutMs = 2_000,
    )
    private val first = row("initial", 1)
    private val next = row("updated", 2)
    private val reads = AtomicInteger()

    private fun row(id: String, time: Long, role: String = "assistant") =
        JsonObject(FakeGateway.historyMessage(role, id, time) + buildJsonObject { put("id", id) })

    @AfterEach
    fun close() {
        client.close()
        scope.cancel()
        gateway.close()
    }

    private fun answer(vararg rows: JsonObject) = FakeGateway.PluginAnswer.Ok(
        buildJsonObject { putJsonArray("messages") { rows.forEach { add(it) } } },
    )

    private suspend fun connect() {
        gateway.history = listOf(first)
        client.connect(gateway.start())
        withTimeout(5_000) { client.messages.first { it.singleOrNull()?.content == "initial" } }
    }

    private fun changed(id: String, session: String = gateway.mainSessionKey) {
        gateway.pushEvent(Events.SESSIONS_CHANGED, buildJsonObject {
            put("sessionKey", session)
            put("phase", "message")
            put("messageId", id)
        })
    }

    private fun committed(message: JsonObject) {
        gateway.pushEvent(Events.SESSION_MESSAGE, buildJsonObject {
            put("sessionKey", gateway.mainSessionKey)
            put("messageId", message.string("id"))
            put("message", message)
        })
    }

    private suspend fun expectOnce(id: String) {
        val rows = withTimeout(4_000) { client.messages.first { items -> items.any { it.content == id } } }
        assertEquals(1, rows.count { it.content == id })
        assertTrue(gateway.chatSends.isEmpty())
        assertTrue(gateway.chatAborts.isEmpty())
    }

    @Test
    fun changedWithIdWithoutCompanionEvent() = runBlocking<Unit> {
        connect()
        gateway.history = listOf(first, next)
        changed("updated")
        expectOnce("updated")
    }

    @Test
    fun externalQuestionVisibleBeforeAnswer() = runBlocking<Unit> {
        connect()
        val user = row("other-device", 2, "user")
        gateway.history = listOf(first, user)
        committed(user)
        expectOnce("other-device")
    }

    @Test
    fun stalePageAndTemporaryFailureRecoverWithoutAnotherSignal() = runBlocking<Unit> {
        connect()
        gateway.historyOverride = {
            when (reads.incrementAndGet()) {
                1 -> answer(first)
                2 -> FakeGateway.PluginAnswer.Fail("UNAVAILABLE", "fixture")
                else -> answer(first, next)
            }
        }
        committed(next)
        expectOnce("updated")
        assertEquals(3, reads.get())
    }

    @Test
    fun subscriptionRecoversAfterThirdRejectionAndCatchesUp() = runBlocking<Unit> {
        val attempts = AtomicInteger()
        gateway.subscriptionOverride = {
            if (attempts.incrementAndGet() <= 3) FakeGateway.PluginAnswer.Fail("UNAVAILABLE", "fixture")
            else FakeGateway.PluginAnswer.Ok(buildJsonObject { put("subscribed", true) })
        }
        connect()
        gateway.history = listOf(first, next)
        withTimeout(9_000) { while (attempts.get() < 4) delay(30) }
        expectOnce("updated")
    }

    @Test
    fun duplicateHintsCoalesceAndDoNotPoll() = runBlocking<Unit> {
        connect()
        gateway.historyOverride = { reads.incrementAndGet(); answer(first, next) }
        repeat(5) { changed("updated") }
        committed(next)
        expectOnce("updated")
        delay(1250)
        assertEquals(1, reads.get())
        assertEquals(1, client.messages.value.count { it.content == "updated" })
    }

    @Test
    fun foregroundRecoversMissedEventWithoutPolling() = runBlocking<Unit> {
        connect()
        gateway.historyOverride = { reads.incrementAndGet(); answer(first, next) }
        client.chatVisible()
        client.chatVisible()
        expectOnce("updated")
        delay(700)
        assertEquals(1, reads.get())
    }

    @Test
    fun committedReplyWaitsForLocalStreamWithoutDuplicatingOrLosingTheTail() = runBlocking<Unit> {
        connect()
        assertTrue(client.sendMessage("local question"))
        gateway.pushChatEvent("run-1", "delta", "stage one")
        withTimeout(5_000) { client.messages.first { it.any { row -> row.content == "stage one" } } }
        gateway.historyOverride = {
            reads.incrementAndGet()
            answer(first, row("local question", 2, "user"), row("final response", 3), row("side note", 4))
        }
        changed("side note")
        delay(350)
        assertEquals("stage one", client.messages.value.last().content)
        gateway.pushChatEvent("run-1", "final", "final response")
        val end = withTimeout(4_000) { client.messages.first { it.lastOrNull()?.content == "side note" } }
        assertEquals(1, end.count { it.content == "final response" })
        assertEquals(1, gateway.chatSends.size)
        assertTrue(gateway.chatAborts.isEmpty())
    }

    @Test
    fun permanentSubscriptionRefusalDoesNotSpin() = runBlocking<Unit> {
        val attempts = AtomicInteger()
        gateway.subscriptionOverride = {
            attempts.incrementAndGet()
            FakeGateway.PluginAnswer.Fail("FORBIDDEN", "not allowed")
        }
        connect()
        delay(1100)
        assertEquals(1, attempts.get())
    }

    @Test
    fun staleHistoryDoesNotEraseANewerCommittedReply() = runBlocking<Unit> {
        connect()
        gateway.historyOverride = { reads.incrementAndGet(); answer(first, next) }
        changed("updated")
        expectOnce("updated")
        gateway.historyOverride = {
            if (reads.incrementAndGet() == 2) answer(first)
            else answer(first, next, row("last", 3))
        }
        changed("last")
        withTimeout(2_000) { while (reads.get() < 2) delay(10) }
        delay(100)
        assertEquals("updated", client.messages.value.last().content)
        expectOnce("last")
    }

    @Test
    fun oldChatCannotReplaceTheSelectionAfterSwitch() = runBlocking<Unit> {
        connect()
        gateway.historyOverride = { reads.incrementAndGet(); answer(first, next) }
        client.switchSession("agent:lab:other", loadHistory = false)
        committed(next)
        changed("updated")
        delay(600)
        assertEquals(0, reads.get())
        assertTrue(client.messages.value.isEmpty())
    }
}
