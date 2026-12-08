package com.jsos.core.openclaw

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException

/**
 * OpenClaw Gateway client: WebSocket, the `connect` handshake with the Ed25519 device identity,
 * request/response correlation, streamed chat, sessions, models and reconnect. Ported from
 * JSOS 2.x as a state machine with flows; no Android types, so it is tested against a fake
 * gateway on the JVM.
 *
 * Nothing here logs a token, a session key or message content; [log] receives redacted lines.
 */
class OpenClawClient(
    private val identity: DeviceIdentity,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val httpClient: OkHttpClient =
        OkHttpClient
            .Builder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(30, TimeUnit.SECONDS)
            .build(),
    private val backoff: ReconnectBackoff = ReconnectBackoff(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val requestTimeoutMs: Long = 30_000,
    private val sideRunTimeoutMs: Long = SIDE_RUN_TIMEOUT_MS,
    private val log: (String) -> Unit = {},
    /**
     * Extra headers of the handshake for a gateway origin, asked on every (re)connect: a gateway
     * behind an identity-aware proxy (Cloudflare Access and the like) admits the browser session's
     * cookie, not a token. Never logged.
     */
    private val handshakeHeaders: (originUrl: String) -> Map<String, String> = { emptyMap() },
    /** Extra `sessions.list` filters for a gateway (a team workspace lists only what concerns the user). */
    private val sessionListFilters: (webSocketUrl: String) -> Map<String, Boolean> = { emptyMap() },
    private val readLastSession: (gatewayFingerprint: String) -> String? = { null },
    private val saveLastSession: (gatewayFingerprint: String, sessionKey: String) -> Unit = { _, _ -> },
) {
    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)

    // Explicit user selections survive socket retries but change even when returning to the same gateway.
    private val _gatewaySelection = MutableStateFlow(0L)
    val gatewaySelection = _gatewaySelection.asStateFlow()

    /** Serializes a guarded effect against an explicit connect/disconnect (including A→B→A). */
    fun withCurrentGatewaySelection(selection: Long, effect: () -> Unit) {
        synchronized(_gatewaySelection) { if (_gatewaySelection.value == selection) effect() }
    }

    private fun advanceGatewaySelection() {
        synchronized(_gatewaySelection) { _gatewaySelection.value += 1 }
    }

    private val _handshakeRejections = MutableSharedFlow<HandshakeRejection>(extraBufferCapacity = 8)

    /** The gateway (or a proxy in front of it) refused the WebSocket upgrade with an HTTP status. */
    val handshakeRejections: SharedFlow<HandshakeRejection> = _handshakeRejections.asSharedFlow()
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _agentActivity = MutableStateFlow(AgentActivity.Ready)
    val agentActivity: StateFlow<AgentActivity> = _agentActivity.asStateFlow()

    private val _agentTask = MutableStateFlow<String?>(null)

    /** Tool the agent is running right now in the current session ("exec"), from `agent` events. */
    val agentTask: StateFlow<String?> = _agentTask.asStateFlow()

    private val _currentSessionKey = MutableStateFlow<String?>(null)
    val currentSessionKey: StateFlow<String?> = _currentSessionKey.asStateFlow()

    private val _toolRun = MutableStateFlow<ChatToolRun?>(null)
    val toolRun: StateFlow<ChatToolRun?> = _toolRun.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _agentCatalog = MutableStateFlow<AgentCatalog?>(null)
    val agentCatalog: StateFlow<AgentCatalog?> = _agentCatalog.asStateFlow()

    private val _sessions = MutableStateFlow<List<SessionInfo>>(emptyList())
    val sessions: StateFlow<List<SessionInfo>> = _sessions.asStateFlow()

    private val _unreadSessions = MutableStateFlow<Map<String, Int>>(emptyMap())

    /** Finished replies in sessions the user has not opened since, by session key. */
    val unreadSessions: StateFlow<Map<String, Int>> = _unreadSessions.asStateFlow()

    private val _modelOptions = MutableStateFlow(defaultModelOptions())
    val modelOptions: StateFlow<ModelOptions> = _modelOptions.asStateFlow()

    private val _chatEvents = MutableSharedFlow<ChatEvent>(extraBufferCapacity = 256)

    /** Ordered conversation events for companion surfaces (HUD, Watch). */
    val chatEvents: SharedFlow<ChatEvent> = _chatEvents.asSharedFlow()

    private val generation = AtomicLong(0)
    private val replyNotices = ReplyNotices(clock, generation::get)

    /** First eligible live response text, or the completed response if there was no live delta. */
    val replyWakeEvents: SharedFlow<String> = replyNotices.wakes

    /** Live session keys only, emitted once per eligible completed assistant answer. */
    val completedAssistantReplies: SharedFlow<String> = replyNotices.completed

    private val rosterReplyGeneration = AtomicLong(NO_REPLY_ROSTER)

    private val _rawEvents = MutableSharedFlow<GatewayFrame.Event>(extraBufferCapacity = 256)

    /** Every gateway event as received, for features outside this client (talk, agent). */
    val rawEvents: SharedFlow<GatewayFrame.Event> = _rawEvents.asSharedFlow()

    private data class GatewayRead(
        val socket: WebSocket,
        val generation: Long,
        val webSocketUrl: String,
    )

    private data class SessionRefresh(
        val gateway: GatewayRead,
        val result: CompletableDeferred<List<SessionInfo>> = CompletableDeferred(),
    )

    private data class SessionListReply(
        val payload: JsonObject?,
        val problem: String? = null,
    )

    private val catalogLock = Any()
    private val sessionCreation = Mutex()
    private var accessGrant = SessionAccessGrant()
    private var modelRefresh = 0L
    private var sessionRevision = 0L
    private var historyRevision = 0L
    private var liveHistoryJob: Job? = null
    private var pendingSessionRefresh: SessionRefresh? = null

    private val requestSeq = AtomicLong(1)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<GatewayFrame.Response>>()
    private val runLock = Any()

    @Volatile private var socket: WebSocket? = null

    @Volatile private var config: GatewayConfig? = null

    @Volatile private var shouldReconnect = false

    @Volatile private var challengeNonce: String? = null

    // Last auth verdict (pairing pending or refused); socket-level states never overwrite it.
    @Volatile private var authVerdict: ConnectionState? = null

    // Active agent run, guarded by runLock. An observed run was started by another client
    // (a terminal, the web UI) in the current session; its output streams in the same way.
    private var activeRunId: String? = null
    private var activeMessageId: String? = null
    private var observedRun = false
    private val streaming = StringBuilder()
    private var assistantStreamRunId: String? = null

    @Volatile private var historyLimit = HISTORY_PAGE

    /** Opens the gateway connection (closing any current one) and keeps it alive until [disconnect]. */
    fun connect(config: GatewayConfig) {
        advanceGatewaySelection()
        val changedGateway = this.config?.let { it != config } == true
        closeSocket("Reconnecting")
        shouldReconnect = true
        authVerdict = null
        backoff.reset()
        retryJob?.cancel()
        _retry.value = null
        // Another gateway (or the same again): its session list has not been refused yet.
        _sessionListProblem.value = null
        synchronized(catalogLock) {
            modelRefresh++
            _modelOptions.value = defaultModelOptions()
            _agentCatalog.value = null
            this.config = config
            if (changedGateway) {
                sessionRevision++
                historyLimit = HISTORY_PAGE
                _currentSessionKey.value = null
                _sessions.value = emptyList()
                _unreadSessions.value = emptyMap()
                _messages.value = emptyList()
            }
        }
        if (changedGateway) replyNotices.clear()
        _connectionState.value = ConnectionState.Connecting
        openSocket(generation.incrementAndGet())
    }

    fun disconnect() {
        advanceGatewaySelection()
        shouldReconnect = false
        authVerdict = null
        retryJob?.cancel()
        _retry.value = null
        closeSocket("User disconnected")
        synchronized(catalogLock) {
            modelRefresh++
            _modelOptions.value = defaultModelOptions()
        }
        _connectionState.value = ConnectionState.Disconnected
    }

    private fun closeSocket(reason: String) {
        generation.incrementAndGet()
        _toolRun.value = null
        socket?.close(NORMAL_CLOSURE, reason)
        socket = null
        resetRun()
        failAllPending(reason)
    }

    /** Disconnects and cancels the client scope; the instance is not reusable afterwards. */
    fun close() {
        disconnect()
        scope.cancel()
    }

    /** Sends a request and waits for its response; throws on timeout or lost connection. */
    suspend fun request(
        method: String,
        params: JsonObject? = null,
        /** Longer for slow methods (a plugin transcribing speech); the client's default otherwise. */
        timeoutMs: Long = requestTimeoutMs,
    ): GatewayFrame.Response =
        requestOn(socket ?: throw IllegalStateException("Not connected"), method, params, timeoutMs)

    /** Send to the socket selected by the caller and discard a reply after any conversation switch. */
    suspend fun requestForSession(
        gatewayFingerprint: String,
        sessionKey: String,
        method: String,
        params: JsonObject,
        timeoutMs: Long = requestTimeoutMs,
    ): GatewayFrame.Response? {
        val read = gatewayRead(gatewayFingerprint) ?: return null
        val revision = synchronized(catalogLock) {
            if (!isCurrent(read) || currentSessionKey.value != sessionKey) return null
            sessionRevision
        }
        val response = requestOn(read.socket, method, params, timeoutMs)
        return synchronized(catalogLock) {
            response.takeIf { isCurrent(read) && currentSessionKey.value == sessionKey && sessionRevision == revision }
        }
    }

    /** The stream ticket is returned by the admitted dashboard. Never pass it to another origin. */
    fun openBrowserStream(
        fingerprint: String,
        sessionKey: String,
        wsPath: String,
        listener: WebSocketListener,
    ): WebSocket? {
        val read = gatewayRead(fingerprint) ?: return null
        if (!Regex("""/browser/screencast\?token=[A-Za-z0-9._~-]{12,512}""").matches(wsPath)) return null
        val origin = GatewayUrl.originUrl(read.webSocketUrl)
        val request = Request.Builder().url(origin + wsPath).header("Origin", origin)
        handshakeHeaders(origin).forEach { (name, value) -> request.header(name, value) }
        return synchronized(catalogLock) {
            if (!isCurrent(read) || currentSessionKey.value != sessionKey) return null
            httpClient.newBuilder().followRedirects(false).followSslRedirects(false).build().newWebSocket(request.build(), listener)
        }
    }

    private suspend fun requestOn(
        current: WebSocket,
        method: String,
        params: JsonObject?,
        timeoutMs: Long = requestTimeoutMs,
        admit: (() -> Boolean)? = null,
    ): GatewayFrame.Response {
        val id = "$method-${requestSeq.getAndIncrement()}"
        val deferred = CompletableDeferred<GatewayFrame.Response>()
        pending[id] = deferred
        try {
            val frame = GatewayFrames.request(id, method, params)
            synchronized(catalogLock) {
                check(socket === current && admit?.invoke() != false) { "Connection or session changed" }
                check(current.send(frame)) { "Failed to send request" }
            }
            return withTimeout(timeoutMs) { deferred.await() }
        } finally {
            pending.remove(id)
        }
    }

    /** Sends a request without waiting; used for high-rate frames such as talk audio. */
    fun fireAndForget(
        method: String,
        params: JsonObject? = null,
    ): Boolean {
        val id = "$method-${requestSeq.getAndIncrement()}"
        return socket?.send(GatewayFrames.request(id, method, params)) ?: false
    }

    /** Local generation of the selected chat, including a reconnect or a round trip through another chat. */
    val selectionStamp: String get() = synchronized(catalogLock) { "${generation.get()}:$sessionRevision" }

    /** Sends a user message; returns false when a run is still active or the gateway refused. */
    suspend fun sendMessage(
        text: String,
        images: List<ImageAttachment> = emptyList(),
        voice: Boolean = false,
        expectedGateway: String? = null,
        expectedSession: String? = null,
    ): Boolean = sendMessage(text, images, voice, expectedGateway, expectedSession, localMessageId = null)

    /** Correlates a spoken HUD preview with the local echo. The ID is never sent to the gateway. */
    suspend fun sendMessage(
        text: String,
        images: List<ImageAttachment> = emptyList(),
        voice: Boolean = false,
        expectedGateway: String? = null,
        expectedSession: String? = null,
        localMessageId: String?,
        expectedSelection: String? = null,
        assistantMessageId: String = UUID.randomUUID().toString(),
    ): Boolean {
        val read = gatewayRead() ?: return false
        val ownerGateway = gatewayFingerprint(read.webSocketUrl)
        val pendingRun = UUID.randomUUID().toString()
        val ownerKey: String
        val revision: Long
        synchronized(catalogLock) {
            ownerKey = _currentSessionKey.value ?: MAIN_SESSION
            if ((expectedSelection != null && expectedSelection != selectionStamp) ||
                !isCurrent(read) || (expectedGateway != null && expectedGateway != ownerGateway) ||
                (expectedSession != null && expectedSession != ownerKey)) return false
            revision = sessionRevision
            synchronized(runLock) {
                if (activeRunId != null || activeMessageId != null) {
                    log("send ignored: run active")
                    return false
                }
                activeMessageId = assistantMessageId
                clearStreamingLocked()
            }
            _toolRun.value = ChatToolRun(ownerGateway, ownerKey, pendingRun, emptyList())
        }
        fun releasePending() {
            synchronized(runLock) {
                if (activeMessageId == assistantMessageId && activeRunId == null) {
                    resetRunLocked()
                    _agentTask.value = null
                }
            }
            _toolRun.update { existing -> existing?.takeUnless {
                it.runId == pendingRun && it.gateway == ownerGateway && it.session == ownerKey
            } }
        }
        val params = chatSendParams(ownerKey, pendingRun, text, images, filePrefix = "glasses-photo")
        val response = try {
            requestOn(read.socket, Methods.CHAT_SEND, params)
        } catch (cancelled: CancellationException) {
            releasePending()
            currentCoroutineContext().ensureActive()
            return false
        } catch (_: Exception) {
            releasePending()
            return false
        }
        return synchronized(catalogLock) {
            if (!response.ok || !isCurrent(read) || revision != sessionRevision) {
                releasePending()
                // A successful delivery to the original conversation must not be retried in the new one.
                return@synchronized response.ok
            }
            response.payload.string("runId")?.let { accepted ->
                _toolRun.update { existing ->
                    if (existing?.runId == pendingRun && existing.gateway == ownerGateway && existing.session == ownerKey && accepted != pendingRun) {
                        existing.copy(runId = accepted, calls = emptyList())
                    } else existing
                }
            }
            val displayText = if (text.isEmpty() && images.isNotEmpty()) "Foto" else text
            val userMessage = ChatMessage(localMessageId ?: UUID.randomUUID().toString(), Role.User, displayText, clock(), voice = voice)
            _messages.update { it + userMessage }
            _chatEvents.tryEmit(ChatEvent.Message(userMessage, sessionKey = ownerKey))
            synchronized(runLock) {
                if (activeMessageId == assistantMessageId) {
                    activeRunId = response.payload.string("runId")
                    _agentActivity.value = AgentActivity.Thinking
                    _chatEvents.tryEmit(ChatEvent.Thinking(assistantMessageId))
                }
            }
            true
        }
    }

    /** Picker settings refresh from the gateway after the command; a queued command is not confirmation. */
    suspend fun sendSlashCommand(
        command: String,
        voice: Boolean = false,
        expectedGateway: String? = null,
        expectedSession: String? = null,
        expectedSelection: String? = null,
    ): Boolean {
        val trimmed = command.trim()
        val key = _currentSessionKey.value
        val gateway = gatewayRead()
        val sent = sendMessage(trimmed, voice = voice, expectedGateway = expectedGateway, expectedSession = expectedSession,
            localMessageId = null, expectedSelection = expectedSelection)
        if (sent && gateway != null && trimmed.substringBefore(' ') in PICKER_COMMANDS) {
            scope.launch {
                delay(MODEL_REFRESH_DELAY_MS)
                withTimeoutOrNull(requestTimeoutMs) { agentActivity.first { it == AgentActivity.Ready } }
                if (isCurrent(gateway) && key == _currentSessionKey.value) {
                    runCatching { refreshModels() }
                }
            }
        }
        return sent
    }

    private val _sessionListProblem = MutableStateFlow<String?>(null)

    /**
     * Why the gateway refused the last session list - its code and message, never a payload - or
     * null once a list came. The list stays the one before, so without this a refusal looks like a
     * gateway without sessions (2.x `GatewayDiagnostics`, shown in SYSTEM LINK).
     */
    val sessionListProblem: StateFlow<String?> = _sessionListProblem.asStateFlow()

    suspend fun refreshSessions(): List<SessionInfo> {
        val read = gatewayRead() ?: return _sessions.value
        val (refresh, ownsRefresh) =
            synchronized(catalogLock) {
                val active = pendingSessionRefresh
                if (active != null && active.gateway == read) {
                    active to false
                } else {
                    val next = SessionRefresh(read)
                    pendingSessionRefresh = next
                    next to true
                }
            }
        if (!ownsRefresh) return refresh.result.await()

        try {
            val result = refreshSessionsOn(read)
            refresh.result.complete(result)
            return result
        } catch (error: Throwable) {
            refresh.result.completeExceptionally(error)
            throw error
        } finally {
            synchronized(catalogLock) {
                if (pendingSessionRefresh === refresh) pendingSessionRefresh = null
            }
        }
    }

    private suspend fun refreshSessionsOn(read: GatewayRead): List<SessionInfo> {
        val filters = sessionListFilters(read.webSocketUrl)
        val catalog = listAgentsOn(read)
        val agentIds = catalog?.agents.orEmpty().map { it.id }.distinctBy { it.lowercase() }
        val permits = Semaphore(SESSION_LOAD_CONCURRENCY)
        val scoped =
            coroutineScope {
                agentIds.map { id ->
                    async { permits.withPermit { id to readSessionList(read, filters, id) } }
                }.awaitAll()
            }
        val successful = scoped.filter { it.second.payload != null }
        val fallback = if (successful.isEmpty() && isCurrent(read)) readSessionList(read, filters, null) else null
        val fallbackRows = fallback?.payload?.let { parseSessionRows(it, null) }
        val scopedRows = successful.flatMap { (agent, reply) ->
            parseSessionRows(checkNotNull(reply.payload), agent)
        }
        val partial = successful.size < scoped.size
        val successfulIds = successful.mapTo(mutableSetOf()) { it.first.lowercase() }

        return synchronized(catalogLock) {
            if (!isCurrent(read)) return@synchronized _sessions.value
            if (successful.isEmpty() && fallbackRows == null) {
                _sessionListProblem.value =
                    fallback?.problem ?: scoped.firstNotNullOfOrNull { it.second.problem } ?: "refused"
                return@synchronized _sessions.value
            }
            val retained =
                if (partial) {
                    _sessions.value.filter { session ->
                        (session.agentId ?: agentIdFromSessionKey(session.key))?.lowercase() !in successfulIds
                    }
                } else {
                    emptyList()
                }
            val rows = scopedRows + fallbackRows.orEmpty() + retained
            val deduped = dedupeSessions(rows, _currentSessionKey.value, _unreadSessions.value.keys)
            _sessions.value = deduped
            log("session list loaded: " + deduped.size)
            _sessionListProblem.value = if (partial) "some agent session lists unavailable" else null
            deduped
        }
    }

    private suspend fun readSessionList(
        read: GatewayRead,
        filters: Map<String, Boolean>,
        agentId: String?,
        includeDerivedTitles: Boolean = true,
    ): SessionListReply {
        val response =
            try {
                requestOn(
                    read.socket,
                    Methods.SESSIONS_LIST,
                    buildJsonObject {
                        put("includeDerivedTitles", includeDerivedTitles)
                        filters.forEach { (name, value) -> put(name, value) }
                        if (agentId != null) put("agentId", agentId)
                    },
                )
            } catch (_: TimeoutCancellationException) {
                return SessionListReply(null, "no answer in time")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return SessionListReply(null, "connection lost")
            }
        if (!response.ok) {
            val problem =
                listOfNotNull(response.errorCode, response.errorMessage)
                    .joinToString(": ")
                    .ifEmpty { "refused" }
                    .take(MAX_PROBLEM_CHARS)
            return SessionListReply(null, problem)
        }
        if (response.payload.arrayOrNull("sessions") == null) return SessionListReply(null, "no session list")
        return SessionListReply(response.payload)
    }

    private fun parseSessionRows(
        payload: JsonObject,
        scopedAgentId: String?,
    ): List<SessionInfo> =
        payload.arrayOrNull("sessions").orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val key = obj.string("key") ?: obj.string("sessionKey") ?: return@mapNotNull null
            SessionInfo(
                key = key,
                displayName = obj.string("displayName"),
                label = obj.string("label"),
                derivedTitle = obj.string("derivedTitle"),
                updatedAt = obj.long("updatedAt"),
                kind = obj.string("kind"),
                agentId = obj.string("agentId") ?: agentIdFromSessionKey(key) ?: scopedAgentId,
                origin = obj.string("origin"),
                deliveryContext = obj.objectOrNull("deliveryContext"),
                usage = SessionContextUsage.fromRow(obj),
            )
        }

    /** Opens a separate session for the active agent, leaving the previous session on the gateway. */
    suspend fun createSession(): Boolean {
        if (!sessionCreation.tryLock()) return false
        try {
            val read = gatewayRead() ?: return false
            val (key, revision, agentId) = synchronized(catalogLock) {
                if (!isCurrent(read)) return false
                val key = _currentSessionKey.value ?: MAIN_SESSION
                val agent = agentIdFromSessionKey(key)
                    ?: _sessions.value.firstOrNull { it.key == key }?.agentId
                    ?: _modelOptions.value.sessionAgentId
                    ?: _agentCatalog.value?.reportedDefaultId
                Triple(key, sessionRevision, agent)
            }
            val response = requestOn(
                read.socket,
                Methods.SESSIONS_CREATE,
                buildJsonObject { agentId?.takeIf(String::isNotBlank)?.let { put("agentId", it) } },
            )
            val newKey = response.payload.string("key")?.trim()
            if (!response.ok || newKey.isNullOrEmpty() || newKey.equals(key, ignoreCase = true)) {
                log("sessions.create did not return a new session key")
                return false
            }
            synchronized(catalogLock) {
                if (!isCurrent(read) || sessionRevision != revision) return false
                selectSessionKey(newKey, remember = true)
                historyLimit = HISTORY_PAGE
                _messages.value = emptyList()
                if (_sessions.value.none { it.key == newKey }) {
                    val session = SessionInfo(newKey, updatedAt = clock(), agentId = agentIdFromSessionKey(newKey) ?: agentId)
                    _sessions.value = listOf(session) + _sessions.value
                }
                emitSessionChanged(newKey)
                _chatEvents.tryEmit(ChatEvent.History(emptyList()))
            }
            resubscribeMessages(from = key, to = newKey)
            scope.launch { runCatching { refreshModels() } }
            scope.launch { runCatching { refreshSessions() } }
            return true
        } finally {
            sessionCreation.unlock()
        }
    }

    /**
     * Message events for a session reach only subscribed connections: without this, runs
     * started elsewhere (a terminal, the web UI) stay invisible in the app.
     */
    private suspend fun subscribeMessages(read: GatewayRead, key: String) {
        val subscribed = subscribeSessionEvents(read, Methods.SESSIONS_MESSAGES_SUBSCRIBE, buildJsonObject { put("key", key) }) {
            (_currentSessionKey.value ?: MAIN_SESSION) == key
        }
        if (!subscribed && isCurrent(read) && (_currentSessionKey.value ?: MAIN_SESSION) == key) {
            log("sessions.messages.subscribe failed")
        }
    }

    private suspend fun subscribeSessionEvents(
        read: GatewayRead,
        method: String,
        params: JsonObject,
        wanted: () -> Boolean = { true },
    ): Boolean {
        repeat(3) { attempt ->
            if (attempt > 0) delay(SUBSCRIPTION_RETRY_DELAY_MS * attempt)
            if (!isCurrent(read) || !wanted()) return false
            val accepted = try {
                requestOn(read.socket, method, params).ok
            } catch (_: TimeoutCancellationException) {
                false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (accepted) return true
        }
        return false
    }

    private fun resubscribeMessages(
        from: String?,
        to: String,
    ) {
        val read = gatewayRead() ?: return
        scope.launch {
            if (!isCurrent(read) || (_currentSessionKey.value ?: MAIN_SESSION) != to) return@launch
            if (from != null && from != to) {
                runCatching { requestOn(read.socket, Methods.SESSIONS_MESSAGES_UNSUBSCRIBE, buildJsonObject { put("key", from) }) }
            }
            subscribeMessages(read, to)
        }
    }

    /**
     * Adds a message that did not travel through `chat.send`, such as a Live Talk transcript.
     * Local only: the next history load replaces it with what the gateway stored.
     */
    fun appendLocalMessage(
        role: Role,
        content: String,
        voice: Boolean = true,
    ): ChatMessage {
        val message = ChatMessage(UUID.randomUUID().toString(), role, content, clock(), voice = voice)
        upsertMessage(message)
        _chatEvents.tryEmit(ChatEvent.Message(message, sessionKey = currentSessionKey.value))
        return message
    }

    fun switchSession(
        sessionKey: String,
        loadHistory: Boolean = true,
        expectedSelection: String? = null,
    ) {
        val previous = synchronized(catalogLock) {
            if (expectedSelection != null && expectedSelection != selectionStamp) return
            val was = _currentSessionKey.value
            selectSessionKey(sessionKey, remember = true)
            if (was != sessionKey) {
                _messages.value = emptyList()
                historyLimit = HISTORY_PAGE
            }
            was
        }
        _unreadSessions.update { it - sessionKey }
        synchronized(runLock) { if (observedRun) resetRunLocked() }
        emitSessionChanged(sessionKey)
        if (loadHistory) scope.launch { runCatching { loadHistory(sessionKey) } }
        scope.launch { runCatching { refreshModels() } }
        resubscribeMessages(from = previous, to = sessionKey)
    }

    /**
     * Loads the most recent page of history and always publishes it, so stale views clear.
     * Messages that arrived while the request was in flight (a send right after connect, a
     * streaming reply) are kept behind the loaded page instead of being dropped.
     */
    suspend fun loadHistory(sessionKey: String? = null): List<ChatMessage> {
        val read = gatewayRead() ?: return emptyList()
        val key = sessionKey ?: _currentSessionKey.value ?: MAIN_SESSION
        val cursor = synchronized(catalogLock) {
            if (!isCurrent(read) || key != (_currentSessionKey.value ?: MAIN_SESSION)) return emptyList()
            historyCursor(key)
        }
        return loadHistory(read, cursor)
    }

    private data class HistoryCursor(val key: String, val revision: Long, val before: List<ChatMessage>, val limit: Int)

    /** Caller holds catalogLock. The initial connect takes this before the UI can append a first message. */
    private fun historyCursor(key: String) = HistoryCursor(key, ++historyRevision, _messages.value, historyLimit)

    private suspend fun loadHistory(read: GatewayRead, cursor: HistoryCursor): List<ChatMessage> {
        val (key, revision, before, limit) = cursor
        val response = readHistory(read, key, limit) ?: return emptyList()
        val parsed = parseHistory(response.payload)
        return synchronized(catalogLock) {
            if (!isCurrent(read) || key != (_currentSessionKey.value ?: MAIN_SESSION) || revision != historyRevision) {
                return emptyList()
            }
            val previous = before.associateBy { it.id }
            var loaded = emptyList<ChatMessage>()
            _messages.update { current ->
                val latest = current.associateBy { it.id }
                val modified = before.filter { old -> latest[old.id]?.let { it != old } == true }
                loaded = reuseHistoryIds(parsed, current + modified, gatewayFingerprint(read.webSocketUrl), key, clock).map { row ->
                    latest[row.id]?.let { it.copy(work = row.work ?: it.work, timestampKnown = row.timestampKnown) } ?: row
                }
                val published = loaded.mapTo(HashSet()) { it.id }
                loaded + current.filter { it != previous[it.id] && it.id !in published }
            }
            _chatEvents.tryEmit(ChatEvent.History(loaded))
            loaded
        }
    }

    private suspend fun readHistory(read: GatewayRead, key: String, limit: Int): GatewayFrame.Response? =
        try {
            val params = buildJsonObject {
                put("sessionKey", key)
                put("limit", limit)
            }
            val response = requestOn(read.socket, Methods.CHAT_HISTORY, params)
            response.takeIf { it.ok }
        } catch (_: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            log("chat.history failed: ${failure.javaClass.simpleName}")
            null
        }

    /** Request a larger server window and prepend only rows before the current history anchor. */
    suspend fun loadMoreHistory(): MoreHistory {
        val read = gatewayRead() ?: return MoreHistory(0, true)
        val key: String
        val revision: Long
        val limit: Int
        synchronized(catalogLock) {
            if (!isCurrent(read)) return MoreHistory(0, true)
            key = _currentSessionKey.value ?: MAIN_SESSION
            revision = historyRevision
            limit = (historyLimit + HISTORY_PAGE).coerceAtMost(HISTORY_MAX)
        }
        val response = readHistory(read, key, limit) ?: return MoreHistory(0, true)
        val parsed = parseHistory(response.payload)
        return synchronized(catalogLock) {
            if (!isCurrent(read) || revision != historyRevision || key != (_currentSessionKey.value ?: MAIN_SESSION)) {
                return MoreHistory(0, true)
            }
            historyRevision++
            historyLimit = limit
            var prepended = 0
            _messages.update { current ->
                // This window grows at the beginning. Match repeated untimed rows from its tail.
                val loaded = reuseHistoryIds(parsed.asReversed(), current.asReversed(), gatewayFingerprint(read.webSocketUrl), key, clock).asReversed()
                val anchor = if (current.isEmpty()) loaded.size else loaded.indexOfFirst { it.id == current.first().id }
                prepended = anchor.coerceAtLeast(0)
                loaded.take(prepended) + current
            }
            val rawSize = response.payload.arrayOrNull("messages").orEmpty().size
            MoreHistory(prepended, limit < HISTORY_MAX && rawSize >= limit)
        }
    }

    suspend fun refreshModels(view: String = "default") {
        val read = gatewayRead() ?: return
        val (key, ticket) = synchronized(catalogLock) { (_currentSessionKey.value ?: MAIN_SESSION) to ++modelRefresh }
        val agentId =
            _sessions.value.firstOrNull { it.key == key }?.agentId?.takeIf { it.isNotBlank() }
                ?: agentIdFromSessionKey(key)
                ?: listAgentsOn(read)?.defaultId
                ?: if (key == MAIN_SESSION) "main" else null
        if (!currentModelRead(read, key, ticket)) return

        val (parsed, sessionReply) = coroutineScope {
            val models = async {
                val response = try {
                    requestOn(
                        read.socket,
                        Methods.MODELS_LIST,
                        buildJsonObject {
                            put("view", view)
                            if (agentId != null) put("agentId", agentId)
                        },
                    )
                } catch (_: TimeoutCancellationException) {
                    null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                if (response?.ok == true && response.payload.arrayOrNull("models") != null) {
                    ModelCatalog.parse(response.payload)
                } else {
                    null
                }
            }
            val settings = async {
                readSessionList(read, sessionListFilters(read.webSocketUrl), agentId, includeDerivedTitles = false)
            }
            models.await() to settings.await()
        }
        synchronized(catalogLock) {
            if (!currentModelRead(read, key, ticket)) return
            val previous = _modelOptions.value
            val options = parsed?.options ?: previous.options
            val payload = sessionReply.payload
            if (payload == null) {
                // A failed read cannot change the last confirmed settings for this session.
                _modelOptions.value = previous.copy(options = options)
                return
            }
            val settings = ModelCatalog.sessionModelSettings(payload, key, allowScopedDefaults = agentId != null, requestedAgent = agentId)
            val lookupOptions =
                if (settings.ref?.contains('/') == true || (agentId != null && parsed != null)) options else emptyList()
            val current = ModelCatalog.resolveCurrent(lookupOptions, settings.ref, null)
            val levels = settings.thinkingLevels.ifEmpty {
                current?.second?.lowercase()?.let { parsed?.modelThinkingLevels?.get(it) }.orEmpty()
            }
            _modelOptions.value = ModelOptions(
                options,
                current?.first ?: GATEWAY_STANDARD,
                current?.second,
                settings.thinkingLevel,
                settings.fastMode,
                levels,
                settings.effectiveFastMode,
                settings.reportedAgent,
            )
        }
    }

    private fun selectSessionKey(key: String, remember: Boolean = false) {
        synchronized(catalogLock) {
            sessionRevision++
            historyRevision++
            liveHistoryJob?.cancel()
            liveHistoryJob = null
            if (remember || key != _currentSessionKey.value) _toolRun.value = null
            if (remember) currentGatewayFingerprint?.let { saveLastSession(it, key) }
            if (_currentSessionKey.value == key) return
            modelRefresh++
            _modelOptions.value = defaultModelOptions()
            _currentSessionKey.value = key
        }
    }

    /** Takes one snapshot under the same lock used to reset settings on gateway/session changes. */
    fun chatSessionMetadata(gateway: String?, session: String?): ChatSessionMetadata? = synchronized(catalogLock) {
        if (gateway == null || session == null || gateway != currentGatewayFingerprint ||
            session != _currentSessionKey.value || _connectionState.value !is ConnectionState.Connected) return@synchronized null
        val catalog = _agentCatalog.value
        val settings = _modelOptions.value
        val id = settings.sessionAgentId ?: _sessions.value.firstOrNull { it.key == session }?.agentId?.trim()?.takeIf(String::isNotEmpty)
            ?: agentIdFromSessionKey(session) ?: catalog?.reportedDefaultId
        val agent = catalog?.agents?.firstOrNull { it.id.equals(id, ignoreCase = true) }
            ?.name?.trim()?.takeIf(String::isNotEmpty) ?: id
        ChatSessionMetadata(agent, settings.currentLabel.takeIf { settings.currentRef != null }, settings.thinkingLevel)
    }

    private fun currentModelRead(read: GatewayRead, key: String, ticket: Long): Boolean =
        synchronized(catalogLock) {
            isCurrent(read) && ticket == modelRefresh && key == (_currentSessionKey.value ?: MAIN_SESSION)
        }

    /** Stable identity of the configured route, including while its socket is offline. */
    val currentGatewayFingerprint: String?
        get() = config?.webSocketUrl?.let(::gatewayFingerprint)

    private fun gatewayFingerprint(url: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(url.encodeToByteArray()),
        )

    private fun gatewayRead(expectedGatewayFingerprint: String): GatewayRead? =
        gatewayRead()?.takeIf { gatewayFingerprint(it.webSocketUrl) == expectedGatewayFingerprint }

    private fun gatewayRead(): GatewayRead? {
        val gen = generation.get()
        val wire = socket ?: return null
        val url = config?.webSocketUrl ?: return null
        val read = GatewayRead(wire, gen, url)
        return read.takeIf { isCurrent(it) }
    }

    private fun isCurrent(read: GatewayRead): Boolean =
        generation.get() == read.generation && socket === read.socket &&
            _connectionState.value is ConnectionState.Connected

    private fun agentIdFromSessionKey(key: String): String? {
        val parts = key.split(':', limit = 3)
        if (parts.size < 3 || parts.first() != "agent") return null
        return parts[1].trim().takeIf(String::isNotBlank)
    }

    // ---- socket lifecycle ----

    private fun openSocket(gen: Long) {
        val cfg = config ?: return
        val selection = gatewaySelection.value
        setSocketState(ConnectionState.Connecting)
        // The gateway admits `openclaw-control-ui` only with a browser Origin it trusts; the
        // gateway's own host is the one every gateway accepts without extra configuration.
        val request =
            Request
                .Builder()
                .url(cfg.webSocketUrl)
                .header("Origin", cfg.originUrl)
                .apply {
                    runCatching { handshakeHeaders(cfg.originUrl) }
                        .getOrDefault(emptyMap())
                        .forEach { (name, value) -> if (value.isNotBlank()) header(name, value) }
                }.build()
        socket =
            httpClient.newWebSocket(
                request,
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        if (!isCurrent(gen, webSocket)) return
                        setSocketState(ConnectionState.Authenticating)
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        if (isCurrent(gen, webSocket)) handleFrame(gen, text)
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        bytes: ByteString,
                    ) {
                        if (isCurrent(gen, webSocket)) handleFrame(gen, bytes.utf8())
                    }

                    override fun onClosing(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        webSocket.close(NORMAL_CLOSURE, null)
                    }

                    override fun onClosed(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        if (!isCurrent(gen, webSocket)) return
                        socket = null
                        log("socket closed: $code $reason")
                        setSocketState(ConnectionState.Disconnected)
                        onConnectionLost("Closed")
                        if (shouldReconnect) scheduleReconnect(gen)
                    }

                    override fun onFailure(
                        webSocket: WebSocket,
                        t: Throwable,
                        response: Response?,
                    ) {
                        if (!isCurrent(gen, webSocket)) return
                        socket = null
                        log("socket failure: ${t.javaClass.simpleName}: ${t.message} (http ${response?.code})")
                        response?.code?.let { _handshakeRejections.tryEmit(HandshakeRejection(cfg.originUrl, it, selection)) }
                        setSocketState(ConnectionState.Error("Gateway connection failed"))
                        onConnectionLost("Connection lost")
                        if (shouldReconnect) scheduleReconnect(gen)
                    }
                },
            )
    }

    private fun isCurrent(
        gen: Long,
        webSocket: WebSocket,
    ): Boolean = gen == generation.get() && socket === webSocket

    /**
     * Socket-level states never hide an auth verdict: "pairing required" stays visible while the
     * client polls for approval and "authentication failed" stays until the next [connect].
     */
    private fun setSocketState(state: ConnectionState) {
        _connectionState.value = authVerdict ?: state
    }

    private fun onConnectionLost(reason: String) {
        resetRun()
        failAllPending(reason)
    }

    /** The next reconnect: which attempt and when (clock ms); null while none is waiting (2.x retry line). */
    data class Retry(
        val attempt: Int,
        val atMs: Long,
    )

    private val _retry = MutableStateFlow<Retry?>(null)
    val retry: StateFlow<Retry?> = _retry.asStateFlow()
    private var retryJob: Job? = null

    /** Reconnects at once instead of waiting for the next attempt (2.x "Retry now"). */
    fun retryNow() {
        val waiting = retryJob ?: return
        waiting.cancel()
        retryJob = null
        _retry.value = null
        if (!shouldReconnect) return
        log("reconnect now")
        openSocket(generation.incrementAndGet())
    }

    /** Resumes a stopped gateway login after the user renewed access to its proxy. */
    fun retryAfterAuthentication() {
        when (val state = _connectionState.value) {
            ConnectionState.Connecting, ConnectionState.Authenticating, is ConnectionState.Connected -> return
            is ConnectionState.Error -> {
                if (state === authVerdict) {
                    config?.let(::connect)
                    return
                }
            }
            else -> Unit
        }
        retryNow()
    }

    private fun scheduleReconnect(gen: Long) {
        val wait = backoff.nextDelayMs()
        _retry.value = Retry(backoff.attempts, clock() + wait)
        retryJob?.cancel()
        retryJob =
            scope.launch {
                delay(wait)
                _retry.value = null
                retryJob = null
                if (!shouldReconnect || gen != generation.get()) return@launch
                val state = _connectionState.value
                if (state is ConnectionState.Disconnected ||
                    state is ConnectionState.Error ||
                    state is ConnectionState.PairingRequired
                ) {
                    openSocket(generation.incrementAndGet())
                }
            }
    }

    private fun handleFrame(
        gen: Long,
        text: String,
    ) {
        when (val frame = GatewayFrames.parse(text)) {
            is GatewayFrame.Response -> pending.remove(frame.id)?.complete(frame)
            is GatewayFrame.Event -> handleEvent(gen, frame)
            null -> log("unknown frame ignored")
        }
    }

    private fun handleEvent(
        gen: Long,
        event: GatewayFrame.Event,
    ) {
        when (event.name) {
            Events.CONNECT_CHALLENGE -> {
                challengeNonce = event.payload.string("nonce")
                scope.launch { performAuth(gen) }
            }
            Events.CHAT -> handleChatEvent(gen, event.payload)
            Events.SESSION_MESSAGE -> handleSessionMessage(gen, event.payload)
            Events.SESSIONS_CHANGED -> {
                if (event.payload.string("phase") == "message" && event.payload.string("messageId") == null) {
                    refreshLiveHistory(gen, event.payload.string("sessionKey"))
                }
            }
            Events.AGENT -> handleAgentEvent(gen, event.payload)
            else -> Unit
        }
        _rawEvents.tryEmit(event)
    }

    private fun handleSessionMessage(gen: Long, payload: JsonObject?) {
        val key = payload.string("sessionKey") ?: return
        val message = payload.objectOrNull("message")
        if (message.string("role") != "assistant") return
        val current = replyNotices.canonicalKey(_currentSessionKey.value ?: MAIN_SESSION)
        if (rosterReplyGeneration.get() == gen || replyNotices.canonicalKey(key) == current) {
            emitAssistantReply(gen, payload, ReplySource.ROSTER)
        }
        val runId = payload.string("runId") ?: message.string("runId") ?: message.objectOrNull("__openclaw").string("runId")
        val alreadyStreaming = synchronized(runLock) {
            activeMessageId != null && (runId == null || runId == activeRunId)
        }
        if (message.objectOrNull("openclawAutomation").string("kind") == "cron" || !alreadyStreaming) {
            refreshLiveHistory(gen, key)
        }
    }

    /** Fetch the canonical page once committed-message events settle, only for the same open chat. */
    private fun refreshLiveHistory(gen: Long, eventKey: String?) {
        eventKey ?: return
        val read = gatewayRead()?.takeIf { it.generation == gen } ?: return
        synchronized(catalogLock) {
            val key = _currentSessionKey.value ?: MAIN_SESSION
            if (!isCurrent(read) || replyNotices.canonicalKey(eventKey) != replyNotices.canonicalKey(key)) return
            val revision = sessionRevision
            liveHistoryJob?.cancel()
            liveHistoryJob = scope.launch {
                delay(LIVE_HISTORY_DELAY_MS)
                val cursor = synchronized(catalogLock) {
                    if (!isCurrent(read) || revision != sessionRevision) return@launch
                    historyCursor(key)
                }
                loadHistory(read, cursor)
            }
        }
    }

    /** `agent` events carry the run lifecycle and tool use of the current session. */
    private fun handleAgentEvent(gen: Long, payload: JsonObject?) {
        payload ?: return
        val eventSessionKey = payload.string("sessionKey")
        val currentKey = _currentSessionKey.value
        if (eventSessionKey != null && currentKey != null && eventSessionKey != currentKey) return
        val runId = payload.string("runId")
        val data = payload.objectOrNull("data")
        val phase = data.string("phase")
        if (payload.string("stream") in setOf("tool", "item") && data != null && currentKey != null && runId != null) {
            val owned = synchronized(runLock) { activeRunId == runId || assistantStreamRunId == runId }
            synchronized(catalogLock) {
                val gateway = currentGatewayFingerprint
                val bound = _toolRun.value?.let { it.gateway == gateway && it.session == currentKey && it.runId == runId } == true
                // Without a session field only an exact, previously registered owner is authoritative.
                val keyMatches = eventSessionKey?.let { replyNotices.canonicalKey(it) == replyNotices.canonicalKey(currentKey) } ?: bound
                if ((owned || bound) && keyMatches && gateway != null && gen == generation.get() && _currentSessionKey.value == currentKey) {
                    _toolRun.update { mergeLiveTool(it, gateway, currentKey, runId, data) }
                }
            }
        }
        when (payload.string("stream")) {
            "lifecycle" ->
                when (phase) {
                    "start" ->
                        synchronized(runLock) {
                            if (activeMessageId == null && activeRunId == null) {
                                activeRunId = runId
                                observedRun = true
                                _agentActivity.value = AgentActivity.Thinking
                            }
                        }
                    "end", "error" -> {
                        _toolRun.update { run ->
                            if (run != null && run.runId == runId && run.gateway == currentGatewayFingerprint && run.session == currentKey && gen == generation.get()) run.copy(ended = true) else run
                        }
                        val finished =
                            synchronized(runLock) {
                                val mine = runId != null && runId == activeRunId
                                if ((mine || activeRunId == null) && activeMessageId == null) {
                                    resetRunLocked()
                                    true
                                } else {
                                    false
                                }
                            }
                        if (finished) _agentTask.value = null
                    }
                }
            "tool" ->
                when (phase) {
                    "start", "input_delta" -> _agentTask.value = data.string("name") ?: _agentTask.value
                    "end", "error" -> _agentTask.value = null
                }
        }
    }

    private suspend fun performAuth(gen: Long) {
        val cfg = config ?: return
        val nonce = challengeNonce
        if (nonce == null) {
            _connectionState.value = ConnectionState.Error("No challenge nonce")
            return
        }
        val signedAt = clock()
        val params =
            buildJsonObject {
                put("minProtocol", MIN_PROTOCOL)
                put("maxProtocol", MAX_PROTOCOL)
                putJsonObject("client") {
                    put("id", CLIENT_ID)
                    put("displayName", CLIENT_DISPLAY_NAME)
                    put("version", cfg.clientVersion)
                    // Gateways from 2026.8 compare a same-origin control-ui client's build id with
                    // the web UI they serve and reject stale documents ("reload this page"). "dev"
                    // is the gateway's sentinel for a UI build it did not serve - which a native
                    // client is - so the check is skipped instead of failing every version.
                    put("buildId", CLIENT_BUILD_ID)
                    put("platform", "android")
                    put("mode", CLIENT_MODE)
                }
                putJsonArray("caps") { add(JsonPrimitive("tool-events")) }
                put("role", ROLE)
                putJsonArray("scopes") { SCOPES.forEach { add(it) } }
                // A gateway behind an identity proxy has no token; an empty one would be refused.
                if (cfg.token.isNotBlank()) putJsonObject("auth") { put("token", cfg.token) }
                putJsonObject("device") {
                    put("id", identity.deviceId)
                    put("publicKey", identity.publicKeyBase64Url)
                    put(
                        "signature",
                        identity.signAuthPayload(CLIENT_ID, CLIENT_MODE, ROLE, SCOPES, signedAt, cfg.token, nonce),
                    )
                    put("signedAt", signedAt)
                    put("nonce", nonce)
                    identity.deviceToken?.let { put("deviceToken", it) }
                }
                put("locale", cfg.locale)
                put("userAgent", "jsos-android/${cfg.clientVersion}")
            }
        val response =
            runCatching { request(Methods.CONNECT, params) }.getOrElse {
                // No answer in time: drop the socket, the failure path retries with backoff.
                log("connect request failed: ${it.javaClass.simpleName}: ${it.message}")
                if (gen == generation.get()) socket?.cancel()
                return
            }
        if (gen != generation.get()) return
        if (response.ok) {
            val protocol = response.payload.int("protocol")
            response.payload.string("deviceToken")?.let { identity.deviceToken = it }
            val mainKey =
                response.payload
                    .objectOrNull(
                        "snapshot",
                    ).objectOrNull("sessionDefaults")
                    .string("mainSessionKey")
            replyNotices.mainKey = mainKey ?: MAIN_SESSION
            val initialHistory = synchronized(catalogLock) {
                if (gen != generation.get()) return
                accessGrant = SessionAccessGrant.fromHello(response.payload)
                if (_currentSessionKey.value == null) {
                    val previous = readLastSession(gatewayFingerprint(cfg.webSocketUrl))?.takeIf { it.isNotBlank() }
                    (previous ?: mainKey)?.let { selectSessionKey(it) }
                }
                historyCursor(_currentSessionKey.value ?: MAIN_SESSION)
            }
            log("connected: protocol $protocol, deviceToken=${response.payload.string("deviceToken") != null}")
            backoff.reset()
            _retry.value = null
            authVerdict = null
            val hasRosterReplies =
                response.payload.objectOrNull("features").arrayOrNull("events").orEmpty().any { event ->
                    (event as? JsonPrimitive)?.contentOrNull == Events.SESSION_MESSAGE
                }
            if (hasRosterReplies) rosterReplyGeneration.set(gen)
            _connectionState.value = ConnectionState.Connected(protocol)
            if (hasRosterReplies) scope.launch { subscribeReplyRoster(gen) }
            emitSessionChanged(_currentSessionKey.value)
            scope.launch {
                val read = gatewayRead()?.takeIf { it.generation == gen } ?: return@launch
                runCatching { loadHistory(read, initialHistory) }
            }
            scope.launch { runCatching { refreshModels() } }
            scope.launch {
                val read = gatewayRead()?.takeIf { it.generation == gen } ?: return@launch
                subscribeMessages(read, _currentSessionKey.value ?: MAIN_SESSION)
            }
        } else {
            val code = response.errorCode ?: ""
            val message = response.errorMessage ?: "Authentication failed"
            log("connect refused: code=$code message=$message")
            val verdict =
                if (code == "pairing_required" || message.contains("pair", ignoreCase = true)) {
                    ConnectionState.PairingRequired("Pairing required")
                } else {
                    shouldReconnect = false
                    ConnectionState.Error("Authentication failed")
                }
            authVerdict = verdict
            _connectionState.value = verdict
            socket?.close(NORMAL_CLOSURE, "Auth failed")
            // Retry from here as well: a gateway that ignores the close handshake would otherwise
            // hold the next pairing attempt until OkHttp gives up on the socket.
            if (shouldReconnect) scheduleReconnect(gen)
        }
    }

    private suspend fun subscribeReplyRoster(gen: Long) {
        val read = gatewayRead()?.takeIf { it.generation == gen } ?: return
        if (!subscribeSessionEvents(read, Methods.SESSIONS_SUBSCRIBE, buildJsonObject {})) {
            if (rosterReplyGeneration.compareAndSet(gen, NO_REPLY_ROSTER)) log("sessions.subscribe failed")
        }
    }

    // ---- chat streaming ----

    // ---- side runs: other sessions, for extensions (see SideRunEvent) ----

    private class SideRun(
        val tag: String,
        val sessionKey: String,
        val gateway: GatewayRead?,
    ) {
        val content = StringBuilder()

        @Volatile var stopRequested = false
        var timedOutAt = 0L
        var lateExpiry: Job? = null
    }

    private val sideRunLock = Any()
    private val activeSideRuns = HashMap<String, SideRun>()
    private val lateSideRuns = LinkedHashMap<String, SideRun>()
    private val _sideRuns = MutableSharedFlow<SideRunEvent>(extraBufferCapacity = 64)
    val sideRuns: SharedFlow<SideRunEvent> = _sideRuns.asSharedFlow()

    /**
     * Sends [text] into [sessionKey] (optionally as [agentId], with [settings] applied first) and
     * reports that run on [sideRuns] under [tag], without changing the open session. True when the
     * gateway accepted it.
     */
    suspend fun sendToSession(
        tag: String,
        sessionKey: String,
        text: String,
        images: List<ImageAttachment> = emptyList(),
        agentId: String? = null,
        settings: SessionSettings? = null,
        /** The same key for a retry of the same message, so the gateway runs it once. */
        idempotencyKey: String? = null,
        /** When present, both the send and its events are bound to this gateway connection. */
        expectedGatewayFingerprint: String? = null,
    ): Boolean {
        val gateway = expectedGatewayFingerprint?.let(::gatewayRead)
        if (expectedGatewayFingerprint != null && gateway == null) {
            _sideRuns.emit(SideRunEvent.Error(tag, "the original gateway is not connected", requestNotSent = true))
            return false
        }
        val key = sessionKey.trim().ifBlank { MAIN_SESSION }
        var sendStarted = false
        try {
            if (settings != null && !patchSession(key, agentId, settings, gateway)) {
                _sideRuns.emit(SideRunEvent.Error(tag, "session settings update failed"))
                return false
            }
            val requestId = idempotencyKey?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            replyNotices.suppress(requestId)
            val params = chatSendParams(key, requestId, text, images, filePrefix = "room", agentId = agentId)
            sendStarted = true
            val response = requestForSideRun(gateway, Methods.CHAT_SEND, params)
            val runId = response.payload.string("runId")
            if (!response.ok || runId.isNullOrBlank()) {
                _sideRuns.emit(
                    SideRunEvent.Error(tag, "the gateway did not confirm the run", deliveryUncertain = response.ok),
                )
                return false
            }
            val run = SideRun(tag, key, gateway)
            if (!registerSideRun(runId, run)) {
                _sideRuns.emit(SideRunEvent.Error(tag, "gateway changed after acceptance", deliveryUncertain = true))
                return false
            }
            _sideRuns.emit(SideRunEvent.Accepted(tag, runId, key))
            scheduleSideRunTimeout(runId, run)
            return true
        } catch (_: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            val message = if (sendStarted) "gateway acknowledgement timed out" else "session settings update timed out"
            _sideRuns.emit(SideRunEvent.Error(tag, message, deliveryUncertain = sendStarted))
            return false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _sideRuns.emit(SideRunEvent.Error(tag, "delivery failed", deliveryUncertain = sendStarted))
            return false
        }
    }

    private suspend fun requestForSideRun(
        gateway: GatewayRead?,
        method: String,
        params: JsonObject,
    ): GatewayFrame.Response =
        if (gateway == null) {
            request(method, params)
        } else {
            check(isCurrent(gateway)) { "Connection changed" }
            requestOn(gateway.socket, method, params)
        }

    private fun registerSideRun(runId: String, run: SideRun): Boolean {
        synchronized(sideRunLock) {
            if (run.gateway != null && !isCurrent(run.gateway)) return false
            activeSideRuns[runId] = run
        }
        replyNotices.suppress(runId)
        return true
    }

    /**
     * Follows a side run the gateway accepted before this client (or the app) restarted: its end
     * reports under [tag] again, or it times out as a new one would.
     */
    fun watchSideRun(
        tag: String,
        runId: String,
        sessionKey: String,
        expectedGatewayFingerprint: String? = null,
    ): Boolean {
        if (runId.isBlank()) return false
        val gateway = expectedGatewayFingerprint?.let(::gatewayRead)
        if (expectedGatewayFingerprint != null && gateway == null) return false
        val run = SideRun(tag, sessionKey.trim().ifBlank { MAIN_SESSION }, gateway)
        if (!registerSideRun(runId, run)) return false
        scheduleSideRunTimeout(runId, run)
        return true
    }

    /**
     * Resets [key] on the gateway (optionally as [agentId]) and returns the fresh key; null when
     * refused. The open session is not touched - for side runs (a room of agents).
     */
    suspend fun resetSessionKey(
        key: String,
        agentId: String? = null,
    ): String? {
        val response =
            runCatching {
                request(
                    Methods.SESSIONS_RESET,
                    buildJsonObject {
                        put("key", key)
                        agentId?.trim()?.takeIf { it.isNotBlank() }?.let { put("agentId", it) }
                    },
                )
            }.getOrNull() ?: return null
        return if (response.ok) response.payload.string("key") ?: key else null
    }

    /** Reads the actual session row on the selected connection. No access is inferred from a requested scope. */
    suspend fun readSessionAccess(gatewayFingerprint: String, sessionKey: String): SessionAccess? {
        val read = gatewayRead(gatewayFingerprint) ?: return null
        val (revision, grant) = synchronized(catalogLock) {
            if (!isCurrent(read) || currentSessionKey.value != sessionKey) return null
            sessionRevision to accessGrant
        }
        val agent = sessions.value.firstOrNull { it.key == sessionKey }?.agentId ?: agentIdFromSessionKey(sessionKey)
        val row = if (grant.describe) {
            val result = requestOn(read.socket, Methods.SESSIONS_DESCRIBE, buildJsonObject {
                put("key", sessionKey)
                if (agent != null) put("agentId", agent)
            })
            if (!result.ok) return null
            result.payload.objectOrNull("session")?.takeIf { it.string("key") == sessionKey }
        } else {
            // Older gateways can expose the row through the agent-scoped list.
            val rows = readSessionList(read, sessionListFilters(read.webSocketUrl), agent, includeDerivedTitles = false)
            rows.payload.arrayOrNull("sessions").orEmpty().filterIsInstance<JsonObject>()
                .singleOrNull { it.string("key") == sessionKey }
        } ?: return null
        val owner = row.string("agentId") ?: agent
        val defaultMode = if (owner == null) null else listAgentsOn(read)?.agents?.find { it.id == owner }?.defaultPermissionMode
        return synchronized(catalogLock) {
            if (!isCurrent(read) || currentSessionKey.value != sessionKey || revision != sessionRevision) return null
            grant.snapshot(gatewayFingerprint, sessionKey, row, owner, defaultMode, read.generation, revision)
        }
    }

    /** The expected mode and session id come from the row the user actually opened. */
    suspend fun setSessionAccess(expected: SessionAccess, mode: String?): SessionAccess {
        require(mode == null || SessionAccess.isMode(mode)) { "Unbekannter Zugriffsmodus" }
        val read = checkNotNull(gatewayRead(expected.gatewayFingerprint)) { "Gateway gewechselt" }
        fun ownsSelection() = isCurrent(read) && read.generation == expected.connection &&
            currentSessionKey.value == expected.sessionKey && sessionRevision == expected.revision
        val prior = readSessionAccess(expected.gatewayFingerprint, expected.sessionKey)
        check(prior != null && prior.sessionId == expected.sessionId && prior.selected == expected.selected &&
            prior.agentId == expected.agentId && prior.revision == expected.revision && prior.connection == expected.connection
        ) { "Sitzung oder Zugriff hat sich geändert. Bitte neu öffnen." }
        check(prior.canChange && !prior.pending && (mode != "full" || prior.canSelectFull)) { "Änderung für diese Sitzung nicht erlaubt" }
        if (mode == prior.selected) return prior
        val response = requestOn(read.socket, Methods.SESSIONS_PATCH, buildJsonObject {
            put("key", prior.sessionKey)
            prior.agentId?.let { put("agentId", it) }
            put("expectedSessionId", prior.sessionId)
            put("expectedPermissionMode", prior.selected?.let(::JsonPrimitive) ?: JsonNull)
            put("permissionMode", mode?.let(::JsonPrimitive) ?: JsonNull)
        }, admit = ::ownsSelection)
        check(response.ok) { "Das Gateway hat die Änderung abgelehnt. Bitte den Zugriff neu laden." }
        val confirmed = readSessionAccess(expected.gatewayFingerprint, expected.sessionKey)
        check(confirmed != null && confirmed.connection == prior.connection && confirmed.revision == prior.revision &&
            confirmed.sessionId == prior.sessionId && confirmed.agentId == prior.agentId &&
            (confirmed.pending || confirmed.selected == mode)
        ) { "Die Änderung ist noch nicht bestätigt. Bitte erneut laden." }
        return confirmed
    }

    /** The gateway's configured agents; null when it does not answer (older gateways). */
    suspend fun listAgents(): AgentCatalog? = gatewayRead()?.let { listAgentsOn(it) }

    private suspend fun listAgentsOn(read: GatewayRead): AgentCatalog? {
        val response =
            try {
                requestOn(read.socket, Methods.AGENTS_LIST, buildJsonObject {})
            } catch (_: TimeoutCancellationException) {
                return null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return null
            }
        if (!response.ok || !isCurrent(read)) return null
        val payload = response.payload
        val agents =
            payload
                .arrayOrNull("agents")
                .orEmpty()
                .mapNotNull { element ->
                    val agent = element as? JsonObject ?: return@mapNotNull null
                    val id = agent.string("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val identity = agent.objectOrNull("identity")
                    AgentInfo(
                        id, agent.string("name") ?: identity.string("name"), identity.string("emoji"),
                        agent.string("defaultPermissionMode")?.takeIf(SessionAccess::isMode),
                    )
                }.distinctBy { it.id.lowercase() }
        val catalog = AgentCatalog(
            defaultId = payload.string("defaultId") ?: "main",
            reportedDefaultId = payload.string("defaultId")?.trim()?.takeIf(String::isNotEmpty),
            mainKey = payload.string("mainKey") ?: "main",
            scope = payload.string("scope") ?: "per-sender",
            agents = agents,
        )
        return synchronized(catalogLock) {
            if (isCurrent(read)) catalog.also { _agentCatalog.value = it } else null
        }
    }

    /** Stops the side run started under [tag]; false when none is running. */
    fun stopSideRun(tag: String): Boolean {
        val (runId, run) =
            synchronized(sideRunLock) { activeSideRuns.entries.firstOrNull { it.value.tag == tag }?.toPair() }
                ?: return false
        if (run.stopRequested) return true
        run.stopRequested = true
        scope.launch {
            val stopped =
                runCatching {
                    requestForSideRun(
                        run.gateway,
                        Methods.CHAT_ABORT,
                        buildJsonObject {
                            put("sessionKey", run.sessionKey)
                            put("runId", runId)
                        },
                    ).ok
                }.getOrDefault(false)
            val removed = synchronized(sideRunLock) { activeSideRuns.remove(runId, run) }
            if (removed) {
                _sideRuns.emit(
                    if (stopped) SideRunEvent.Stopped(tag) else SideRunEvent.Error(tag, "stop failed"),
                )
            }
        }
        return true
    }

    /** `sessions.patch` with model and thinking level; null clears to the gateway's default. */
    private suspend fun patchSession(
        key: String,
        agentId: String?,
        settings: SessionSettings,
        gateway: GatewayRead? = null,
    ): Boolean =
        requestForSideRun(
            gateway,
            Methods.SESSIONS_PATCH,
            buildJsonObject {
                put("key", key)
                agentId?.trim()?.takeIf { it.isNotBlank() }?.let { put("agentId", it) }
                put(
                    "model",
                    settings.model
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?.let(::JsonPrimitive) ?: JsonNull,
                )
                put(
                    "thinkingLevel",
                    settings.thinking?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let(
                        ::JsonPrimitive,
                    ) ?: JsonNull,
                )
            },
        ).ok

    private fun scheduleSideRunTimeout(
        runId: String,
        run: SideRun,
    ) {
        scope.launch {
            delay(sideRunTimeoutMs)
            val evicted =
                synchronized(sideRunLock) {
                    if (!activeSideRuns.remove(runId, run)) return@launch
                    run.timedOutAt = clock()
                    lateSideRuns[runId] = run
                    buildList {
                        while (lateSideRuns.size > MAX_LATE_SIDE_RUNS) {
                            val oldest = lateSideRuns.keys.first()
                            lateSideRuns.remove(oldest)?.let(::add)
                        }
                    }
                }
            evicted.forEach { it.lateExpiry?.cancel() }
            run.lateExpiry =
                scope.launch {
                    delay(SIDE_RUN_LATE_RETENTION_MS)
                    synchronized(sideRunLock) { lateSideRuns.remove(runId, run) }
                }
            _sideRuns.emit(SideRunEvent.TimedOut(run.tag))
        }
    }

    /** True when [runId] belongs to a side run; its events then never touch the open session. */
    private fun handleSideRunEvent(
        generation: Long,
        runId: String?,
        state: String,
        payload: JsonObject,
    ): Boolean {
        runId ?: return false
        val (run, late) =
            synchronized(sideRunLock) {
                activeSideRuns[runId]?.let { it to false } ?: lateSideRuns[runId]?.let { it to true }
            } ?: return false
        if (run.gateway != null && (generation != run.gateway.generation || !isCurrent(run.gateway))) return false
        val text = extractText(payload)
        when (state) {
            "delta" ->
                if (text.isNotEmpty() && text != run.content.toString()) {
                    run.content.clear()
                    run.content.append(text)
                    if (!late && !run.stopRequested) _sideRuns.tryEmit(SideRunEvent.Text(run.tag, text))
                }
            "final" -> {
                if (text.isNotEmpty()) {
                    run.content.clear()
                    run.content.append(text)
                }
                val finalText = run.content.toString()
                if (late) {
                    if (finalText.isNotBlank() && synchronized(sideRunLock) { lateSideRuns.remove(runId, run) }) {
                        run.lateExpiry?.cancel()
                        _sideRuns.tryEmit(SideRunEvent.LateFinal(run.tag, finalText))
                    }
                } else if (synchronized(sideRunLock) { activeSideRuns.remove(runId, run) }) {
                    _sideRuns.tryEmit(SideRunEvent.Final(run.tag, finalText))
                }
            }
            "aborted", "error" ->
                if (late) {
                    if (synchronized(sideRunLock) { lateSideRuns.remove(runId, run) }) run.lateExpiry?.cancel()
                } else if (synchronized(sideRunLock) { activeSideRuns.remove(runId, run) }) {
                    _sideRuns.tryEmit(
                        when {
                            state == "aborted" && run.stopRequested -> SideRunEvent.Stopped(run.tag)
                            state == "aborted" -> SideRunEvent.Error(run.tag, "the run was aborted")
                            else -> SideRunEvent.Error(run.tag, "the run failed")
                        },
                    )
                }
        }
        return true
    }

    private fun handleChatEvent(
        gen: Long,
        payload: JsonObject?,
    ) {
        payload ?: return
        val state = payload.string("state") ?: return
        val runId = payload.string("runId")
        if (state == "aborted" || state == "error") runId?.let(replyNotices::suppress)
        if (handleSideRunEvent(gen, runId, state, payload)) return
        val eventSessionKey = payload.string("sessionKey")
        val currentKey = _currentSessionKey.value
        if (eventSessionKey != null && currentKey != null && replyNotices.canonicalKey(eventSessionKey) != replyNotices.canonicalKey(currentKey)) {
            if (state == "final") {
                emitAssistantReply(gen, payload, ReplySource.CHAT)
                _unreadSessions.update { it + (eventSessionKey to (it[eventSessionKey] ?: 0) + 1) }
            }
            synchronized(runLock) {
                if (runId != null && runId == activeRunId && state in TERMINAL_STATES) {
                    activeRunId = null
                    activeMessageId = null
                    clearStreamingLocked()
                    _agentActivity.value = AgentActivity.Ready
                }
            }
            return
        }
        val accepted =
            synchronized(runLock) {
                acceptChatStream(runId, state)
            }
        if (accepted == null) {
            if (state == "final") emitAssistantReply(gen, payload, ReplySource.CHAT)
            return
        }
        val (messageId, previous, matchingRun, streamedAnswer) = accepted
        when (state) {
            "delta" -> {
                val fullText = extractText(payload)
                if (fullText.length > previous.length) {
                    synchronized(runLock) {
                        clearStreamingLocked()
                        streaming.append(fullText)
                        val role = payload.objectOrNull("message").string("role")
                        if (currentKey != null && (eventSessionKey != null || matchingRun) &&
                            (role == null || role == "assistant")
                        ) {
                            assistantStreamRunId = runId
                        }
                    }
                    if (runId != null && currentKey != null && (eventSessionKey != null || matchingRun) &&
                        !replyNotices.hasWoken(currentKey, runId)
                    ) {
                        emitAssistantReply(gen, payload, ReplySource.CHAT, currentKey, fullText, streaming = true)
                    }
                    _agentActivity.value = AgentActivity.Writing
                    _chatEvents.tryEmit(ChatEvent.Stream(messageId, fullText.substring(previous.length), fullText))
                    upsertMessage(ChatMessage(messageId, Role.Assistant, fullText, clock()))
                }
            }
            "final" -> {
                val activeSession = currentKey.takeIf { matchingRun && (eventSessionKey != null || streamedAnswer != null) }
                emitAssistantReply(
                    gen,
                    payload,
                    ReplySource.CHAT,
                    activeSession = activeSession,
                    streamedAnswer = streamedAnswer.takeIf { activeSession != null },
                )
                val fullText = extractText(payload)
                if (fullText.isNotEmpty() && fullText.length > previous.length) {
                    _agentActivity.value = AgentActivity.Writing
                    _chatEvents.tryEmit(ChatEvent.Stream(messageId, fullText.substring(previous.length), fullText))
                }
                if (fullText.isNotEmpty()) {
                    synchronized(runLock) {
                        clearStreamingLocked()
                        streaming.append(fullText)
                    }
                }
                finalizeStreaming(gen, currentKey, runId)
            }
            "aborted", "error" -> finalizeStreaming(gen, currentKey, runId)
        }
    }

    /** Only this device's pending response is eligible for automatic reply speech. */
    val localReplyInProgress: String?
        get() = synchronized(runLock) { activeMessageId.takeUnless { observedRun } }

    private data class AcceptedChatStream(
        val messageId: String,
        val previous: String,
        val matchingRun: Boolean,
        val streamedAnswer: String?,
    )

    /** Caller holds [runLock]. A refused run must never borrow the active stream's text. */
    private fun acceptChatStream(
        runId: String?,
        state: String,
    ): AcceptedChatStream? {
        if (runId != null && activeRunId != null && runId != activeRunId && activeMessageId != null) return null
        if (activeMessageId == null) {
            // A run started elsewhere in this session: stream it like our own.
            if (state !in STREAMING_STATES || runId == null) return null
            activeRunId = runId
            activeMessageId = UUID.randomUUID().toString()
            observedRun = true
            clearStreamingLocked()
        }
        val messageId = activeMessageId ?: return null
        val matchingRun = runId != null && (runId == activeRunId || activeRunId == null && runId == assistantStreamRunId)
        val previous = streaming.toString()
        val streamedAnswer = previous.takeIf { matchingRun && runId == assistantStreamRunId }
        return AcceptedChatStream(messageId, previous, matchingRun, streamedAnswer)
    }

    private fun emitAssistantReply(
        gen: Long,
        payload: JsonObject?,
        source: ReplySource,
        activeSession: String? = null,
        streamedAnswer: String? = null,
        streaming: Boolean = false,
    ) {
        if (generation.get() != gen || _connectionState.value !is ConnectionState.Connected) return
        if (activeSession != null && activeSession != _currentSessionKey.value) return
        val key = activeSession ?: payload.string("sessionKey") ?: return
        val message = payload.objectOrNull("message")
        val automation = message.objectOrNull("openclawAutomation").takeIf { source == ReplySource.ROSTER && it.string("kind") == "cron" }
        val selected = _currentSessionKey.value?.let(replyNotices::canonicalKey) == replyNotices.canonicalKey(key)
        val route = key.lowercase().split(':', limit = 4)
        if (activeSession == null && key != MAIN_SESSION &&
            (route.firstOrNull() != "agent" || route.getOrNull(1).isNullOrBlank() || route.getOrNull(2).isNullOrBlank() ||
                !selected && automation == null && route[2] !in REPLY_NOTICE_ORIGINS)
        ) return
        val session = _sessions.value.firstOrNull { it.key == key } ?: SessionInfo(key)
        if (!SessionNames.shouldShowInPicker(session)) return

        val role = message.string("role")
        if (role != null && role != "assistant") return
        if (message.string("stopReason")?.lowercase() in REPLY_NOTICE_STOP_REASONS ||
            payload.string("stopReason")?.lowercase() in REPLY_NOTICE_STOP_REASONS
        ) return
        val content = message?.get("content")
        if (content is JsonPrimitive && !content.isString) return
        val answer =
            if (content == null || content == JsonNull || (role == null && activeSession == null)) {
                streamedAnswer
            } else {
                chatContentText(content)
            }?.trim().orEmpty()
        if (answer.isEmpty() || answer == "NO_REPLY" || answer == "HEARTBEAT_OK") return

        val runId = payload.string("runId") ?: message.string("runId") ?: automation.string("runId")
        val isSideRun =
            synchronized(sideRunLock) {
                if (runId != null) {
                    runId in activeSideRuns || runId in lateSideRuns
                } else {
                    activeSideRuns.values.any { it.sessionKey == key } || lateSideRuns.values.any { it.sessionKey == key }
                }
            }
        if (isSideRun) return
        val messageId =
            payload.string("messageId") ?: message.string("id") ?: message.objectOrNull("__openclaw").string("id")
        if (runId == null && messageId == null) return
        replyNotices.accept(gen, key, runId, messageId, answer, source, streaming)
    }

    private fun finalizeStreaming(gen: Long, key: String?, runId: String?) {
        val messageId: String?
        val content: String
        val observed: Boolean
        synchronized(runLock) {
            messageId = activeMessageId
            content = streaming.toString()
            observed = observedRun
            activeRunId = null
            activeMessageId = null
            observedRun = false
            clearStreamingLocked()
        }
        val work = synchronized(catalogLock) {
            _toolRun.value?.takeIf { it.gateway == currentGatewayFingerprint && it.session == key && it.runId == runId && gen == generation.get() }
                ?.also { _toolRun.value = null }
        }
        _agentTask.value = null
        // The other client's own message is not in the stream; the history has it.
        if (observed) scope.launch { runCatching { loadHistory() } }
        if (messageId != null) {
            if (content.isNotEmpty()) {
                val message = ChatMessage(messageId, Role.Assistant, content, clock(), work = work)
                upsertMessage(message)
                _chatEvents.tryEmit(ChatEvent.Message(message, observed = observed, sessionKey = key))
            }
            _chatEvents.tryEmit(ChatEvent.StreamEnd(messageId))
        }
        _agentActivity.value = AgentActivity.Ready
    }

    private fun resetRun() {
        _toolRun.value = null
        synchronized(runLock) { resetRunLocked() }
        _agentTask.value = null
    }

    private fun resetRunLocked() {
        activeRunId = null
        activeMessageId = null
        observedRun = false
        clearStreamingLocked()
        _agentActivity.value = AgentActivity.Ready
    }

    private fun clearStreamingLocked() {
        streaming.clear()
        assistantStreamRunId = null
    }

    private fun upsertMessage(message: ChatMessage) {
        _messages.update { current ->
            val index = current.indexOfFirst { it.id == message.id }
            if (index >= 0) current.toMutableList().also { it[index] = message } else current + message
        }
    }

    private fun emitSessionChanged(sessionKey: String?) {
        val name =
            sessionKey?.let { key ->
                _sessions.value.firstOrNull { it.key == key }?.name
                    ?: SessionNames.stableDisplayName(key)
            }
        _chatEvents.tryEmit(ChatEvent.SessionChanged(sessionKey, name))
    }



    private fun failAllPending(reason: String) {
        pending.values.forEach { it.completeExceptionally(IllegalStateException(reason)) }
        pending.clear()
    }

    private fun extractText(payload: JsonObject): String =
        chatContentText(payload.objectOrNull("message")?.get("content")) ?: ""

    private fun dedupeSessions(
        sessions: List<SessionInfo>,
        currentKey: String?,
        unread: Set<String>,
    ): List<SessionInfo> {
        fun rank(session: SessionInfo): Long {
            var rank = session.updatedAt ?: 0L
            if (session.key in unread) rank += 1_000_000_000_000L
            if (session.key == currentKey) rank += 2_000_000_000_000L
            return rank
        }
        val byKey = linkedMapOf<String, SessionInfo>()
        for (session in sessions) {
            if (session.key.isBlank()) continue
            val previous = byKey[session.key]
            if (previous == null || rank(session) > rank(previous)) byKey[session.key] = session
        }
        return byKey.values.sortedWith(
            compareBy<SessionInfo> { SessionNames.sortKey(it.name) }.thenBy { it.name.lowercase() }.thenBy { it.key },
        )
    }

    private fun defaultModelOptions(): ModelOptions = ModelOptions(emptyList(), GATEWAY_STANDARD, null)

    companion object {
        private const val GATEWAY_STANDARD = "Gateway-Standard"
        private const val SESSION_LOAD_CONCURRENCY = 4
        private val PICKER_COMMANDS = setOf("/model", "/think", "/fast")

        const val MIN_PROTOCOL = 4
        const val MAX_PROTOCOL = 5
        const val CLIENT_ID = "openclaw-control-ui"
        const val CLIENT_DISPLAY_NAME = "JSOS Core"
        const val CLIENT_BUILD_ID = "dev"
        const val CLIENT_MODE = "ui"
        const val ROLE = "operator"
        val SCOPES = listOf("operator.admin", "operator.read", "operator.write")
        const val MAIN_SESSION = "main"
        const val HISTORY_PAGE = 50
        const val HISTORY_MAX = 500

        /** A refusal as SYSTEM LINK shows it, at most this long. */
        const val MAX_PROBLEM_CHARS = 160
        val STREAMING_STATES = setOf("delta", "final")
        private const val NORMAL_CLOSURE = 1000
        private const val MODEL_REFRESH_DELAY_MS = 900L
        private const val SUBSCRIPTION_RETRY_DELAY_MS = 350L
        private const val LIVE_HISTORY_DELAY_MS = 150L
        private val TERMINAL_STATES = setOf("final", "aborted", "error")
        private const val NO_REPLY_ROSTER = -1L
        private val REPLY_NOTICE_ORIGINS = setOf("main", "telegram", "discord", "web", "webchat")
        private val REPLY_NOTICE_STOP_REASONS = setOf("tooluse", "tool_use", "error", "aborted", "cancelled", "canceled")

        /** 2.x room values: how long a side run is waited for, and how long a late answer is taken. */
        const val SIDE_RUN_TIMEOUT_MS = 120_000L
        private const val SIDE_RUN_LATE_RETENTION_MS = 15L * 60L * 1_000L
        private const val MAX_LATE_SIDE_RUNS = 32
    }
}
