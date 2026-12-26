package com.jsos.core.openclaw

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

/** Microphone frames: PCM 16-bit mono at [TalkSession.SAMPLE_RATE], delivered on a capture thread. */
interface TalkAudioInput {
    fun start(onFrame: (ByteArray) -> Unit)

    fun stop()
}

/** Playback of PCM 16-bit mono at [TalkSession.SAMPLE_RATE]. [write] must queue and never block. */
interface TalkAudioOutput {
    fun start()

    fun write(pcm: ByteArray)

    /** True while PCM is still queued for the speaker. Never used to block headset barge-in. */
    fun hasPendingAudio(): Boolean = false

    fun clear()

    fun stop()
}

sealed interface TalkState {
    data object Idle : TalkState

    data object Connecting : TalkState

    data object Listening : TalkState

    data object Speaking : TalkState

    data class Error(
        val message: String,
    ) : TalkState
}

/**
 * A call is under way: starting, listening or speaking. A failed call is not - it stays in
 * [TalkState.Error] until the next start or stop, and must not keep the surfaces "live".
 */
val TalkState.isRunning: Boolean
    get() = this == TalkState.Connecting || this == TalkState.Listening || this == TalkState.Speaking

data class TalkTranscript(
    val role: String,
    val text: String,
    val final: Boolean,
) {
    // Metadata belongs to the original relay event. Display copies are never executable.
    internal class UserTurn(
        val owner: AtomicLong,
        val generation: Long,
        val at: Long,
        val item: String?,
        val turn: String?,
    )

    internal var userTurn: UserTurn? = null
}

/**
 * OpenClaw Live Talk over the gateway relay, ported from JSOS 2.x `OpenClawTalkManager`: one
 * `talk.session` per call, microphone frames streamed as base64 PCM, assistant audio played
 * back, optional mic echo gate on speakerphone, server-confirmed barge-in,
 * client tool calls answered through the chat run. Audio devices are injected so the state
 * machine runs on the JVM against the fake gateway.
 */
