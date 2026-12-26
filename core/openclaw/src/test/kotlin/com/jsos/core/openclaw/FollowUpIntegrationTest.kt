package com.jsos.core.openclaw

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.putJsonArray
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FollowUpIntegrationTest {
    private lateinit var gateway: FakeGateway
    private lateinit var scope: CoroutineScope
    private lateinit var store: InMemoryIdentityStore
    private lateinit var identity: DeviceIdentity
    private val savedSessions = java.util.concurrent.ConcurrentHashMap<String, String>()
    private lateinit var client: OpenClawClient

    @BeforeEach
    fun setUp() {
        gateway = FakeGateway()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        store = InMemoryIdentityStore()
        identity = DeviceIdentity.fromSeed(ByteArray(32) { it.toByte() }, store)
        client =
            OpenClawClient(
                identity = identity,
                scope = scope,
                readLastSession = { savedSessions[it] },
                saveLastSession = { route, key -> savedSessions[route] = key },
                backoff = ReconnectBackoff(baseMs = 20, maxMs = 40, random = Random(1)),
                clock = { 1_700_000_000_000L },
                requestTimeoutMs = 3_000,
            )
    }

    @AfterEach
    fun tearDown() {
        client.close()
        scope.cancel()
        gateway.close()
    }

    private suspend fun awaitConnected(): ConnectionState.Connected =
        withTimeout(
            5_000,
        ) { client.connectionState.first { it is ConnectionState.Connected } as ConnectionState.Connected }

    private suspend fun awaitRequest(method: String): JsonObject =
        withTimeout(5_000) {
            var found: JsonObject? = null
            while (found == null) {
                val next = gateway.requests.receive()
                if (next.string("method") == method) found = next
            }
            found
        }


    private suspend fun startFirst() {
        client.connect(gateway.start())
        awaitConnected()
        client.loadHistory()
        assertTrue(client.sendMessage("First"))
        gateway.pushChatEvent("run-1", "delta", "part")
        withTimeout(3_000) { client.messages.first { it.any { m -> m.content == "part" } } }
    }

    private suspend fun sendNext(body: String = "Next") = client.sendMessage(
        body, localMessageId = null, queueMode = ChatQueueMode.FollowUp,
    )

    private suspend fun awaitText(text: String) {
        withTimeout(3_000) { client.messages.first { rows -> rows.any { it.content == text } } }
    }

    @Test
    fun legacyRefreshAndReconnectKeepPendingTextWithoutResending() = runBlocking<Unit> {
        startFirst()
        assertTrue(sendNext())
        gateway.pushChatEvent("run-1", "final", "one")
        awaitText("one")
        gateway.history = listOf(FakeGateway.historyMessage("user", "First", 1), FakeGateway.historyMessage("assistant", "one", 2))
        client.loadHistory()
        assertEquals(1, client.messages.value.count { it.content == "Next" })
        gateway.enqueueUpgrade()
        gateway.closeLatest()
        withTimeout(5_000) { client.connectionState.first { it !is ConnectionState.Connected } }
        awaitConnected()
        client.loadHistory()
        assertEquals(1, client.messages.value.count { it.content == "Next" })
        gateway.pushChatEvent("run-2", "final", "two")
        awaitText("two")
        assertEquals(listOf("First", "one", "Next", "two"), client.messages.value.map { it.content })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test
    fun earlySecondFinalAndReplayCannotReplaceFirstAnswer() = runBlocking<Unit> {
        startFirst()
        assertTrue(sendNext())
        gateway.pushChatEvent("run-2", "final", "two")
        gateway.pushChatEvent("run-1", "final", "one")
        awaitText("one")
        awaitText("two")
        gateway.pushChatEvent("run-2", "final", "two")
        gateway.pushChatEvent("run-1", "final", "one")
        awaitRequest(Methods.CHAT_SEND)
        delay(100)
        assertEquals(listOf("First", "one", "Next", "two"), client.messages.value.map { it.content })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun consumedInputAfterAbortRequiresConfirmationAndCanStillFinish() = runBlocking<Unit> {
        startFirst()
        assertTrue(sendNext())
        gateway.historyOverride = { history(consumed = true) }
        client.loadHistory()
        assertEquals(FollowUpState.Processing, nextRow().followUp)
        gateway.pushChatEvent("run-1", "aborted", "")
        withTimeout(3_000) { client.agentActivity.first { it == AgentActivity.Ready } }
        assertEquals(FollowUpState.Checking, nextRow().followUp)
        client.loadHistory()
        assertEquals(FollowUpState.Checking, nextRow().followUp)
        assertFalse(sendNext())
        gateway.pushChatEvent("run-2", "final", "two")
        awaitText("two")
        assertEquals(FollowUpState.Answered, nextRow().followUp)
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun abortBeforeReceiptKeepsTheNextInputAndNeverResendsIt() = runBlocking<Unit> {
        startFirst()
        assertTrue(sendNext())
        gateway.historyOverride = { history(state = "queued") }
        gateway.pushChatEvent("run-1", "aborted", "")
        withTimeout(3_000) { client.agentActivity.first { it == AgentActivity.Ready } }
        client.loadHistory()
        assertEquals(FollowUpState.Queued, nextRow().followUp)
        gateway.historyOverride = { history(consumed = true) }
        client.loadHistory()
        assertEquals(FollowUpState.Checking, nextRow().followUp)
        gateway.historyOverride = { history(consumed = true, acknowledgedAnswer = true) }
        client.loadHistory()
        assertEquals(FollowUpState.Answered, nextRow().followUp)
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun exactSlashStopIsNotAQueuedQuestion() = runBlocking<Unit> {
        startFirst()
        assertTrue(client.sendSlashCommand(" /StOp ", queueMode = client.composerQueueMode()))
        assertEquals(1, gateway.chatSends.size)
        assertEquals("run-1", gateway.chatAborts.single().string("runId"))
        assertTrue(client.messages.value.none { it.content.equals("/stop", ignoreCase = true) })
    }

    @Test fun delayedStopNeverCancelsANewerRunOrAnotherChat() = runBlocking<Unit> {
        startFirst()
        val route = client.currentGatewayFingerprint
        val session = client.currentSessionKey.value
        val stamp = client.selectionStamp
        val target = client.stoppableRunId
        gateway.pushChatEvent("run-1", "final", "one")
        withTimeout(3_000) { client.agentActivity.first { it == AgentActivity.Ready } }
        assertTrue(client.sendMessage("Second"))
        assertFalse(client.stopCurrentRun(route, session, stamp, target))
        assertFalse(client.sendSlashCommand("/stop", expectedSelection = stamp, expectedStopRun = target))
        assertFalse(client.sendSlashCommand("/stop", expectedSelection = stamp, expectedStopRun = null))
        assertEquals("run-2", client.stoppableRunId)
        client.switchSession("agent:demo:other", loadHistory = false)
        assertFalse(client.sendSlashCommand("/stop", expectedGateway = route, expectedSession = session, expectedSelection = stamp))
        assertTrue(gateway.chatAborts.isEmpty())
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun idleSlashStopWithNoStreamIsNotANewTurn() = runBlocking<Unit> {
        client.connect(gateway.start())
        awaitConnected()
        client.loadHistory()
        gateway.acknowledgeChatSend = false
        val stop = async { client.sendSlashCommand("/stop", queueMode = ChatQueueMode.FollowUp) }
        val id = awaitRequest(Methods.CHAT_SEND).string("id")
        gateway.pushRaw("""{"type":"res","id":"$id","ok":true,"payload":{"ok":true,"aborted":true,"runIds":["elsewhere"]}}""")
        assertTrue(stop.await())
        assertFalse(gateway.chatSends.single().containsKey("queueMode"))
        assertEquals(AgentActivity.Ready, client.agentActivity.value)
        assertTrue(client.messages.value.isEmpty())
        assertTrue(gateway.chatAborts.isEmpty())
    }

    @Test fun ordinaryFollowUpSurvivesAStopAndSteerNeverAborts() = runBlocking<Unit> {
        startFirst()
        assertTrue(client.sendMessage("Correction", localMessageId = null, queueMode = ChatQueueMode.Steer))
        assertTrue(sendNext())
        assertTrue(gateway.chatAborts.isEmpty())
        assertTrue(client.stopCurrentRun(client.currentGatewayFingerprint, client.currentSessionKey.value, client.selectionStamp))
        gateway.pushChatEvent("run-3", "delta", "part of next")
        gateway.pushChatEvent("run-1", "aborted", "")
        gateway.pushChatEvent("run-3", "final", "next answer")
        awaitText("next answer")
        assertEquals(FollowUpState.Answered, nextRow().followUp)
        assertEquals(1, client.messages.value.count { it.content == "next answer" })
        assertEquals(listOf(null, "steer", "followup"), gateway.chatSends.map { it.string("queueMode") })
        assertEquals("run-1", gateway.chatAborts.single().string("runId"))
    }

    @Test fun restartDoesNotResurrectAnInterruptedInputAsActive() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val config = startWithDisk(disk)
        assertTrue(sendNext())
        gateway.historyOverride = { history(consumed = true) }
        client.loadHistory()
        gateway.pushChatEvent("run-1", "aborted", "")
        withTimeout(3_000) { client.agentActivity.first { it == AgentActivity.Ready } }
        restart(disk, config)
        assertEquals(FollowUpState.Checking, nextRow().followUp)
        gateway.historyOverride = { history(consumed = true, acknowledgedAnswer = true) }
        client.loadHistory()
        assertEquals(FollowUpState.Answered, nextRow().followUp)
        assertEquals(2, gateway.chatSends.size)
    }

    private fun history(
        state: String? = null,
        consumed: Boolean = false,
        acknowledgedAnswer: Boolean = false,
        legacy: Boolean = false,
    ) = FakeGateway.PluginAnswer.Ok(buildJsonObject {
        putJsonArray("messages") {
            add(FakeGateway.historyMessage("user", "First", 1))
            add(FakeGateway.historyMessage("assistant", "one", 2))
            if (consumed) add(buildJsonObject {
                put("role", "user")
                put("content", "Next")
                put("timestamp", 3)
                if (!legacy) put("id", "event-2")
            })
            if (acknowledgedAnswer) add(buildJsonObject {
                put("role", "assistant")
                put("content", "two")
                put("timestamp", 4)
                if (!legacy) put("runId", "run-2")
            })
        }
        if (state != null) putJsonObject("pendingInputs") {
            putJsonArray("items") {
                add(buildJsonObject {
                    put("runId", "run-2")
                    put("state", state)
                })
            }
        }
        if (!legacy) putJsonArray("inputReceipts") {
            add(buildJsonObject {
                put("runId", "run-2")
                put("state", if (consumed) "consumed" else "pending")
                if (consumed) put("consumedByEventId", "event-2")
            })
        }
    })

    private suspend fun firstThenQueued() {
        startFirst()
        assertTrue(sendNext())
        gateway.pushChatEvent("run-1", "final", "one")
        awaitText("one")
        withTimeout(3_000) { client.agentActivity.first { it == AgentActivity.Ready } }
    }

    private fun nextRow() = client.messages.value.single { it.content == "Next" }

    @Test fun receiptsBelongToAnInputAndNeverCountAsTheAnswer() = runBlocking<Unit> {
        firstThenQueued()
        val local = nextRow().id
        val seen = CopyOnWriteArrayList<String>()
        gateway.historyOverride = { args ->
            seen.add(args.arrayOrNull("inputRunIds")?.singleOrNull()?.jsonPrimitive?.content.orEmpty())
            history(state = "queued")
        }
        client.loadHistory()
        assertEquals("run-2", seen.last())
        assertEquals(FollowUpState.Queued, nextRow().followUp)
        gateway.historyOverride = { history(consumed = true) }
        client.loadHistory()
        assertEquals(local, nextRow().id)
        assertEquals(FollowUpState.Processing, nextRow().followUp)
        assertEquals(0, client.messages.value.count { it.content == "two" })
        gateway.historyOverride = { history(consumed = true, acknowledgedAnswer = true) }
        client.loadHistory()
        assertEquals(FollowUpState.Answered, nextRow().followUp)
        gateway.pushChatEvent("run-2", "final", "two")
        client.loadHistory()
        assertEquals(listOf("First", "one", "Next", "two"), client.messages.value.map { it.content })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun olderGatewayRejectsReceiptFieldOnlyHistoryIsRetried() = runBlocking<Unit> {
        firstThenQueued()
        val asked = CopyOnWriteArrayList<Boolean>()
        gateway.historyOverride = { args ->
            val withIds = args?.containsKey("inputRunIds") == true
            asked.add(withIds)
            if (withIds) FakeGateway.PluginAnswer.Fail("INVALID_REQUEST", "unknown inputRunIds")
            else history(legacy = true)
        }
        client.loadHistory()
        client.loadHistory()
        assertEquals(1, asked.count { it })
        assertTrue(asked.count { !it } >= 2)
        assertEquals("Next", nextRow().content)
        gateway.historyOverride = { history(consumed = true, acknowledgedAnswer = true, legacy = true) }
        client.loadHistory()
        assertEquals(listOf("First", "one", "Next", "two"), client.messages.value.map { it.content })
        assertEquals(FollowUpState.Answered, nextRow().followUp)
        gateway.pushChatEvent("run-2", "final", "two")
        delay(100)
        assertEquals(1, client.messages.value.count { it.content == "two" })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun cancelledInputStaysVisibleWithoutSubmittingAgain() = runBlocking<Unit> {
        firstThenQueued()
        gateway.historyOverride = { history(state = "cancelled") }
        client.loadHistory()
        assertEquals(FollowUpState.Failed, nextRow().followUp)
        client.loadHistory()
        assertEquals(2, gateway.chatSends.size)
        assertEquals(1, client.messages.value.count { it.content == "Next" })
    }

    @Test fun queuedInputNeverMovesToTheNextSession() = runBlocking<Unit> {
        firstThenQueued()
        val oldKey = requireNotNull(client.currentSessionKey.value)
        val seen = CopyOnWriteArrayList<Boolean>()
        gateway.historyOverride = { args ->
            if (args.string("sessionKey") != oldKey) seen.add(args?.containsKey("inputRunIds") == true)
            history(legacy = true)
        }
        client.switchSession("agent:demo:other", loadHistory = false)
        client.loadHistory()
        assertTrue(seen.isNotEmpty() && seen.none { it })
        assertTrue(client.messages.value.none { it.content == "Next" })
        client.switchSession(oldKey, loadHistory = false)
        client.loadHistory()
        assertEquals("Next", nextRow().content)
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun disconnectAfterWritingWithoutAckDoesNotRequeueAnUncertainSend() = runBlocking<Unit> {
        startFirst()
        gateway.acknowledgeChatSend = false
        gateway.enqueueUpgrade()
        val follow = async { sendNext() }
        withTimeout(3_000) { while (gateway.chatSends.size < 2) delay(10) }
        gateway.closeLatest()
        assertTrue(follow.await())
        withTimeout(5_000) { while (gateway.connections.size < 2) delay(10) }
        awaitConnected()
        client.loadHistory()
        assertEquals(FollowUpState.Checking, nextRow().followUp)
        assertEquals(2, gateway.chatSends.size)
        assertEquals(2, gateway.chatSends.map { it.string("idempotencyKey") }.distinct().size)
    }

    @Test fun repeatTapWhileWaitingDoesNotSubmitTheSameDraftTwice() = runBlocking<Unit> {
        startFirst()
        assertTrue(sendNext())
        assertFalse(sendNext())
        assertEquals(2, gateway.chatSends.size)
        assertEquals(1, client.messages.value.count { it.content == "Next" })
        assertTrue(sendNext("Different"))
        assertEquals(3, gateway.chatSends.size)
    }

    @Test fun questionSentBeforeFirstWordFollowsFirstReply() = runBlocking<Unit> {
        client.connect(gateway.start())
        awaitConnected()
        client.loadHistory()
        assertTrue(client.sendMessage("First"))
        assertTrue(sendNext())
        gateway.pushChatEvent("run-1", "final", "one")
        gateway.pushChatEvent("run-2", "final", "two")
        awaitText("two")
        assertEquals(listOf("First", "one", "Next", "two"), client.messages.value.map { it.content })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun historyOnlyCompletionAppearsWithoutSwitchingOrManualRefresh() = runBlocking<Unit> {
        firstThenQueued()
        gateway.historyOverride = { history(consumed = true, acknowledgedAnswer = true) }
        awaitText("two")
        assertEquals(FollowUpState.Answered, nextRow().followUp)
        assertEquals(listOf("First", "one", "Next", "two"), client.messages.value.map { it.content })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun earlyDeltasDoNotReplaceOrMixWithFirstStream() = runBlocking<Unit> {
        startFirst()
        assertTrue(sendNext())
        gateway.pushChatDelta("run-2", 1, "second")
        gateway.pushChatDelta("run-2", 2, " half")
        gateway.pushChatDelta("run-2", 2, " half")
        gateway.pushChatEvent("run-1", "delta", "part one")
        awaitText("part one")
        assertTrue(client.messages.value.none { it.content.contains("second") })
        gateway.pushChatEvent("run-1", "final", "one")
        awaitText("second half")
        gateway.pushChatEvent("run-2", "final", "second half complete")
        awaitText("second half complete")
        assertEquals(listOf("First", "one", "Next", "second half complete"), client.messages.value.map { it.content })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun previousIdenticalExchangeCannotSettleANewQuestion() = runBlocking<Unit> {
        gateway.history = listOf(FakeGateway.historyMessage("user", "Next", 1), FakeGateway.historyMessage("assistant", "old", 2))
        firstThenQueued()
        client.loadHistory()
        assertEquals(2, client.messages.value.count { it.content == "Next" })
        assertEquals(FollowUpState.Queued, client.messages.value.last { it.content == "Next" }.followUp)
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun rejectedFollowUpDoesNotBlockManualResubmission() = runBlocking<Unit> {
        startFirst()
        gateway.acknowledgeChatSend = false
        awaitRequest(Methods.CHAT_SEND)
        val rejected = async { sendNext() }
        val call = awaitRequest(Methods.CHAT_SEND)
        val id = call.string("id")
        gateway.pushRaw("""{"type":"res","id":"$id","ok":false,"error":{"code":"INVALID_REQUEST"}}""")
        assertFalse(rejected.await())
        assertTrue(client.messages.value.none { it.content == "Next" })
        gateway.acknowledgeChatSend = true
        assertTrue(sendNext())
        assertEquals(3, gateway.chatSends.size)
    }

    @Test fun reloadDuringSecondStreamCannotDuplicateOrOrphanItsFinal() = runBlocking<Unit> {
        firstThenQueued()
        gateway.pushChatEvent("run-2", "delta", "tw")
        awaitText("tw")
        gateway.historyOverride = { history(consumed = true, acknowledgedAnswer = true) }
        client.loadHistory()
        gateway.pushChatEvent("run-2", "final", "two")
        withTimeout(3_000) { client.agentActivity.first { it == AgentActivity.Ready } }
        assertEquals(listOf("First", "one", "Next", "two"), client.messages.value.map { it.content })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun replyToAQueuedQuestionDoesNotTriggerASecondSendAfterStop() = runBlocking<Unit> {
        startFirst()
        assertTrue(sendNext())
        assertTrue(client.stopCurrentRun(client.currentGatewayFingerprint, client.currentSessionKey.value, client.selectionStamp))
        assertEquals("run-1", awaitRequest(Methods.CHAT_ABORT).objectOrNull("params").string("runId"))
        gateway.pushChatEvent("run-1", "aborted", "")
        gateway.pushChatEvent("run-2", "final", "second")
        awaitText("second")
        assertEquals(1, client.messages.value.count { it.content == "second" })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun changingGatewaysDoesNotLeakInputOrSendItAgain() = runBlocking<Unit> {
        firstThenQueued()
        val team = FakeGateway()
        try {
            val requests = CopyOnWriteArrayList<JsonObject?>()
            team.historyOverride = { args ->
                requests.add(args)
                history(legacy = true)
            }
            client.connect(team.start())
            awaitConnected()
            client.loadHistory()
            assertTrue(requests.isNotEmpty())
            assertTrue(requests.none { it?.containsKey("inputRunIds") == true })
            assertTrue(client.messages.value.none { it.content == "Next" })
            assertTrue(team.chatSends.isEmpty())
            assertEquals(2, gateway.chatSends.size)
        } finally {
            client.disconnect()
            team.close()
        }
    }

    @Test fun sameWordsAreAllowedAgainAfterARealAnswer() = runBlocking<Unit> {
        firstThenQueued()
        gateway.pushChatEvent("run-2", "final", "two")
        awaitText("two")
        withTimeout(3_000) { client.agentActivity.first { it == AgentActivity.Ready } }
        assertTrue(client.sendMessage("Next"))
        assertEquals(3, gateway.chatSends.size)
        assertEquals(3, gateway.chatSends.map { it.string("idempotencyKey") }.distinct().size)
    }

    private class MemoryDisk : FollowUpStorage {
        val records = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
        @Volatile var failSave = false
        @Volatile var unreadable = false
        val writes = CopyOnWriteArrayList<String>()
        override fun read(bucket: String): ByteArray? {
            check(!unreadable)
            return records[bucket]?.copyOf()
        }

        override fun replace(bucket: String, data: ByteArray?) {
            check(!failSave)
            if (data == null) records.remove(bucket) else records[bucket] = data.copyOf()
            writes += if (data == null) "clear" else "save"
        }
    }

    private fun freshClient(disk: MemoryDisk, cookie: String = "") {
        client.close()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        client = OpenClawClient(
            identity = DeviceIdentity.fromSeed(ByteArray(32) { it.toByte() }, store),
            scope = scope,
            followUpStorage = disk,
            requestTimeoutMs = 3_000,
            handshakeHeaders = { if (cookie.isBlank()) emptyMap() else mapOf("Cookie" to cookie) },
        )
    }

    private suspend fun restart(disk: MemoryDisk, config: GatewayConfig, cookie: String = "") {
        freshClient(disk, cookie)
        gateway.enqueueUpgrade()
        client.connect(config)
        awaitConnected()
        client.loadHistory()
    }

    private suspend fun startWithDisk(disk: MemoryDisk, cookie: String = ""): GatewayConfig {
        if (cookie.isNotEmpty()) gateway.expectedToken = ""
        freshClient(disk, cookie)
        val config = gateway.start()
        client.connect(config)
        awaitConnected()
        client.loadHistory()
        assertTrue(client.sendMessage("First"))
        gateway.pushChatEvent("run-1", "delta", "part")
        awaitText("part")
        return config
    }

    // A version-one journal captured before an upgrade. No live gateway or user data.
    private val at2248 = 1_798_235_280_000L
    private fun minutesAfter(n: Int) = at2248 + n * 60_000L

    private suspend fun seedOldQueue(
        disk: MemoryDisk,
        stop: Boolean = true,
        pending: Boolean = true,
        consumed: Boolean = true,
    ): Pair<GatewayConfig, String> {
        val config = startWithDisk(disk)
        assertTrue(sendNext())
        val bucket = disk.records.keys.single()
        val key = requireNotNull(client.currentSessionKey.value)
        val rows = buildList {
            if (consumed) add(StoredFollowUp(key, "q", "r", "answer", "old", "Monitor", at2248, false, 0, "question-event"))
            if (stop) add(StoredFollowUp(key, "s", "s", "stop-a", "stop", "/stop", minutesAfter(2), false, 0, null))
            if (pending) add(StoredFollowUp(key, "p", "p", "later-a", "later", "Keep me", minutesAfter(41), false, 0, null))
        }
        assertEquals(true, FollowUpJournal(disk, scope) {}.write(bucket, rows).await())
        return config to bucket
    }

    private fun laterPage(
        includeOriginal: Boolean = false,
        state: String = "consumed",
        includePending: Boolean = true,
        matchedAnswer: Boolean = false,
    ) = FakeGateway.PluginAnswer.Ok(buildJsonObject {
        putJsonArray("messages") {
            if (includeOriginal) add(buildJsonObject {
                put("role", "user")
                put("content", "Monitor")
                put("id", "question-event")
                put("timestamp", at2248)
            })
            if (matchedAnswer) add(buildJsonObject {
                put("role", "assistant")
                put("content", "Previous answer")
                put("runId", "r")
                put("timestamp", minutesAfter(8))
            })
            add(FakeGateway.historyMessage("user", "New topic", minutesAfter(38)))
            add(FakeGateway.historyMessage("assistant", "Current answer", minutesAfter(40)))
        }
        putJsonArray("inputReceipts") {
            if (state.isNotEmpty()) add(buildJsonObject {
                put("runId", "r")
                put("state", state)
                if (state == "consumed") put("consumedByEventId", "question-event")
                if (state == "cancelled") put("cancelled", true)
            })
        }
        putJsonObject("pendingInputs") {
            putJsonArray("items") {
                if (includePending) add(buildJsonObject { put("runId", "p"); put("state", "queued") })
                if (state == "pending") add(buildJsonObject { put("runId", "r"); put("state", "queued") })
            }
        }
    })

    @Test fun upgradeKeepsThe2328AnswerLastAndNeverResendsThe2248Or2250Rows() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val (config, bucket) = seedOldQueue(disk, pending = false)
        val writesBefore = gateway.chatSends.size
        gateway.historyOverride = { laterPage(includePending = false) }
        restart(disk, config)
        repeat(2) {
            client.loadHistory()
            assertEquals(listOf("New topic", "Current answer"), client.messages.value.map { it.content })
        }
        withTimeout(3_000) { while (disk.read(bucket)?.decodeToString()?.contains("/stop") == true) delay(10) }
        restart(disk, config)
        assertEquals("Current answer", client.messages.value.last().content)
        assertTrue(client.messages.value.none { it.followUp != null })
        assertEquals(writesBefore, gateway.chatSends.size)
        assertTrue(gateway.chatAborts.isEmpty())
    }

    @Test fun upgradeRemovesOnlyTheLegacyStopEvenWithoutAReceiptOrAnotherChange() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val (config, bucket) = seedOldQueue(disk, consumed = false)
        restart(disk, config)
        assertEquals(listOf("Keep me"), client.messages.value.map { it.content })
        withTimeout(3_000) { while (disk.read(bucket)?.decodeToString()?.contains("/stop") == true) delay(10) }
        assertEquals(listOf("p"), FollowUpJournal(disk, scope) {}.load(bucket)?.map { it.run })
        assertTrue(gateway.chatAborts.isEmpty())
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun upgradePreservesRealQueueAcrossSessionChangeAndRestartAndSettlesOnce() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val (config, bucket) = seedOldQueue(disk)
        gateway.historyOverride = { laterPage() }
        restart(disk, config)
        val key = requireNotNull(client.currentSessionKey.value)
        client.switchSession("agent:demo:other", loadHistory = false)
        client.loadHistory()
        assertTrue(client.messages.value.none { it.followUp != null })
        client.switchSession(key, loadHistory = false)
        client.loadHistory()
        restart(disk, config)
        assertEquals(listOf("New topic", "Current answer", "Keep me"), client.messages.value.map { it.content })
        assertEquals(FollowUpState.Queued, client.messages.value.last().followUp)
        assertFalse(client.sendMessage("Keep me"))
        gateway.pushChatEvent("p", "final", "Delivered once")
        awaitText("Delivered once")
        gateway.pushChatEvent("p", "final", "Delivered once")
        withTimeout(3_000) {
            while (FollowUpJournal(disk, scope) {}.load(bucket).orEmpty().any { it.run == "p" }) delay(10)
        }
        assertEquals(1, client.messages.value.count { it.content == "Delivered once" })
        assertEquals(2, gateway.chatSends.size)
        assertTrue(gateway.chatAborts.isEmpty())
    }

    @Test fun originalInHistoryHasNoGhostBadgeAndLateAnswerStillFindsIt() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val (config, bucket) = seedOldQueue(disk, pending = false)
        gateway.historyOverride = { laterPage(includeOriginal = true) }
        restart(disk, config)
        assertEquals(listOf("Monitor", "New topic", "Current answer"), client.messages.value.map { it.content })
        assertEquals(null, client.messages.value.first().followUp)
        assertFalse(client.sendMessage("Monitor"))
        gateway.historyOverride = { laterPage(includeOriginal = true, matchedAnswer = true) }
        client.loadHistory()
        assertEquals(listOf("Monitor", "Previous answer", "New topic", "Current answer"), client.messages.value.map { it.content })
        withTimeout(3_000) { while (disk.records.containsKey(bucket)) delay(10) }
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun anOlderConfirmedPendingInputIsStillVisibleBeforeNewerHistory() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val (config, _) = seedOldQueue(disk)
        gateway.historyOverride = { laterPage(state = "pending") }
        restart(disk, config)
        assertEquals(listOf("Monitor", "New topic", "Current answer", "Keep me"), client.messages.value.map { it.content })
        assertEquals(FollowUpState.Queued, client.messages.value.first().followUp)
        assertFalse(client.sendMessage("Monitor"))
        assertFalse(client.sendMessage("Keep me"))
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun differentInputWithIdenticalTextMustNotCloseTheStoredQuestion() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val (config, _) = seedOldQueue(disk, pending = false)
        gateway.historyOverride = {
            FakeGateway.PluginAnswer.Ok(buildJsonObject {
                putJsonArray("messages") {
                    add(buildJsonObject {
                        put("role", "user")
                        put("id", "unrelated-event")
                        put("timestamp", minutesAfter(38))
                        put("content", "Monitor")
                    })
                    add(FakeGateway.historyMessage("assistant", "Unrelated answer", minutesAfter(40)))
                }
            })
        }
        restart(disk, config)
        assertEquals(listOf("Monitor", "Unrelated answer"), client.messages.value.map { it.content })
        assertTrue(client.messages.value.none { it.followUp != null })
        assertFalse(client.sendMessage("Monitor"))
        gateway.pushChatEvent("r", "final", "Original answer")
        awaitText("Original answer")
        client.loadHistory()
        assertEquals(1, client.messages.value.count { it.content == "Original answer" })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun olderLocalPendingRowDoesNotBlockHistoryPagingOrMoveToTheBottom() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val (config, _) = seedOldQueue(disk, pending = false)
        gateway.historyOverride = { laterPage(state = "pending", includePending = false) }
        restart(disk, config)
        gateway.historyOverride = null
        gateway.history = listOf(
            FakeGateway.historyMessage("assistant", "Previous", minutesAfter(-1)),
            FakeGateway.historyMessage("user", "New topic", minutesAfter(38)),
            FakeGateway.historyMessage("assistant", "Current answer", minutesAfter(40)),
        )
        assertEquals(1, client.loadMoreHistory().prepended)
        assertEquals(listOf("Previous", "Monitor", "New topic", "Current answer"), client.messages.value.map { it.content })
        assertEquals(FollowUpState.Queued, client.messages.value[1].followUp)
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun cancelledOutsideThePageIsClearedWithoutAReplay() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val (config, bucket) = seedOldQueue(disk, pending = false)
        gateway.historyOverride = { laterPage(state = "cancelled", includePending = false) }
        restart(disk, config)
        withTimeout(3_000) { while (disk.records.containsKey(bucket)) delay(10) }
        assertEquals(listOf("New topic", "Current answer"), client.messages.value.map { it.content })
        assertEquals(2, gateway.chatSends.size)
        assertTrue(gateway.chatAborts.isEmpty())
    }

    @Test fun anOldUnconfirmedRequestIsNeverDroppedOnAgeAlone() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val (config, bucket) = seedOldQueue(disk, consumed = false)
        gateway.history = listOf(
            FakeGateway.historyMessage("user", "Later", minutesAfter(5_000)),
            FakeGateway.historyMessage("assistant", "Reply", minutesAfter(5_001)),
        )
        restart(disk, config)
        assertEquals(listOf("Keep me", "Later", "Reply"), client.messages.value.map { it.content })
        assertEquals(FollowUpState.Checking, client.messages.value.first().followUp)
        assertFalse(client.sendMessage("Keep me"))
        assertEquals(listOf("p"), FollowUpJournal(disk, scope) {}.load(bucket)?.map { it.run })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun oldStopByItselfIsPurgedFromTheStoredJournal() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val (config, bucket) = seedOldQueue(disk, consumed = false, pending = false)
        restart(disk, config)
        withTimeout(3_000) { while (disk.records.containsKey(bucket)) delay(10) }
        assertTrue(client.messages.value.isEmpty())
        assertTrue(gateway.chatAborts.isEmpty())
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun restartRestoresPendingRunAndNeverSendsItAgain() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val config = startWithDisk(disk)
        assertTrue(sendNext())
        val originalId = nextRow().id
        assertEquals(1, disk.records.size)
        val probes = CopyOnWriteArrayList<String>()
        gateway.historyOverride = { args ->
            probes.add(args.arrayOrNull("inputRunIds")?.singleOrNull()?.jsonPrimitive?.content.orEmpty())
            history(state = "queued")
        }
        restart(disk, config)
        assertEquals(originalId, nextRow().id)
        assertEquals(FollowUpState.Queued, nextRow().followUp)
        assertTrue(probes.contains("run-2"))
        assertFalse(client.sendMessage("Next"))
        assertEquals(2, gateway.chatSends.size)
        gateway.pushChatEvent("run-2", "final", "two")
        awaitText("two")
        withTimeout(3_000) { while (disk.records.isNotEmpty()) delay(10) }
        assertEquals(FollowUpState.Answered, nextRow().followUp)
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun answerWhileOfflineSettlesOnFirstHistoryWithoutSending() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val config = startWithDisk(disk)
        assertTrue(sendNext())
        gateway.historyOverride = { history(consumed = true, acknowledgedAnswer = true) }
        restart(disk, config)
        assertEquals(listOf("First", "one", "Next", "two"), client.messages.value.map { it.content })
        withTimeout(3_000) { while (disk.records.isNotEmpty()) delay(10) }
        restart(disk, config)
        assertEquals(1, client.messages.value.count { it.content == "two" })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun processLossAfterSocketWriteButBeforeAckLeavesOnlyAnUncertainQuestion() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val config = startWithDisk(disk)
        gateway.acknowledgeChatSend = false
        val attempt = async { sendNext() }
        withTimeout(3_000) { while (gateway.chatSends.size < 2) delay(10) }
        // Capture exactly what existed when the server received the frame, with no ACK.
        val afterCrash = MemoryDisk().also { it.records.putAll(disk.records) }
        assertEquals(1, afterCrash.records.size)
        gateway.historyOverride = { history(legacy = true) }
        restart(afterCrash, config)
        attempt.join()
        assertEquals(FollowUpState.Checking, nextRow().followUp)
        assertFalse(client.sendMessage("Next"))
        assertEquals(2, gateway.chatSends.size)
        assertTrue(gateway.chatSends.all { it.containsKey("idempotencyKey") })
    }

    @Test fun teamRestartWithNoReceiptSupportDoesNotCrossAccounts() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val config = startWithDisk(disk, "account=A")
        assertTrue(sendNext())
        val seen = CopyOnWriteArrayList<Boolean>()
        gateway.historyOverride = { args ->
            val withIds = args?.containsKey("inputRunIds") == true
            seen += withIds
            if (withIds) FakeGateway.PluginAnswer.Fail("INVALID_REQUEST", "unknown field")
            else history(legacy = true)
        }
        restart(disk, config, "account=B")
        assertTrue(client.messages.value.none { it.content == "Next" })
        assertTrue(seen.none { it })
        restart(disk, config, "account=A")
        assertTrue(seen.any { it })
        assertEquals(FollowUpState.Checking, nextRow().followUp)
        assertEquals(2, gateway.chatSends.size)
        val stored = disk.records.values.single().decodeToString()
        assertFalse(stored.contains("account=A"))
        assertFalse(stored.contains(config.host))
    }

    @Test fun startupDoesNotRevealPendingInputToAnotherSession() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val config = startWithDisk(disk)
        assertTrue(sendNext())
        val session = gateway.mainSessionKey
        gateway.mainSessionKey = "agent:another:main"
        restart(disk, config)
        assertTrue(client.messages.value.none { it.content == "Next" })
        client.switchSession(session, loadHistory = false)
        client.loadHistory()
        assertEquals(FollowUpState.Checking, nextRow().followUp)
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun failedOrUnreadableStorageCannotTriggerAnUntrackedSend() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val config = startWithDisk(disk)
        disk.failSave = true
        assertFalse(sendNext())
        assertEquals(1, gateway.chatSends.size)
        disk.failSave = false
        assertTrue(sendNext())
        val original = disk.records.values.single().copyOf()
        disk.unreadable = true
        restart(disk, config)
        assertTrue(client.messages.value.none { it.content == "Next" })
        assertFalse(sendNext("Different"))
        assertTrue(original.contentEquals(disk.records.values.single()))
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun rejectedInputIsRemovedBeforeReturningToTheComposer() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val config = startWithDisk(disk)
        gateway.acknowledgeChatSend = false
        awaitRequest(Methods.CHAT_SEND)
        val attempt = async { sendNext() }
        val id = awaitRequest(Methods.CHAT_SEND).string("id")
        gateway.pushRaw("""{"type":"res","id":"$id","ok":false,"error":{"code":"INVALID_REQUEST"}}""")
        assertFalse(attempt.await())
        assertTrue(disk.records.isEmpty())
        restart(disk, config)
        assertTrue(client.messages.value.none { it.content == "Next" })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun multiplePendingQuestionsPersistInOrderAndNeverStoreAttachmentBytes() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val config = startWithDisk(disk)
        assertTrue(sendNext())
        val imageData = java.util.Base64.getEncoder().encodeToString("neutral image bytes".encodeToByteArray())
        assertTrue(client.sendMessage("Third", listOf(ImageAttachment(imageData)), localMessageId = null,
            queueMode = ChatQueueMode.FollowUp))
        assertFalse(disk.records.values.single().decodeToString().contains(imageData))
        restart(disk, config)
        assertEquals(listOf("Next", "Third"), client.messages.value.map { it.content })
        assertEquals(3, gateway.chatSends.size)
    }

    @Test fun renewedLoginForSameViewerCanRestoreButDifferentViewerCannot() = runBlocking<Unit> {
        val disk = MemoryDisk()
        gateway.viewer = "first-user"
        val config = startWithDisk(disk, "login=old")
        assertTrue(sendNext())
        restart(disk, config, "login=renewed")
        assertEquals(FollowUpState.Checking, nextRow().followUp)
        gateway.viewer = "second-user"
        restart(disk, config, "login=renewed")
        assertTrue(client.messages.value.none { it.content == "Next" })
        assertEquals(2, gateway.chatSends.size)
    }

    @Test fun restoredCancelledQuestionIsClearedWithoutDispatch() = runBlocking<Unit> {
        val disk = MemoryDisk()
        val config = startWithDisk(disk)
        assertTrue(sendNext())
        gateway.historyOverride = { history(state = "cancelled") }
        restart(disk, config)
        assertEquals(FollowUpState.Failed, nextRow().followUp)
        withTimeout(3_000) { while (disk.records.isNotEmpty()) delay(10) }
        assertEquals(2, gateway.chatSends.size)
    }
}
