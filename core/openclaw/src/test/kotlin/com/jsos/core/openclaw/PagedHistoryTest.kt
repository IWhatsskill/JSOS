package com.jsos.core.openclaw

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.*

class PagedHistoryTest {
    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = OpenClawClient(
        identity = DeviceIdentity.fromSeed(ByteArray(32) { it.toByte() }, InMemoryIdentityStore()),
        scope = scope,
    )
    private val reads = CopyOnWriteArrayList<JsonObject>()

    @AfterEach fun cleanup() { client.close(); scope.cancel(); gateway.close() }

    private fun entry(n: Int, role: String = "assistant", text: String = "row-$n") = buildJsonObject {
        put("role", role)
        put("id", "id-$n")
        put("content", text)
        put("timestamp", 1_700_000_000_000L + n / 2)
    }

    private fun page(rows: List<JsonObject>, cursor: String? = null, offset: Int? = null,
                     transcript: String = "chat-1", reset: Boolean = false) =
        FakeGateway.PluginAnswer.Ok(buildJsonObject {
            put("sessionId", transcript)
            put("messages", JsonArray(rows))
            if (cursor != null) put("olderCursor", cursor)
            if (offset != null) put("nextOffset", offset)
            if (reset) put("windowReset", true)
            put("hasMore", cursor != null || offset != null)
        })

    private suspend fun connect(read: (JsonObject) -> FakeGateway.PluginAnswer) {
        gateway.historyOverride = { args -> val input = requireNotNull(args); reads += input; read(input) }
        client.connect(gateway.start())
        withTimeout(5_000) {
            client.connectionState.first { it is ConnectionState.Connected }
            client.hasOlderHistory.first { it }
        }
    }

    @Test fun moreThanOneThousandRowsKeepTheirIdsWhenTheTailRefreshes() = runBlocking<Unit> {
        var top = 1_207
        connect { args ->
            val end = args.string("cursor")?.toInt() ?: top
            val start = (end - 50).coerceAtLeast(0)
            page((start until end).map { entry(it, text = "same") }, start.takeIf { it > 0 }?.toString())
        }
        val tail = client.messages.value.map { it.id }
        var turns = 0
        while (client.hasOlderHistory.value) {
            assertTrue(++turns < 30)
            assertTrue(client.loadMoreHistory().prepended > 0)
        }
        val all = client.messages.value
        assertEquals(1_207, all.size)
        assertEquals((0 until top).map { "id-$it" }, all.map { it.gatewayMessageId })
        assertEquals(1_207, all.distinctBy { it.id }.size)
        assertEquals(tail, all.takeLast(50).map { it.id })
        assertTrue(reads.all { it.int("limit") == 50 && "offset" !in it })
        top++
        client.loadHistory()
        assertEquals(all.map { it.id }, client.messages.value.dropLast(1).map { it.id })
        assertEquals("id-1207", client.messages.value.last().gatewayMessageId)
        assertFalse(client.hasOlderHistory.value)
        assertTrue(gateway.chatSends.isEmpty())
    }

    @Test fun reconnectBridgesSeveralMissingPagesWithoutDroppingTheReadingPosition() = runBlocking<Unit> {
        var top = 117
        connect { args ->
            val end = args.string("cursor")?.toInt() ?: top
            val start = (end - 50).coerceAtLeast(0)
            val rows = (start until end).map { entry(it) }
            page(rows + rows.last(), start.takeIf { it > 0 }?.toString())
        }
        client.loadMoreHistory()
        val anchored = client.messages.value.map { it.id }
        top += 129
        client.loadHistory()
        assertEquals(anchored, client.messages.value.take(100).map { it.id })
        assertEquals(MoreHistory(17, false), client.loadMoreHistory())
        assertEquals((0 until top).map { "row-$it" }, client.messages.value.map { it.content })
        assertTrue(gateway.chatSends.isEmpty())
    }

    @Test fun partialPagesSkipToolsAndDoNotDuplicateOverlappingIds() = runBlocking<Unit> {
        connect { args ->
            when (args.string("cursor")) {
                null -> page(listOf(entry(5)), "before-five")
                "before-five" -> page(listOf(entry(4, "tool")), "empty")
                "empty" -> page(emptyList(), "start")
                else -> page(listOf(entry(1), entry(2), entry(2), entry(5)))
            }
        }
        assertEquals(MoreHistory(2, false), client.loadMoreHistory())
        assertEquals(listOf("row-1", "row-2", "row-5"), client.messages.value.map { it.content })
        assertFalse(client.hasOlderHistory.value)
    }

    @Test fun cursorWithoutHasMoreAndOffsetOnlyServersAreSupported() = runBlocking<Unit> {
        connect { args ->
            when (args.int("offset")) {
                null -> page(listOf(entry(3)), offset = 1)
                1 -> FakeGateway.PluginAnswer.Ok(buildJsonObject {
                    put("messages", JsonArray(listOf(entry(2))))
                    put("olderCursor", "first")
                })
                else -> error("invalid offset")
            }.let { if (args.string("cursor") == "first") page(listOf(entry(1))) else it }
        }
        assertEquals(MoreHistory(1, true), client.loadMoreHistory())
        assertEquals(MoreHistory(1, false), client.loadMoreHistory())
        assertEquals(listOf("row-1", "row-2", "row-3"), client.messages.value.map { it.content })
        assertTrue(reads.none { "cursor" in it && "offset" in it })
    }

    @Test fun singleFlightAndStaleResponseAfterSwitchingAwayAndBack() = runBlocking<Unit> {
        val hold = CountDownLatch(1)
        connect { args ->
            if ("cursor" !in args) page(listOf(entry(5)), "slow") else {
                hold.await(4, TimeUnit.SECONDS)
                page(listOf(entry(1)))
            }
        }
        try {
            val read = async { client.loadMoreHistory() }
            withTimeout(3_000) { while (reads.none { it.string("cursor") == "slow" }) delay(10) }
            assertEquals(0, client.loadMoreHistory().prepended)
            val key = requireNotNull(client.currentSessionKey.value)
            client.switchSession("agent:example:new", loadHistory = false)
            client.switchSession(key, loadHistory = false)
            client.appendLocalMessage(Role.User, "new selection")
            hold.countDown()
            assertEquals(0, read.await().prepended)
            assertEquals(listOf("new selection"), client.messages.value.map { it.content })
            assertEquals(1, reads.count { it.string("cursor") == "slow" })
        } finally { hold.countDown() }
    }

    @Test fun retriesKeepTheEdgeAndServerResetDropsTheOldTranscript() = runBlocking<Unit> {
        var failures = 1
        var reset = false
        connect { args ->
            when {
                reset -> page(listOf(entry(20)), transcript = "other")
                "cursor" !in args -> page(listOf(entry(5)), "older")
                failures-- > 0 -> FakeGateway.PluginAnswer.Fail("UNAVAILABLE", "offline fixture")
                else -> page(listOf(entry(1)))
            }
        }
        assertEquals(MoreHistory(0, true), client.loadMoreHistory())
        assertTrue(client.hasOlderHistory.value)
        assertEquals(MoreHistory(1, false), client.loadMoreHistory())
        assertEquals(2, client.messages.value.size)
        reset = true
        client.loadHistory()
        assertEquals(listOf("row-20"), client.messages.value.map { it.content })
        assertFalse(client.hasOlderHistory.value)
    }
}