class TalkSession(
    private val client: OpenClawClient,
    private val input: TalkAudioInput,
    private val output: TalkAudioOutput,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
    /**
     * Realtime model requested from the gateway. GPT-Live is the model the gateway relays with a
     * ChatGPT subscription (the official OpenClaw app runs on it too); the gateway's default
     * `gpt-realtime-2.1` needs a platform API key for the relay.
     */
    private val realtimeModel: String = DEFAULT_REALTIME_MODEL,
) {
    private val _state = MutableStateFlow<TalkState>(TalkState.Idle)
    val state: StateFlow<TalkState> = _state.asStateFlow()

    private val _transcripts = MutableSharedFlow<TalkTranscript>(extraBufferCapacity = 64)
    val transcripts: SharedFlow<TalkTranscript> = _transcripts.asSharedFlow()

    private val inputLock = Any()
    private val muted = MutableStateFlow(false)
    val inputMuted: StateFlow<Boolean> = muted.asStateFlow()

    fun setInputMuted(value: Boolean) {
        synchronized(inputLock) {
            muted.value = value && isActive
            if (muted.value) _micLevel.value = 0
        }
    }

    private val _micLevel = MutableStateFlow(0)

    /** Microphone level 0..100 from the last frame's RMS (speech reaches the upper half). */
    val micLevel: StateFlow<Int> = _micLevel.asStateFlow()

    private val generation = AtomicLong(0)
    private val micGateUntil = AtomicLong(0)
    private val playbackLock = Any()
    private var playbackRevision = 0L
    private val commandIds = mutableSetOf<String>()

    private data class RecentFinal(
        val at: Long,
        val digest: String,
        val hasId: Boolean,
    )

    private val recentFinals = ArrayDeque<RecentFinal>()
    private var startedOutputTurn: String? = null
    private var lastOutput = OutputOwner()
    private val retiredOutputs = ArrayDeque<OutputOwner>()

    private data class OutputOwner(
        val turn: String? = null,
        val response: String? = null,
        val item: String? = null,
    ) {
        val known: Boolean get() = turn != null || response != null || item != null

        fun overlaps(other: OutputOwner): Boolean =
            (turn != null && turn == other.turn) ||
                (response != null && response == other.response) ||
                (item != null && item == other.item)
    }

    private fun retireOutput(owner: OutputOwner) {
        if (!owner.known || owner in retiredOutputs) return
        if (retiredOutputs.size == RETIRED_OUTPUT_LIMIT) retiredOutputs.removeFirst()
        retiredOutputs.addLast(owner)
    }

    private val pendingToolRuns = ConcurrentHashMap<String, CompletableDeferred<String>>()
    private val toolRunText = ConcurrentHashMap<String, String>()

    // Runs that finished before their waiter registered (the chat final can beat the toolCall response).
    private val finishedRuns = ConcurrentHashMap<String, Result<String>>()

    @Volatile private var sessionId: String? = null

    @Volatile private var relaySessionId: String? = null

    @Volatile private var sessionKey: String? = null

    @Volatile private var eventsJob: Job? = null

    // Redacted diagnostics: counts only, never content.
    private val audioChunks = AtomicLong(0)
    private val micFrames = AtomicLong(0)
    private val gatedFrames = AtomicLong(0)
    private val gatedMaxRms = AtomicLong(0)

    val isActive: Boolean
        get() = sessionId != null || _state.value is TalkState.Connecting

    /**
     * Drop microphone frames while the assistant plays. Needed on the phone speaker, whose echo
     * the Pixel does not cancel; off for headsets and the glasses, where the open microphone
     * lets the relay interrupt the assistant when the user speaks (server-side `clear`).
     */
    @Volatile var gateMicrophoneDuringPlayback: Boolean = true

    /** Opens a talk session for [sessionKey] (default: the client's current session). */
    @Synchronized
    fun start(sessionKey: String? = null) {
        val gen = generation.incrementAndGet()
        stopLocally(closeRemote = true)
        _state.value = TalkState.Connecting
        // Undispatched so both collectors are subscribed before the first frame goes out.
        eventsJob =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                launch(start = CoroutineStart.UNDISPATCHED) { client.rawEvents.collect { handleEvent(gen, it) } }
                launch(start = CoroutineStart.UNDISPATCHED) {
                    client.connectionState.collect { connection ->
                        if (connection !is ConnectionState.Connected && this@TalkSession.sessionId != null) {
                            finishIfCurrent(gen, TalkState.Error("Connection lost"))
                        }
                    }
                }
            }
        scope.launch {
            try {
                val key =
                    sessionKey?.takeIf { it.isNotBlank() } ?: client.currentSessionKey.value
                        ?: OpenClawClient.MAIN_SESSION
                val requestGateway = client.currentGatewayFingerprint
                val response =
                    client.request(
                        Methods.TALK_SESSION_CREATE,
                        buildJsonObject {
                            put("sessionKey", key)
                            put("provider", "openai")
                            put("mode", "realtime")
                            put("transport", "gateway-relay")
                            // GPT-Live talks to the agent by itself; the gateway refuses a forced
                            // consult route for it ("cannot use forced agent consult routing").
                            if (!isGptLive(realtimeModel)) put("brain", "agent-consult")
                            put("model", realtimeModel)
                        },
                    )
                if (!response.ok) {
                    if (gen != generation.get()) return@launch
                    log("talk.session.create refused: ${response.errorCode}")
                    throw TalkRefused(
                        response.errorMessage
                            ?.removePrefix("Error:")
                            ?.trim()
                            .orEmpty(),
                    )
                }
                val payload = response.payload
                val session = payload.objectOrNull("session")
                val id =
                    payload.string("sessionId") ?: session.string("sessionId") ?: session.string("id")
                        ?: error("talk.session.create returned no session id")
                val relay = payload.string("relaySessionId") ?: session.string("relaySessionId")
                if (!activateIfCurrent(gen, key, id, relay) &&
                    requestGateway != null &&
                    id != this@TalkSession.sessionId
                ) {
                    // STOP may have happened before create returned, when no remote id was known.
                    client.requestForSession(
                        requestGateway,
                        key,
                        Methods.TALK_SESSION_CLOSE,
                        buildJsonObject { put("sessionId", id) },
                    )
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (gen != generation.get()) return@launch
                log("live talk start failed: ${t.javaClass.simpleName}: ${t.message}")
                val reason = (t as? TalkRefused)?.reason?.takeIf { it.isNotBlank() }
                finishIfCurrent(gen, TalkState.Error(reason ?: "Live Talk failed"), closeRemote = true)
            }
        }
    }

    /** Claims a current final user utterance once; never executes a transcript from an older call. */
    fun isCurrentUserCommand(line: TalkTranscript): Boolean =
        synchronized(playbackLock) {
            val token = line.userTurn ?: return false
            line.userTurn = null
            val now = clock()
            if (token.owner !== generation ||
                token.generation != generation.get() ||
                sessionId == null ||
                !_state.value.isRunning ||
                now - token.at !in 0..COMMAND_MAX_AGE_MS
            ) {
                return false
            }
            val keys =
                listOfNotNull(
                    token.item?.takeIf(String::isNotBlank)?.let { "i:$it" },
                    token.turn?.takeIf(String::isNotBlank)?.let { "t:$it" },
                )
            val duplicateId = keys.any { it in commandIds }
            commandIds.addAll(keys)
            if (duplicateId) return false

            // Old relays have no stable turn ID. Keep only a short-lived fingerprint, not spoken words.
            val normalized =
                line.text
                    .trim()
                    .lowercase()
                    .trimEnd('.', '!', '?')
                    .replace(commandSpaces, " ")
            val digest =
                Base64.getEncoder().encodeToString(
                    java.security.MessageDigest
                        .getInstance("SHA-256")
                        .digest(normalized.toByteArray()),
                )
            recentFinals.removeAll { now - it.at !in 0..LEGACY_REPEAT_MS }
            val hasId = keys.isNotEmpty()
            if (recentFinals.any { it.digest == digest && (!hasId || !it.hasId) }) return false
            if (recentFinals.size == 8) recentFinals.removeFirst()
            recentFinals.addLast(RecentFinal(now, digest, hasId))
            true
        }

    /** Local device transitions share a lock with STOP; the generation is rechecked inside it. */
    @Synchronized
    private fun activateIfCurrent(
        gen: Long,
        key: String,
        id: String,
        relay: String?,
    ): Boolean {
        if (gen != generation.get()) return false
        sessionId = id
        relaySessionId = relay
        sessionKey = key
        audioChunks.set(0)
        micFrames.set(0)
        gatedFrames.set(0)
        gatedMaxRms.set(0)
        output.start()
        input.start { frame -> onMicFrame(gen, id, frame) }
        _state.value = TalkState.Listening
        log("live talk started")
        return true
    }

    @Synchronized
    private fun finishIfCurrent(
        gen: Long,
        next: TalkState,
        closeRemote: Boolean = false,
    ) {
        if (gen != generation.get()) return
        generation.incrementAndGet()
        stopLocally(closeRemote)
        _state.value = next
    }

    @Synchronized
    fun stop() {
        generation.incrementAndGet()
        stopLocally(closeRemote = true)
        _state.value = TalkState.Idle
    }

    /**
     * Mutes the assistant locally (a button or the watch). The relay is not asked to cancel:
     * on GPT-Live `talk.session.cancelOutput` ends the whole call (seen on the device).
     */
    fun stopSpeaking() {
        val id = sessionId ?: return
        clearPlayback(generation.get(), id)
    }

    private fun stopLocally(closeRemote: Boolean) {
        val id = sessionId
        synchronized(inputLock) { muted.value = false }
        val wasActive = id != null || _state.value !is TalkState.Idle
        _micLevel.value = 0
        synchronized(playbackLock) {
            playbackRevision++
            startedOutputTurn = null
            lastOutput = OutputOwner()
            retiredOutputs.clear()
            commandIds.clear()
            recentFinals.clear()
            sessionId = null
            relaySessionId = null
            sessionKey = null
            micGateUntil.set(0)
            if (wasActive) runCatching { output.stop() }
        }
        if (wasActive) runCatching { input.stop() }
        pendingToolRuns.values.forEach { it.completeExceptionally(IllegalStateException("Live Talk stopped")) }
        pendingToolRuns.clear()
        toolRunText.clear()
        finishedRuns.clear()
        eventsJob?.cancel()
        eventsJob = null
        if (closeRemote && id != null) {
            scope.launch {
                runCatching { client.request(Methods.TALK_SESSION_CLOSE, buildJsonObject { put("sessionId", id) }) }
            }
        }
    }

    // ---- microphone ----

    private fun onMicFrame(
        gen: Long,
        id: String,
        frame: ByteArray,
    ) {
        if (gen != generation.get() || sessionId != id) return
        synchronized(inputLock) {
            if (muted.value || gen != generation.get() || sessionId != id) return
            sendMicFrame(id, frame)
        }
    }

    private fun sendMicFrame(
        id: String,
        frame: ByteArray,
    ) {
        val rms = pcm16Rms(frame)
        _micLevel.value = (rms / LEVEL_FULL_RMS * 100).toInt().coerceIn(0, 100)
        if (gateMicrophoneDuringPlayback && isMicGated()) {
            // While the assistant plays, the phone microphone mostly hears the speaker (echo up
            // to RMS ~15 000 on the Pixel at full volume), so frames are dropped instead of fed
            // back. Interruption stays the relay's job: GPT-Live detects speech server-side and
            // sends `clear`; a client-side cancel would end the call (2.x barge-in dropped).
            val dropped = gatedFrames.incrementAndGet()
            val level = rms.toLong()
            while (true) {
                val max = gatedMaxRms.get()
                if (level <= max || gatedMaxRms.compareAndSet(max, level)) break
            }
            if (dropped % GATE_LOG_EVERY == 0L) log("mic gated: $dropped frames dropped, max rms=${gatedMaxRms.get()}")
            return
        }
        val count = micFrames.incrementAndGet()
        if (count == 1L || count % MIC_LOG_EVERY == 0L) log("mic frame #$count ${frame.size} bytes rms=${rms.toInt()}")
        client.fireAndForget(
            Methods.TALK_SESSION_APPEND_AUDIO,
            buildJsonObject {
                put("sessionId", id)
                put("audioBase64", Base64.getEncoder().encodeToString(frame))
                put("timestamp", clock())
            },
        )
    }

    // ---- gateway events ----

    private fun handleEvent(
        gen: Long,
        event: GatewayFrame.Event,
    ) {
        val payload = event.payload ?: return
        when (event.name) {
            Events.TALK -> handleTalkEvent(gen, payload)
            Events.CHAT -> handleChatRun(payload)
            else -> Unit
        }
    }

    private fun handleTalkEvent(
        gen: Long,
        payload: JsonObject,
    ) {
        if (gen != generation.get()) return
        val id = sessionId ?: return
        val eventSession = payload.string("sessionId")
        if (eventSession != null && eventSession != id) return
        val relay = relaySessionId
        val eventRelay = payload.string("relaySessionId")
        if (relay != null && eventRelay != null && eventRelay != relay) return
        val envelope = payload.objectOrNull("talkEvent")
        val owner =
            OutputOwner(
                envelope.string("turnId") ?: payload.string("turnId"),
                payload.string("responseId"),
                payload.string("itemId"),
            )
        when (payload.string("type")) {
            "responseStarted" ->
                synchronized(playbackLock) {
                    if (gen == generation.get() && id == sessionId) startedOutputTurn = owner.turn
                }
            "ready" ->
                synchronized(playbackLock) {
                    if (gen != generation.get() || id != sessionId) return
                    log("live talk ready")
                    _state.value = TalkState.Listening
                }
            "audio" -> {
                val audio = payload.string("audioBase64") ?: payload.string("audio") ?: return
                playAssistantAudio(gen, id, owner, audio)
            }
            "clear" -> clearPlayback(gen, id, owner)
            "transcript" ->
                synchronized(playbackLock) {
                    if (gen != generation.get() || id != sessionId) return
                    val role = payload.string("role") ?: "assistant"
                    val text = payload.string("text").orEmpty()
                    val final = payload.boolean("final")
                    log("transcript role=$role final=$final chars=${text.length}")
                    // No transcript-triggered barge-in: GPT-Live interrupts server-side and sends
                    // `clear`; a transcript of the speaker's own echo must not cut the assistant off.
                    if (text.isNotBlank()) {
                        val line = TalkTranscript(role, text, final)
                        if (final &&
                            role.equals("user", ignoreCase = true) &&
                            _state.value.isRunning &&
                            (eventSession == id || (relay != null && eventRelay == relay))
                        ) {
                            line.userTurn =
                                TalkTranscript.UserTurn(
                                    generation,
                                    gen,
                                    clock(),
                                    payload.string("itemId") ?: envelope.string("itemId") ?: payload.string("item_id")
                                        ?: envelope.string("item_id"),
                                    owner.turn ?: payload.string("turn_id") ?: envelope.string("turn_id"),
                                )
                        }
                        _transcripts.tryEmit(line)
                    }
                    if (final) _state.value = TalkState.Listening
                }
            "toolCall" -> handleToolCall(gen, id, payload)
            "error" -> {
                val reason = payload.string("message") ?: payload.string("error")
                    ?: payload.objectOrNull("error").string("message")
                // End the generation outside playbackLock. No late frames may reactivate this turn.
                finishIfCurrent(gen, TalkState.Error(reason?.takeIf { it.isNotBlank() } ?: "Live Talk failed"), closeRemote = true)
            }
            "close" -> {
                val reason = payload.string("reason") ?: "-"
                log(
                    "live talk closed by gateway: $reason, ${audioChunks.get()} audio chunks, gated max rms=${gatedMaxRms.get()}",
                )
                finishIfCurrent(gen, TalkState.Idle)
            }
            else -> Unit
        }
    }

    private fun playAssistantAudio(
        gen: Long,
        id: String,
        tagged: OutputOwner,
        base64: String,
    ) {
        val owner: OutputOwner
        val revision: Long
        synchronized(playbackLock) {
            owner = if (tagged.turn == null) tagged.copy(turn = startedOutputTurn) else tagged
            if (retiredOutputs.any { it.overlaps(owner) }) return
            revision = playbackRevision
        }
        if (base64.length > MAX_CHUNK_BASE64_CHARS) {
            log("dropped oversized assistant audio")
            return
        }
        val pcm = runCatching { Base64.getDecoder().decode(base64) }.getOrElse { return }
        if (pcm.isEmpty() || pcm.size > MAX_CHUNK_BYTES) return
        val count = audioChunks.incrementAndGet()
        if (count == 1L || count % AUDIO_LOG_EVERY == 0L) log("assistant audio chunk #$count ${pcm.size} bytes")
        synchronized(playbackLock) {
            // A clear or stop while decoding must not enqueue the old chunk into the new epoch.
            if (revision != playbackRevision || gen != generation.get() || id != sessionId) return
            lastOutput = owner
            holdMicGate(pcm.size)
            output.write(pcm)
            _state.value = TalkState.Speaking
        }
    }

    private fun clearPlayback(
        gen: Long,
        id: String,
        owner: OutputOwner = OutputOwner(),
    ) {
        synchronized(playbackLock) {
            if (gen != generation.get() || id != sessionId) return
            retireOutput(owner)
            // A delayed duplicate cancellation for an older identified turn must not mute the new one.
            if (owner.turn != null && lastOutput.turn != null && owner.turn != lastOutput.turn) return
            retireOutput(lastOutput)
            playbackRevision++
            output.clear()
            micGateUntil.set(0)
            _state.value = TalkState.Listening
        }
    }

    // ---- tool calls ----

    private fun handleToolCall(
        gen: Long,
        id: String,
        payload: JsonObject,
    ) {
        val callId = payload.string("callId") ?: return
        val name = payload.string("name") ?: return
        val args = payload.objectOrNull("args") ?: JsonObject(emptyMap())
        val key = sessionKey
        val relay = relaySessionId
        scope.launch {
            val result =
                runCatching {
                    val response =
                        client.request(
                            Methods.TALK_CLIENT_TOOL_CALL,
                            buildJsonObject {
                                key?.let { put("sessionKey", it) }
                                relay?.let { put("relaySessionId", it) }
                                put("callId", callId)
                                put("name", name)
                                put("args", args)
                            },
                        )
                    check(response.ok) { "talk.client.toolCall refused" }
                    val run = response.payload.objectOrNull("run")
                    val runId =
                        response.payload.string("runId") ?: response.payload.string("id")
                            ?: run.string("runId") ?: run.string("id")
                    if (runId != null) {
                        awaitToolRun(runId)
                    } else {
                        response.payload.string("text") ?: response.payload.string("content") ?: "OK"
                    }
                }
            if (gen != generation.get()) return@launch
            val body =
                result.fold(
                    onSuccess = { text ->
                        buildJsonObject {
                            put("text", text)
                            put("content", text)
                        }
                    },
                    onFailure = {
                        log("live talk tool call failed: ${it.javaClass.simpleName}")
                        buildJsonObject { put("error", "Tool call failed") }
                    },
                )
            runCatching {
                client.request(
                    Methods.TALK_SESSION_SUBMIT_TOOL_RESULT,
                    buildJsonObject {
                        put("sessionId", id)
                        put("callId", callId)
                        put("result", body)
                    },
                )
            }
        }
    }

    private suspend fun awaitToolRun(runId: String): String {
        finishedRuns.remove(runId)?.let { return it.getOrThrow() }
        val deferred = CompletableDeferred<String>()
        pendingToolRuns[runId] = deferred
        finishedRuns.remove(runId)?.let { early ->
            pendingToolRuns.remove(runId)
            return early.getOrThrow()
        }
        return try {
            withTimeout(TOOL_RESULT_TIMEOUT_MS) { deferred.await() }
        } finally {
            pendingToolRuns.remove(runId)
            toolRunText.remove(runId)
        }
    }

    private fun handleChatRun(payload: JsonObject) {
        val runId = payload.string("runId") ?: return
        val waiter = pendingToolRuns[runId]
        when (payload.string("state")) {
            "delta" -> messageText(payload).takeIf { it.isNotBlank() }?.let { toolRunText[runId] = it }
            "final" -> {
                val text = messageText(payload).ifBlank { toolRunText[runId].orEmpty() }
                if (waiter != null) waiter.complete(text) else rememberFinishedRun(runId, Result.success(text))
            }
            "aborted", "error" -> {
                val failure = IllegalStateException("Tool run failed")
                if (waiter !=
                    null
                ) {
                    waiter.completeExceptionally(failure)
                } else {
                    rememberFinishedRun(runId, Result.failure(failure))
                }
            }
        }
    }

    private fun rememberFinishedRun(
        runId: String,
        result: Result<String>,
    ) {
        if (sessionId == null) return
        if (finishedRuns.size >= FINISHED_RUNS_LIMIT) finishedRuns.clear()
        finishedRuns[runId] = result
    }

    private fun messageText(payload: JsonObject): String {
        val content = payload.objectOrNull("message")?.get("content") as? JsonArray ?: return ""
        return content.joinToString("") { block ->
            val obj = block as? JsonObject
            if (obj.string("type") == "text") obj.string("text").orEmpty() else ""
        }
    }

    // ---- mic gate and barge-in ----

    private fun holdMicGate(audioBytes: Int) {
        val durationMs = ((audioBytes / 2L) * 1000L / SAMPLE_RATE).coerceAtLeast(MIN_GATE_MS)
        val until = clock() + durationMs + MIC_GATE_TAIL_MS
        while (true) {
            val current = micGateUntil.get()
            if (until <= current || micGateUntil.compareAndSet(current, until)) return
        }
    }

    private fun isMicGated(): Boolean {
        if (output.hasPendingAudio()) {
            holdMicGate(0)
            return true
        }
        return clock() < micGateUntil.get()
    }

    /** The gateway declined to open the session; [reason] is its public message. */
    private class TalkRefused(
        val reason: String,
    ) : IllegalStateException(reason)

    companion object {
        private const val COMMAND_MAX_AGE_MS = 15_000L
        private const val LEGACY_REPEAT_MS = 2_000L
        private val commandSpaces = Regex("""\s+""")
        const val DEFAULT_REALTIME_MODEL = "gpt-live-1-codex"

        /** Models of the GPT-Live family, which the ChatGPT subscription relays. */
        fun isGptLive(model: String): Boolean = model.startsWith("gpt-live")

        const val SAMPLE_RATE = 24_000
        const val FRAME_BYTES = 4096
        const val TOOL_RESULT_TIMEOUT_MS = 120_000L
        const val MIC_GATE_TAIL_MS = 250L
        const val MIN_GATE_MS = 40L
        const val LEVEL_FULL_RMS = 3000.0
        const val RETIRED_OUTPUT_LIMIT = 48
        const val MAX_CHUNK_BYTES = 64 * 1024
        const val FINISHED_RUNS_LIMIT = 32
        const val AUDIO_LOG_EVERY = 50L
        const val MIC_LOG_EVERY = 200L
        const val GATE_LOG_EVERY = 25L
        const val MAX_CHUNK_BASE64_CHARS = ((MAX_CHUNK_BYTES + 2) / 3) * 4

        fun pcm16Rms(buffer: ByteArray): Double {
            var sumSquares = 0.0
            var samples = 0
            var i = 0
            while (i + 1 < buffer.size) {
                val sample = ((buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)).toShort().toInt()
                sumSquares += sample.toDouble() * sample
                samples++
                i += 2
            }
            return if (samples > 0) sqrt(sumSquares / samples) else 0.0
        }
    }
}
