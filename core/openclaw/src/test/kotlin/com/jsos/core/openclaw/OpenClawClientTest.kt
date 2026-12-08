package com.jsos.core.openclaw

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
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
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpenClawClientTest {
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

    /** Collects [flow] from now on; the client's event flows have no replay, so subscribe before acting. */
    private fun <T> collectInto(flow: Flow<T>): CopyOnWriteArrayList<T> {
        val sink = CopyOnWriteArrayList<T>()
        scope.launch(start = CoroutineStart.UNDISPATCHED) { flow.collect { sink += it } }
        return sink
    }

    private suspend fun <T> awaitItem(
        list: List<T>,
        predicate: (T) -> Boolean,
    ): T =
        withTimeout(5_000) {
            while (list.none(predicate)) delay(10)
            list.first(predicate)
        }

    private suspend fun awaitRequest(method: String): JsonObject =
        withTimeout(5_000) {
            var found: JsonObject? = null
            while (found == null) {
                val next = gateway.requests.receive()
                if (next.string("method") == method) found = next
            }
            found
        }

    @Test
    fun `watch dictation and model actions refuse an earlier visit even after returning to the same session`() = runBlocking {
        client.connect(gateway.start())
        awaitConnected()
        val key = requireNotNull(client.currentSessionKey.value)
        val stamp = client.selectionStamp
        val owner = requireNotNull(client.currentGatewayFingerprint)
        client.switchSession("agent:work:test", loadHistory = false)
        client.switchSession(key, loadHistory = false)
        assertFalse(client.sendMessage("old speech", voice = true, expectedGateway = owner, expectedSession = key,
            localMessageId = null, expectedSelection = stamp))
        assertFalse(client.sendSlashCommand("/model example", expectedGateway = owner, expectedSession = key, expectedSelection = stamp))
        client.switchSession("agent:work:wrong", loadHistory = false, expectedSelection = stamp)
        assertEquals(key, client.currentSessionKey.value)
    }

    @Test
    fun lastOpenedSessionSurvivesProcessRestartPerGateway() =
        runBlocking<Unit> {
            val first = gateway.start()
            client.connect(first)
            awaitConnected()
            client.switchSession("agent:work:last", loadHistory = false)
            FakeGateway().use { other ->
                client.connect(other.start())
                awaitConnected()
                assertEquals(other.mainSessionKey, client.currentSessionKey.value)
                client.switchSession("agent:other:last", loadHistory = false)
                client.close()
            }
            gateway.enqueueUpgrade()
            client = OpenClawClient(identity = identity, readLastSession = { savedSessions[it] })
            client.connect(first)
            awaitConnected()
            assertEquals("agent:work:last", client.currentSessionKey.value)
        }

    @Test
    fun delayedPhotoSendAcknowledgementCannotPublishIntoNewSession() =
        runBlocking<Unit> {
            gateway.acknowledgeChatSend = false
            client.connect(gateway.start())
            awaitConnected()
            val owner = requireNotNull(client.currentSessionKey.value)
            val send = async {
                client.sendMessage("", listOf(ImageAttachment("AAAA", "phone-photo.jpg")),
                    expectedGateway = client.currentGatewayFingerprint, expectedSession = owner)
            }
            val request = awaitRequest(Methods.CHAT_SEND)
            client.switchSession("other-session", loadHistory = false)
            val id = requireNotNull(request.string("id"))
            gateway.latest().send(buildJsonObject {
                put("type", "res"); put("id", id); put("ok", true)
                putJsonObject("payload") { put("runId", "old-run") }
            }.toString())
            assertTrue(send.await())
            assertTrue(client.messages.value.none { it.role == Role.User })
        }

    @Test
    fun firstHistoryKeepsMessagesEnteredAsSoonAsTheConnectionBecomesReady() = runBlocking<Unit> {
        gateway.holdHistory = true
        gateway.history = listOf(FakeGateway.historyMessage("assistant", "Older note", 1))
        val atConnection = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            client.connectionState.first { it is ConnectionState.Connected }
            client.appendLocalMessage(Role.User, "Immediate note")
        }
        client.connect(gateway.start())
        val history = awaitRequest(Methods.CHAT_HISTORY)
        atConnection.join()
        assertTrue(client.sendMessage("First typed message"))
        gateway.answerHistory(checkNotNull(history.string("id")))
        withTimeout(5_000) { client.messages.first { rows -> rows.any { it.content == "Older note" } } }
        assertEquals(listOf("Older note", "Immediate note", "First typed message"), client.messages.value.map { it.content })
    }

    @Test
    fun previousSessionHistoryCannotReplaceCurrentMessages() =
        runBlocking<Unit> {
            gateway.history = listOf(FakeGateway.historyMessage("user", "original", 1))
            client.connect(gateway.start())
            awaitConnected()
            withTimeout(5_000) { client.messages.first { it.any { row -> row.content == "original" } } }
            awaitRequest(Methods.CHAT_HISTORY)
            gateway.holdHistory = true
            val pending = async { client.loadHistory() }
            val request = awaitRequest(Methods.CHAT_HISTORY)
            client.switchSession("agent:work:last", loadHistory = false)
            client.appendLocalMessage(Role.User, "current")
            gateway.answerHistory(checkNotNull(request.string("id")))
            assertTrue(pending.await().isEmpty())
            assertEquals(listOf("current"), client.messages.value.map { it.content })
        }

    @Test
    fun repeatedUndatedRowsKeepDistinctAnchorsOnRefreshAndPrepend() =
        runBlocking<Unit> {
            val row = buildJsonObject {
                put("role", "user")
                put("content", "again")
            }
            gateway.history = listOf(row, row)
            client.connect(gateway.start())
            awaitConnected()
            val first = withTimeout(5_000) { client.messages.first { it.size == 2 } }.map { it.id }
            assertEquals(2, first.distinct().size)
            assertEquals(first, client.loadHistory().map { it.id })
            gateway.history = listOf(row, row, row)
            assertEquals(1, client.loadMoreHistory().prepended)
            assertEquals(first, client.messages.value.drop(1).map { it.id })
            assertEquals(3, client.messages.value.distinctBy { it.id }.size)
        }

    @Test
    fun `handshake negotiates the protocol, stores the device token and loads the main session`() =
        runBlocking<Unit> {
            gateway.history =
                listOf(FakeGateway.historyMessage("user", "hi", 1), FakeGateway.historyMessage("assistant", "hello", 2))
            gateway.models = buildJsonObject {
                putJsonArray("models") {
                    add(buildJsonObject {
                        put("provider", "anthropic")
                        put("id", "claude-opus-5")
                        put("name", "Claude Opus 5")
                    })
                }
            }
            gateway.sessions = listOf(
                buildJsonObject {
                    put("key", "agent:main:main")
                    put("modelProvider", "anthropic")
                    put("model", "claude-opus-5")
                    put("thinkingLevel", "high")
                    put("fastMode", false)
                },
            )
            client.connect(gateway.start())

            val connected = awaitConnected()

            assertEquals(5, connected.protocol)
            assertEquals(true, gateway.verifiedSignature)
            val connect = awaitRequest(Methods.CONNECT)
            assertEquals(4, connect.objectOrNull("params").int("minProtocol"))
            assertEquals(5, connect.objectOrNull("params").int("maxProtocol"))
            assertEquals("device-token-1", store.read(DeviceIdentity.KEY_DEVICE_TOKEN))
            assertEquals("agent:main:main", client.currentSessionKey.value)
            val history = withTimeout(5_000) { client.messages.first { it.size == 2 } }
            assertEquals(listOf(Role.User, Role.Assistant), history.map { it.role })
            assertEquals("hello", history[1].content)
            val models =
                withTimeout(5_000) {
                    client.modelOptions.first {
                        it.options.any { option ->
                            option.label ==
                                "Claude Opus 5"
                        }
                    }
                }
            assertEquals("anthropic/claude-opus-5", models.currentRef)
            assertEquals(listOf("anthropic/claude-opus-5"), models.options.map { it.ref })
            assertEquals("high", models.thinkingLevel)
            assertEquals("off", models.fastMode)
        }

    @Test
    fun `changing chats reads the new agent and its confirmed model settings`() =
        runBlocking<Unit> {
            gateway.models = FakeGateway.modelsPayload()
            gateway.sessions = listOf(
                buildJsonObject {
                    put("key", "agent:main:main")
                    put("modelProvider", "openai")
                    put("model", "gpt-5.5")
                    put("thinkingLevel", "high")
                },
                buildJsonObject {
                    put("key", "agent:lab:main")
                    put("model", "anthropic/claude-opus-5")
                    put("thinkingLevel", "low")
                    put("fastMode", true)
                },
            )
            client.connect(gateway.start())
            awaitConnected()
            withTimeout(5_000) { client.modelOptions.first { it.currentRef == "openai/gpt-5.5" } }
            val first = awaitRequest(Methods.MODELS_LIST).objectOrNull("params")
            assertEquals("main", first.string("agentId"))

            client.switchSession("agent:lab:main", loadHistory = false)
            val next = withTimeout(5_000) {
                client.modelOptions.first { it.currentRef == "anthropic/claude-opus-5" }
            }
            val scoped = awaitRequest(Methods.MODELS_LIST).objectOrNull("params")
            assertEquals("lab", scoped.string("agentId"))
            assertEquals("low", next.thinkingLevel)
            assertEquals("on", next.fastMode)
        }

    @Test fun headerMetadataCannotCrossSessionsOrGatewaysEvenWithIdenticalKeys() = runBlocking<Unit> {
        val key = gateway.mainSessionKey
        gateway.sessions = listOf(buildJsonObject {
            put("key", key); put("agentId", "team-agent"); put("modelRef", "mock/team-model"); put("thinkingLevel", "high")
        })
        client.connect(gateway.start())
        awaitConnected()
        withTimeout(5_000) { client.modelOptions.first { it.currentRef == "mock/team-model" } }
        val team = checkNotNull(client.currentGatewayFingerprint)
        assertEquals(ChatSessionMetadata("team-agent", "team-model", "high"), client.chatSessionMetadata(team, key))
        assertNull(client.chatSessionMetadata(team, "other"))
        FakeGateway().use { local ->
            local.sessions = listOf(buildJsonObject { put("key", key); put("modelRef", "mock/local-model") })
            client.connect(local.start())
            assertNull(client.chatSessionMetadata(team, key))
            awaitConnected()
            withTimeout(5_000) { client.modelOptions.first { it.currentRef == "mock/local-model" } }
            val device = checkNotNull(client.currentGatewayFingerprint)
            assertEquals(ChatSessionMetadata("main", "local-model", null), client.chatSessionMetadata(device, key))
            assertNull(client.chatSessionMetadata(team, key))
            client.switchSession("ungrouped", loadHistory = false)
            assertNull(client.chatSessionMetadata(device, key))
            assertEquals(ChatSessionMetadata(null, null, null), client.chatSessionMetadata(device, "ungrouped"))
            client.disconnect()
            assertNull(client.chatSessionMetadata(device, "ungrouped"))
        }
    }

    @Test
    fun `second connect reuses the stored device token`() =
        runBlocking<Unit> {
            store.write(DeviceIdentity.KEY_DEVICE_TOKEN, "already-paired")
            client.connect(gateway.start())
            awaitConnected()

            val connect = awaitRequest(Methods.CONNECT)

            assertEquals("already-paired", connect.objectOrNull("params").objectOrNull("device").string("deviceToken"))
        }

    @Test
    fun `streams a reply in order and finalises the message`() =
        runBlocking<Unit> {
            client.connect(gateway.start())
            awaitConnected()
            val events = collectInto(client.chatEvents)

            assertTrue(client.sendMessage("What is on my calendar?"))
            val send = awaitRequest(Methods.CHAT_SEND)
            assertEquals("What is on my calendar?", send.objectOrNull("params").string("message"))
            withTimeout(5_000) { client.agentActivity.first { it == AgentActivity.Thinking } }
            gateway.pushChatEvent("run-1", "delta", "Two")
            gateway.pushChatEvent("run-1", "delta", "Two things")
            gateway.pushChatEvent("run-1", "final", "Two things tomorrow.")
            withTimeout(5_000) { client.agentActivity.first { it == AgentActivity.Ready } }
            awaitItem(events) { it is ChatEvent.StreamEnd }

            val streams = events.filterIsInstance<ChatEvent.Stream>()
            assertEquals(listOf("Two", " things", " tomorrow."), streams.map { it.chunk })
            assertEquals("Two things tomorrow.", streams.last().fullText)
            assertIs<ChatEvent.Thinking>(events.first { it is ChatEvent.Thinking })
            val final = events.filterIsInstance<ChatEvent.Message>().last()
            assertEquals(Role.Assistant, final.message.role)
            assertEquals("Two things tomorrow.", final.message.content)
            assertEquals(listOf(Role.User, Role.Assistant), client.messages.value.map { it.role })
            assertEquals(
                "Two things tomorrow.",
                client.messages.value
                    .last()
                    .content,
            )
        }

    @Test
    fun `a reply for another session is counted as unread and not rendered`() =
        runBlocking<Unit> {
            client.connect(gateway.start())
            awaitConnected()
            assertTrue(client.sendMessage("ping"))
            awaitRequest(Methods.CHAT_SEND)

            gateway.pushChatEvent("run-other", "final", "elsewhere", sessionKey = "agent:research:main")

            val unread = withTimeout(5_000) { client.unreadSessions.first { it.isNotEmpty() } }
            assertEquals(mapOf("agent:research:main" to 1), unread)
            assertEquals(1, client.messages.value.size)
        }

    @Test
    fun `sessions are deduplicated, named and sorted with main first`() =
        runBlocking<Unit> {
            gateway.sessions =
                listOf(
                    FakeGateway.sessionRow("agent:research-lab:main", updatedAt = 10),
                    FakeGateway.sessionRow("agent:main:main", updatedAt = 5),
                    FakeGateway.sessionRow("agent:research-lab:main", updatedAt = 20),
                    FakeGateway.sessionRow("agent:main:whatsapp:direct:contact", updatedAt = 1),
                )
            client.connect(gateway.start())
            awaitConnected()

            val sessions = client.refreshSessions()

            assertEquals(listOf("Main", "WhatsApp", "Research-Lab"), sessions.map { it.name })
            assertEquals(20L, sessions.last().updatedAt)
            val scopes = mutableSetOf<String>()
            withTimeout(5_000) {
                while (!scopes.containsAll(listOf("review", "lab"))) {
                    awaitRequest(Methods.SESSIONS_LIST).objectOrNull("params").string("agentId")?.let(scopes::add)
                }
            }
        }

    @Test
    fun `a refused session list keeps the list before and says why, the next list clears it`() =
        runBlocking<Unit> {
            gateway.sessions = listOf(FakeGateway.sessionRow("agent:main:main", updatedAt = 5))
            client.connect(gateway.start())
            awaitConnected()
            client.refreshSessions()
            assertNull(client.sessionListProblem.value)

            gateway.sessionsRefusal = "INVALID_REQUEST" to "missing scope: operator.read"
            val kept = client.refreshSessions()
            assertEquals(listOf("Main"), kept.map { it.name })
            assertEquals("INVALID_REQUEST: missing scope: operator.read", client.sessionListProblem.value)

            gateway.sessionsRefusal = null
            client.refreshSessions()
            assertNull(client.sessionListProblem.value)
        }

    @Test
    fun `reconnects after the gateway drops the socket`() =
        runBlocking<Unit> {
            client.connect(gateway.start())
            awaitConnected()
            gateway.enqueueUpgrade()

            gateway.closeLatest()

            withTimeout(5_000) { client.connectionState.first { it !is ConnectionState.Connected } }
            awaitConnected()
            assertEquals(2, gateway.connections.size)
            assertEquals("nonce-2", gateway.lastNonce)
        }

    @Test
    fun `a waiting reconnect says when, and retry now does not wait`() =
        runBlocking<Unit> {
            val patient =
                OpenClawClient(
                    identity = identity,
                    scope = scope,
                    backoff = ReconnectBackoff(baseMs = 60_000, maxMs = 60_000, random = Random(1)),
                    clock = { 1_700_000_000_000L },
                    requestTimeoutMs = 3_000,
                )
            patient.connect(gateway.start())
            withTimeout(5_000) { patient.connectionState.first { it is ConnectionState.Connected } }
            assertNull(patient.retry.value)
            gateway.enqueueUpgrade()

            gateway.closeLatest()

            val retry = withTimeout(5_000) { patient.retry.first { it != null } }!!
            assertEquals(1, retry.attempt)
            assertTrue(retry.atMs >= 1_700_000_060_000L)
            patient.retryNow()
            withTimeout(5_000) { patient.connectionState.first { it is ConnectionState.Connected } }
            assertNull(patient.retry.value)
            assertEquals(2, gateway.connections.size)
            patient.close()
        }

    @Test
    fun `the gateway's agents are listed with their names`() =
        runBlocking<Unit> {
            client.connect(gateway.start())
            awaitConnected()
            val catalog = client.listAgents()!!
            assertEquals(listOf("review", "lab"), catalog.agents.map { it.id })
            assertEquals("Review", catalog.agents.first().name)
            assertEquals("main", catalog.mainKey)

            // A room session is reset without touching the open one.
            val open = client.currentSessionKey.value
            assertEquals("agent:lab:room-reset", client.resetSessionKey("agent:lab:room", agentId = "lab"))
            assertEquals(open, client.currentSessionKey.value)
        }

    @Test
    fun `behind an identity proxy the handshake carries its cookie, no token, and the extra session filters`() =
        runBlocking<Unit> {
            gateway.expectedToken = ""
            val proxied =
                OpenClawClient(
                    identity = identity,
                    scope = scope,
                    backoff = ReconnectBackoff(baseMs = 20, maxMs = 40, random = Random(1)),
                    requestTimeoutMs = 3_000,
                    handshakeHeaders = { origin ->
                        if (origin.startsWith("http://")) {
                            mapOf(
                                "Cookie" to "CF_Authorization=abc",
                            )
                        } else {
                            emptyMap()
                        }
                    },
                    sessionListFilters = { mapOf("archived" to false, "involvingMe" to true) },
                )
            try {
                proxied.connect(gateway.start())
                withTimeout(5_000) { proxied.connectionState.first { it is ConnectionState.Connected } }
                assertEquals("CF_Authorization=abc", gateway.server.takeRequest().headers["Cookie"])

                proxied.refreshSessions()
                val list = awaitRequest(Methods.SESSIONS_LIST)["params"]!!.jsonObject
                assertEquals("false", list["archived"]?.jsonPrimitive?.content)
                assertEquals("true", list["involvingMe"]?.jsonPrimitive?.content)
            } finally {
                proxied.close()
            }
        }

    @Test
    fun `a refused handshake reports its status, 403 means the proxy wants a login`() =
        runBlocking<Unit> {
            gateway.server.start()
            gateway.server.enqueue(
                mockwebserver3.MockResponse
                    .Builder()
                    .code(403)
                    .build(),
            )
            val rejections = collectInto(client.handshakeRejections)
            client.connect(GatewayConfig(host = "ws://${gateway.server.hostName}:${gateway.server.port}", token = "t"))
            val rejection = awaitItem(rejections) { true }
            assertEquals(403, rejection.httpCode)
            assertTrue(rejection.loginRequired)
            assertEquals(client.gatewaySelection.value, rejection.selection)
            client.disconnect()
            assertTrue(client.gatewaySelection.value > rejection.selection)
        }

    @Test
    fun `a side run accepted before a restart reports again, a retry keeps its idempotency key`() =
        runBlocking<Unit> {
            client.connect(gateway.start())
            awaitConnected()
            val events = collectInto(client.sideRuns)

            // The app restarted after the gateway accepted run-7: its answer still comes home.
            assertTrue(client.watchSideRun("turn-1", "run-7", "agent:lab:room"))
            gateway.pushChatEvent("run-7", "final", "Spaete Antwort", sessionKey = "agent:lab:room")
            val final = awaitItem(events) { it is SideRunEvent.Final } as SideRunEvent.Final
            assertEquals("turn-1", final.tag)
            assertEquals("Spaete Antwort", final.text)

            assertTrue(
                client.sendToSession(
                    "turn-2",
                    "agent:lab:room",
                    "Nochmal",
                    agentId = "lab",
                    idempotencyKey = "turn-2-key",
                ),
            )
            val send = awaitRequest(Methods.CHAT_SEND)
            assertEquals(
                "turn-2-key",
                send["params"]
                    ?.jsonObject
                    ?.get("idempotencyKey")
                    ?.jsonPrimitive
                    ?.content,
            )
        }

    @Test
    fun `a protected side run stays on its original gateway`() =
        runBlocking<Unit> {
            val originalConfig = gateway.start()
            client.connect(originalConfig)
            awaitConnected()
            val original = assertNotNull(client.currentGatewayFingerprint)
            val events = collectInto(client.sideRuns)
            assertTrue(client.watchSideRun("original", "run-7", "agent:lab:room", original))

            FakeGateway().use { other ->
                client.connect(other.start())
                awaitConnected()
                assertFalse(client.currentGatewayFingerprint == original)
                assertFalse(client.watchSideRun("wrong", "run-7", "agent:lab:room", original))
                assertFalse(
                    client.sendToSession("wrong", "agent:lab:room", "Frage", expectedGatewayFingerprint = original),
                )
                val error = assertIs<SideRunEvent.Error>(awaitItem(events) { it.tag == "wrong" })
                assertFalse(error.deliveryUncertain)
                assertTrue(error.requestNotSent)

                // A different gateway can reuse the same run and session IDs.
                withTimeout(5_000) {
                    val received = launch(start = CoroutineStart.UNDISPATCHED) {
                        client.rawEvents.first { it.name == Events.CHAT }
                    }
                    other.pushChatEvent("run-7", "final", "Andere Antwort", sessionKey = "agent:lab:room")
                    received.join()
                }
            }

            gateway.enqueueUpgrade()
            client.connect(originalConfig)
            awaitConnected()
            assertTrue(client.watchSideRun("original", "run-7", "agent:lab:room", original))
            gateway.pushChatEvent("run-7", "final", "Richtige Antwort", sessionKey = "agent:lab:room")
            assertEquals(
                SideRunEvent.Final("original", "Richtige Antwort"),
                awaitItem(events) { it.tag == "original" },
            )
        }

    @Test
    fun `a missing gateway acknowledgement is an uncertain side run`() =
        runBlocking<Unit> {
            gateway.acknowledgeChatSend = false
            client.connect(gateway.start())
            awaitConnected()
            val events = collectInto(client.sideRuns)

            assertFalse(
                client.sendToSession(
                    "unconfirmed",
                    "agent:lab:room",
                    "Frage",
                    idempotencyKey = "keep-this-key",
                    expectedGatewayFingerprint = assertNotNull(client.currentGatewayFingerprint),
                ),
            )
            assertEquals("keep-this-key", awaitRequest(Methods.CHAT_SEND).objectOrNull("params").string("idempotencyKey"))
            val error = assertIs<SideRunEvent.Error>(awaitItem(events) { it.tag == "unconfirmed" })
            assertTrue(error.deliveryUncertain)
            assertTrue(events.none { it is SideRunEvent.Accepted })
        }

    @Test
    fun `a side run goes to another session and reports there, the open session stays as it is`() =
        runBlocking<Unit> {
            client.connect(gateway.start())
            awaitConnected()
            val events = CopyOnWriteArrayList<SideRunEvent>()
            val collector = scope.launch { client.sideRuns.collect { events += it } }
            delay(50)

            assertTrue(
                client.sendToSession(
                    tag = "d-1",
                    sessionKey = "agent:lab:room",
                    text = "Hallo Raum",
                    agentId = "lab",
                    settings = SessionSettings(model = "openai/gpt-5.5", thinking = "LOW"),
                ),
            )
            val patch = awaitRequest(Methods.SESSIONS_PATCH)
            assertEquals(
                "openai/gpt-5.5",
                patch["params"]
                    ?.jsonObject
                    ?.get("model")
                    ?.jsonPrimitive
                    ?.content,
            )
            assertEquals(
                "low",
                patch["params"]
                    ?.jsonObject
                    ?.get("thinkingLevel")
                    ?.jsonPrimitive
                    ?.content,
            )
            val send = awaitRequest(Methods.CHAT_SEND)
            assertEquals(
                "agent:lab:room",
                send["params"]
                    ?.jsonObject
                    ?.get("sessionKey")
                    ?.jsonPrimitive
                    ?.content,
            )
            val accepted =
                withTimeout(5_000) {
                    while (events.none { it is SideRunEvent.Accepted }) delay(10)
                    events.first()
                }
            val runId = (accepted as SideRunEvent.Accepted).runId

            gateway.pushChatEvent(runId, "delta", "Hal", sessionKey = "agent:lab:room")
            gateway.pushChatEvent(runId, "final", "Hallo zurueck", sessionKey = "agent:lab:room")
            withTimeout(5_000) { while (events.none { it is SideRunEvent.Final }) delay(10) }
            assertEquals(SideRunEvent.Text("d-1", "Hal"), events.first { it is SideRunEvent.Text })
            assertEquals(SideRunEvent.Final("d-1", "Hallo zurueck"), events.first { it is SideRunEvent.Final })
            assertTrue(client.messages.value.none { it.content == "Hallo zurueck" })
            assertTrue(client.unreadSessions.value["agent:lab:room"] == null)
            collector.cancel()
        }

    @Test
    fun `a side run that takes too long times out, its answer may still come late, a stop aborts it`() =
        runBlocking<Unit> {
            val quick =
                OpenClawClient(
                    identity = identity,
                    scope = scope,
                    backoff = ReconnectBackoff(baseMs = 20, maxMs = 40, random = Random(1)),
                    clock = { 1_700_000_000_000L },
                    requestTimeoutMs = 3_000,
                    sideRunTimeoutMs = 100,
                )
            quick.connect(gateway.start())
            withTimeout(5_000) { quick.connectionState.first { it is ConnectionState.Connected } }
            val events = CopyOnWriteArrayList<SideRunEvent>()
            val collector = scope.launch { quick.sideRuns.collect { events += it } }
            delay(50)

            assertTrue(quick.sendToSession("slow", "agent:lab:room", "Frage"))
            val runId =
                withTimeout(5_000) {
                    while (events.none { it is SideRunEvent.Accepted }) delay(10)
                    (events.first { it is SideRunEvent.Accepted } as SideRunEvent.Accepted).runId
                }
            withTimeout(5_000) { while (events.none { it is SideRunEvent.TimedOut }) delay(10) }
            gateway.pushChatEvent(runId, "final", "Spaet, aber da", sessionKey = "agent:lab:room")
            withTimeout(5_000) { while (events.none { it is SideRunEvent.LateFinal }) delay(10) }
            assertEquals(
                SideRunEvent.LateFinal("slow", "Spaet, aber da"),
                events.first { it is SideRunEvent.LateFinal },
            )

            assertTrue(quick.sendToSession("stop-me", "agent:lab:room", "Lang"))
            withTimeout(5_000) { while (events.count { it is SideRunEvent.Accepted } < 2) delay(10) }
            assertTrue(quick.stopSideRun("stop-me"))
            withTimeout(5_000) { while (events.none { it is SideRunEvent.Stopped }) delay(10) }
            collector.cancel()
            quick.close()
        }

    @Test
    fun `pairing required keeps retrying, an auth error stops`() =
        runBlocking<Unit> {
            gateway.authMode = FakeGateway.AuthMode.PAIRING_REQUIRED
            gateway.enqueueUpgrade()
            client.connect(gateway.start())

            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.PairingRequired } }
            withTimeout(5_000) {
                gateway.requests.receive()
                awaitRequest(Methods.CONNECT)
            }
            assertTrue(gateway.connections.size >= 2, "expected a retry after pairing_required")

            client.disconnect()
            val strict = FakeGateway().apply { authMode = FakeGateway.AuthMode.AUTH_ERROR }
            strict.use {
                val cfg = it.start()
                client.connect(cfg)
                val state = withTimeout(5_000) { client.connectionState.first { s -> s is ConnectionState.Error } }
                assertEquals("Authentication failed", (state as ConnectionState.Error).message)
                assertEquals(1, it.connections.size)
            }
        }

    @Test
    fun `the current session is subscribed on connect and re-subscribed on switch`() =
        runBlocking<Unit> {
            client.connect(gateway.start())
            awaitConnected()

            val first = awaitRequest(Methods.SESSIONS_MESSAGES_SUBSCRIBE).objectOrNull("params")
            assertEquals("agent:main:main", first.string("key"))

            client.switchSession("agent:review:main", loadHistory = false)

            val unsub = awaitRequest(Methods.SESSIONS_MESSAGES_UNSUBSCRIBE).objectOrNull("params")
            assertEquals("agent:main:main", unsub.string("key"))
            val second = awaitRequest(Methods.SESSIONS_MESSAGES_SUBSCRIBE).objectOrNull("params")
            assertEquals("agent:review:main", second.string("key"))
        }

    @Test
    fun `a run started elsewhere in the session streams, shows busy and reloads the history`() =
        runBlocking<Unit> {
            client.connect(gateway.start())
            awaitConnected()
            awaitRequest(Methods.CHAT_HISTORY)

            val events = collectInto(client.chatEvents)
            gateway.pushAgentEvent("run-terminal", "lifecycle", "start")
            withTimeout(5_000) { client.agentActivity.first { it == AgentActivity.Thinking } }
            gateway.pushAgentEvent("run-terminal", "tool", "start", name = "exec")
            assertEquals("exec", withTimeout(5_000) { client.agentTask.first { it != null } })
            gateway.pushAgentEvent("run-terminal", "tool", "end", name = "exec")
            withTimeout(5_000) { client.agentTask.first { it == null } }

            gateway.pushChatEvent("run-terminal", "delta", "Pinching")
            withTimeout(5_000) { client.agentActivity.first { it == AgentActivity.Writing } }
            // The history answer from the connect may still land; the events carry the truth.
            awaitItem(events) { it is ChatEvent.Stream && it.fullText == "Pinching" }
            gateway.pushChatEvent("run-terminal", "final", "Pinching done.")

            withTimeout(5_000) { client.agentActivity.first { it == AgentActivity.Ready } }
            val reply = awaitItem(events) { it is ChatEvent.Message && it.message.content == "Pinching done." }
            assertTrue((reply as ChatEvent.Message).observed)
            awaitRequest(Methods.CHAT_HISTORY)
            gateway.pushAgentEvent("run-terminal", "lifecycle", "end")
            assertIs<AgentActivity>(client.agentActivity.value)
        }

    @Test
    fun `unknown frames and events are ignored`() =
        runBlocking<Unit> {
            client.connect(gateway.start())
            awaitConnected()
            val raw = collectInto(client.rawEvents)

            gateway.pushRaw("not json at all")
            gateway.pushRaw("""{"type":"event","event":"presence","payload":{"x":1}}""")
            gateway.pushRaw("""{"type":"res","id":"nobody-waits","ok":true}""")

            val presence = awaitItem(raw) { it.name == "presence" }
            assertNotNull(presence.payload)
            assertIs<ConnectionState.Connected>(client.connectionState.value)
        }

    @Test
    fun `new chat creates a separate session for the selected agent and the original history still loads`() =
        runBlocking<Unit> {
            val previous = "agent:review:release"
            val created = "agent:review:new-chat"
            val oldText = listOf("Check the draft.", "The draft is ready.")
            gateway.mainSessionKey = previous
            gateway.sessions = listOf(FakeGateway.sessionRow(previous, agentId = "review"))
            gateway.historyBySession = mapOf(
                previous to listOf(
                    FakeGateway.historyMessage("user", oldText[0], 1),
                    FakeGateway.historyMessage("assistant", oldText[1], 2),
                ),
            )
            gateway.pluginMethods = mapOf(
                Methods.SESSIONS_CREATE to {
                    gateway.sessions += FakeGateway.sessionRow(created, agentId = "review")
                    FakeGateway.PluginAnswer.Ok(buildJsonObject { put("key", created) })
                },
            )
            client.connect(gateway.start())
            awaitConnected()
            withTimeout(5_000) { client.messages.first { it.map { message -> message.content } == oldText } }
            client.refreshSessions()

            assertTrue(client.createSession())
            val params = awaitRequest(Methods.SESSIONS_CREATE).objectOrNull("params")
            assertEquals("review", params.string("agentId"))
            assertNull(params.string("key"))
            assertEquals(created, client.currentSessionKey.value)
            assertTrue(client.messages.value.isEmpty())
            assertEquals(setOf(previous, created), client.sessions.value.map { it.key }.toSet())

            client.switchSession(previous)
            withTimeout(5_000) { client.messages.first { it.map { message -> message.content } == oldText } }
            assertEquals(previous, client.currentSessionKey.value)
        }

    @Test
    fun `a refused or invalid new chat keeps the current key and transcript`() =
        runBlocking<Unit> {
            val previous = gateway.mainSessionKey
            gateway.history = listOf(FakeGateway.historyMessage("assistant", "Keep this reply.", 1))
            var answer: FakeGateway.PluginAnswer =
                FakeGateway.PluginAnswer.Fail("not_implemented", "no handler")
            gateway.pluginMethods = mapOf(Methods.SESSIONS_CREATE to { answer })
            client.connect(gateway.start())
            awaitConnected()
            val oldMessages = withTimeout(5_000) { client.messages.first { it.isNotEmpty() } }

            val responses = listOf(
                answer,
                FakeGateway.PluginAnswer.Ok(buildJsonObject {}),
                FakeGateway.PluginAnswer.Ok(buildJsonObject { put("key", previous) }),
            )
            for (response in responses) {
                answer = response
                assertFalse(client.createSession())
                awaitRequest(Methods.SESSIONS_CREATE)
                assertEquals(previous, client.currentSessionKey.value)
                assertEquals(oldMessages, client.messages.value)
            }
        }

    @Test
    fun `a late creation reply does not replace a more recent session choice`() =
        runBlocking<Unit> {
            val other = "agent:main:other"
            val created = "agent:main:new-chat"
            val reply = java.util.concurrent.CompletableFuture<FakeGateway.PluginAnswer>()
            gateway.pluginMethods = mapOf(
                Methods.SESSIONS_CREATE to { reply.get(5, java.util.concurrent.TimeUnit.SECONDS) },
            )
            client.connect(gateway.start())
            awaitConnected()

            val first = async { client.createSession() }
            awaitRequest(Methods.SESSIONS_CREATE)
            assertFalse(client.createSession())
            client.switchSession(other, loadHistory = false)
            reply.complete(FakeGateway.PluginAnswer.Ok(buildJsonObject { put("key", created) }))
            assertFalse(first.await())
            assertEquals(other, client.currentSessionKey.value)
        }

    @Test
    fun completedReplyNoticesPreferSuccessfulChatEnd() =
        runBlocking<Unit> {
            gateway.advertiseSessionMessages = true
            gateway.pluginMethods =
                mapOf(
                    Methods.SESSIONS_SUBSCRIBE to {
                        FakeGateway.PluginAnswer.Ok(buildJsonObject { put("subscribed", true) })
                    },
                )
            val notices = collectInto(client.completedAssistantReplies)
            client.connect(gateway.start())
            awaitConnected()
            awaitRequest(Methods.SESSIONS_SUBSCRIBE)
            val key = gateway.mainSessionKey
            val answer = "OK"
            fun pushRoster(messageId: String, runId: String? = null) {
                gateway.pushEvent(
                    Events.SESSION_MESSAGE,
                    buildJsonObject {
                        put("sessionKey", key)
                        put("messageId", messageId)
                        runId?.let { put("runId", it) }
                        put("message", FakeGateway.historyMessage("assistant", answer, 1))
                    },
                )
            }

            assertTrue(client.sendMessage("test"))
            gateway.pushChatEvent("run-1", "delta", answer)
            withTimeout(5_000) { client.messages.first { it.any { message -> message.content == answer } } }
            gateway.pushEvent(
                Events.CHAT,
                buildJsonObject {
                    put("sessionKey", key)
                    put("runId", "run-1")
                    put("state", "final")
                },
            )
            awaitItem(notices) { it == key }

            // A roster row may have a messageId but no runId. Verify both arrival orders.
            pushRoster("first")
            pushRoster("second")
            gateway.pushChatEvent("external-2", "final", answer)
            gateway.pushChatEvent("external-3", "final", answer)

            gateway.pushChatEvent("cancelled", "delta", answer)
            gateway.pushChatEvent("cancelled", "aborted", answer)
            pushRoster("cancelled", runId = "cancelled")

            val other = "agent:lab:telegram:direct:fixture"
            gateway.pushChatEvent("standalone", "final", answer, sessionKey = other)
            awaitItem(notices) { it == other }
            assertEquals(listOf(key, key, key, other), notices)
        }

    @Test
    fun explicitAuthenticationRetriesAStoppedGateway() =
        runBlocking<Unit> {
            gateway.authMode = FakeGateway.AuthMode.AUTH_ERROR
            val config = gateway.start()
            gateway.enqueueUpgrade()
            client.connect(config)
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Error } }
            assertNull(client.retry.value)

            gateway.authMode = FakeGateway.AuthMode.OK
            client.retryAfterAuthentication()
            awaitConnected()
            assertEquals(2, gateway.connections.size)

            client.retryAfterAuthentication()
            assertIs<ConnectionState.Connected>(client.connectionState.value)
            client.disconnect()
            client.retryAfterAuthentication()
            assertEquals(ConnectionState.Disconnected, client.connectionState.value)
        }

    @Test
    fun `a scheduled reply refreshes the open custom chat and only wakes once`() =
        runBlocking<Unit> {
            val active = "agent:main:project:fixture"
            val scheduled = "Planned fixture"
            gateway.mainSessionKey = active
            gateway.history = listOf(FakeGateway.historyMessage("user", "Earlier question", 1))
            val wakes = collectInto(client.replyWakeEvents)
            val events = collectInto(client.chatEvents)
            client.connect(gateway.start())
            awaitConnected()
            withTimeout(5_000) { client.messages.first { it.any { row -> row.content == "Earlier question" } } }
            awaitRequest(Methods.SESSIONS_MESSAGES_SUBSCRIBE)
            val selection = client.selectionStamp

            val message = buildJsonObject {
                FakeGateway.historyMessage("assistant", scheduled, 2).forEach { (name, value) -> put(name, value) }
                putJsonObject("openclawAutomation") {
                    put("kind", "cron")
                    put("runId", "cron:fixture:2")
                }
            }
            gateway.history = gateway.history + message
            repeat(2) {
                gateway.pushEvent(
                    Events.SESSION_MESSAGE,
                    buildJsonObject {
                        put("sessionKey", active)
                        put("messageId", "committed-fixture")
                        put("message", message)
                    },
                )
            }

            val visible = withTimeout(5_000) { client.messages.first { it.any { row -> row.content == scheduled } } }
            assertEquals(listOf("Earlier question", scheduled), visible.map { it.content })
            awaitItem(wakes) { it == active }
            assertEquals(listOf(active), wakes)
            assertEquals(selection, client.selectionStamp)
            assertEquals(1, events.count { it is ChatEvent.SessionChanged })
        }

    @Test
    fun `retrying the roster subscription wakes for scheduled results in other user chats`() =
        runBlocking<Unit> {
            gateway.advertiseSessionMessages = true
            val attempts = java.util.concurrent.atomic.AtomicInteger()
            gateway.pluginMethods =
                mapOf(
                    Methods.SESSIONS_SUBSCRIBE to {
                        if (attempts.incrementAndGet() == 1) FakeGateway.PluginAnswer.Fail("UNAVAILABLE", "Retry")
                        else FakeGateway.PluginAnswer.Ok(buildJsonObject { put("subscribed", true) })
                    },
                )
            val wakes = collectInto(client.replyWakeEvents)
            client.connect(gateway.start())
            awaitConnected()
            withTimeout(5_000) {
                while (attempts.get() < 2) delay(10)
            }

            val other = "agent:main:project:other"
            for (key in listOf("agent:main:cron:internal", other)) {
                gateway.pushEvent(
                    Events.SESSION_MESSAGE,
                    buildJsonObject {
                        put("sessionKey", key)
                        put("messageId", key)
                        putJsonObject("message") {
                            put("role", "assistant")
                            put("content", "Background fixture")
                            putJsonObject("openclawAutomation") {
                                put("kind", "cron")
                                put("runId", "cron:$key")
                            }
                        }
                    },
                )
            }
            awaitItem(wakes) { it == other }
            assertEquals(listOf(other), wakes)
            assertEquals(gateway.mainSessionKey, client.currentSessionKey.value)
        }

    @Test
    fun completedReplyFromSelectedCustomChatCanUseMatchingStream() =
        runBlocking<Unit> {
            gateway.mainSessionKey = "agent:main:team:fixture"
            gateway.advertiseSessionMessages = true
            gateway.pluginMethods =
                mapOf(
                    Methods.SESSIONS_SUBSCRIBE to {
                        FakeGateway.PluginAnswer.Ok(buildJsonObject { put("subscribed", true) })
                    },
                )
            val notices = collectInto(client.completedAssistantReplies)
            val wakes = collectInto(client.replyWakeEvents)
            val events = collectInto(client.chatEvents)
            client.connect(gateway.start())
            awaitConnected()
            awaitRequest(Methods.SESSIONS_SUBSCRIBE)

            assertTrue(client.sendMessage("test"))
            assertTrue(wakes.isEmpty()) // The initial history document is not a live answer.
            gateway.pushChatEvent("run-1", "delta", "test answer")
            awaitItem(events) { it is ChatEvent.Stream }
            awaitItem(wakes) { it == gateway.mainSessionKey }
            gateway.pushChatEvent("run-1", "delta", "test answer grows")
            gateway.pushEvent(
                Events.CHAT,
                buildJsonObject {
                    put("runId", "run-1")
                    put("state", "final")
                },
            )
            val active = gateway.mainSessionKey
            awaitItem(notices) { it == active }
            assertEquals(listOf(active), wakes) // Two deltas plus the final, one wake.

            gateway.pushEvent(
                Events.CHAT,
                buildJsonObject {
                    put("state", "final")
                    put("runId", "short-reply")
                    put("sessionKey", active)
                    put("message", buildJsonObject { put("content", "another short answer") })
                },
            )
            gateway.pushEvent(
                Events.CHAT,
                buildJsonObject {
                    put("state", "final")
                    put("runId", "not-an-assistant")
                    put("sessionKey", active)
                    put("message", FakeGateway.historyMessage("user", "do not wake", 1))
                },
            )

            val inactive = "agent:main:team:other"
            gateway.pushChatEvent("external-other", "final", "unrelated", sessionKey = inactive)
            gateway.pushEvent(
                Events.SESSION_MESSAGE,
                buildJsonObject {
                    put("sessionKey", inactive)
                    put("messageId", "roster-other")
                    put("message", FakeGateway.historyMessage("assistant", "unrelated", 1))
                },
            )
            gateway.pushEvent(
                Events.CHAT,
                buildJsonObject {
                    put("runId", "unknown")
                    put("state", "final")
                },
            )
            val marker = "agent:main:telegram:direct:fixture"
            gateway.pushChatEvent("marker", "final", "verified", sessionKey = marker)
            awaitItem(notices) { it == marker }
            assertEquals(listOf(active, active, marker), notices)
        }
}
