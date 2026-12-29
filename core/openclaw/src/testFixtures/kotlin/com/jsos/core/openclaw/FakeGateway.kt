package com.jsos.core.openclaw

import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * A scripted OpenClaw gateway on a MockWebServer WebSocket: challenges, verifies the device
 * signature, answers the requests JSOS uses and can push chat events or drop the socket.
 */
class FakeGateway : AutoCloseable {
    enum class AuthMode { OK, PAIRING_REQUIRED, AUTH_ERROR, TEMPORARY, RATE_LIMITED }

    val server = MockWebServer()
    val connections = CopyOnWriteArrayList<WebSocket>()
    val requests = Channel<JsonObject>(Channel.UNLIMITED)
    private val runCounter = AtomicInteger(0)

    var authMode = AuthMode.OK
    var protocol = 5
    var advertiseSessionMessages = false
    var helloFeatures: JsonObject? = null
    var grantedScopes: List<String> = emptyList()
    @Volatile var viewer: String? = null
    var onSessionPatch: (JsonObject) -> Unit = {}
    var acknowledgeChatSend = true
    @Volatile var abortResult: Boolean? = null
    val chatAborts = CopyOnWriteArrayList<JsonObject>()
    val chatSends = CopyOnWriteArrayList<JsonObject>()
    @Volatile var historyOverride: ((JsonObject?) -> PluginAnswer)? = null
    @Volatile var subscriptionOverride: (() -> PluginAnswer)? = null
    @Volatile var holdHistory = false
    @Volatile var holdTalkCreate = false
    var deviceToken: String? = "device-token-1"
    var mainSessionKey = "agent:main:main"
    var mainAgentName: String? = null
    var expectedToken = "test-token"
    var personalIngress = false
    var expectedDeviceToken: String? = null
    var recoveryScope = "test-principal"
    var replyMethod: String? = null
    var history: List<JsonObject> = emptyList()
    var historyBySession: Map<String, List<JsonObject>>? = null
    var sessions: List<JsonObject> = emptyList()

    /** Code and message `sessions.list` is refused with; null answers the list. */
    var sessionsRefusal: Pair<String, String>? = null
    var models: JsonObject? = null
    var verifiedSignature: Boolean? = null
    var talkSessionId = "talk-1"

    /** Methods a gateway plugin would add: the request's params in, a payload or an error out. */
    var pluginMethods: Map<String, (JsonObject?) -> PluginAnswer> = emptyMap()

    sealed interface PluginAnswer {
        data class Ok(
            val payload: JsonObject,
        ) : PluginAnswer

        data class Fail(
            val code: String,
            val message: String,
        ) : PluginAnswer

        /** A bare array as the payload, as the approval lists answer. */
        data class Items(
            val items: List<JsonObject>,
        ) : PluginAnswer
    }

    private val toolRunCounter = AtomicInteger(0)
    var lastNonce: String? = null
    var nonceCounter = 0

    fun start(): GatewayConfig {
        server.start()
        enqueueUpgrade()
        return GatewayConfig(host = "ws://${server.hostName}:${server.port}", token = expectedToken)
    }

    /** Each WebSocket connection consumes one upgrade response; enqueue one per expected connect. */
    fun enqueueUpgrade() {
        server.enqueue(MockResponse.Builder().webSocketUpgrade(listener).build())
    }

    fun latest(): WebSocket = connections.last()

    fun answerTalkCreate(id: String, session: String = talkSessionId) {
        latest().send(ok(id) {
            put("sessionId", session)
            put("relaySessionId", "relay-1")
        })
    }

    @Volatile var fullHistoryMessages: Map<String, JsonObject> = emptyMap()

    fun answerHistory(id: String) {
        latest().send(ok(id) { putJsonArray("messages") { history.forEach { add(it) } } })
    }

    fun pushChatEvent(
        runId: String,
        state: String,
        text: String,
        sessionKey: String = mainSessionKey,
    ) {
        latest().send(
            frame(
                "event",
                buildJsonObject {
                    put("event", "chat")
                    putJsonObject("payload") {
                        put("runId", runId)
                        put("sessionKey", sessionKey)
                        put("state", state)
                        putJsonObject("message") {
                            put("role", "assistant")
                            putJsonArray("content") {
                                add(
                                    buildJsonObject {
                                        put("type", "text")
                                        put("text", text)
                                    },
                                )
                            }
                        }
                    }
                },
            ),
        )
    }

    fun pushChatDelta(
        runId: String,
        seq: Int,
        deltaText: String,
        snapshot: String? = null,
        replace: Boolean = false,
        sessionKey: String = mainSessionKey,
    ) {
        latest().send(frame("event", buildJsonObject {
            put("event", "chat")
            putJsonObject("payload") {
                put("runId", runId)
                put("sessionKey", sessionKey)
                put("state", "delta")
                put("seq", seq)
                put("deltaText", deltaText)
                if (replace) put("replace", true)
                if (snapshot != null) putJsonObject("message") {
                    put("role", "assistant")
                    put("content", snapshot)
                }
            }
        }))
    }

    fun pushRaw(text: String) = latest().send(text)

    /** Any gateway event with [payload] (approvals, questions). */
    fun pushEvent(
        name: String,
        payload: JsonObject,
    ) = latest().send(
        frame(
            "event",
            buildJsonObject {
                put("event", name)
                put("payload", payload)
            },
        ),
    )

    /** Pushes an `agent` event (run lifecycle or tool use) for [sessionKey]. */
    fun pushAgentEvent(
        runId: String,
        stream: String,
        phase: String,
        name: String? = null,
        sessionKey: String = mainSessionKey,
    ) {
        latest().send(
            frame(
                "event",
                buildJsonObject {
                    put("event", Events.AGENT)
                    putJsonObject("payload") {
                        put("runId", runId)
                        put("sessionKey", sessionKey)
                        put("stream", stream)
                        put("seq", 1)
                        putJsonObject("data") {
                            put("phase", phase)
                            name?.let { put("name", it) }
                        }
                    }
                },
            ),
        )
    }

    /** Pushes a `talk.event` for the current talk session. */
    fun pushTalkEvent(
        type: String,
        body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {},
    ) {
        latest().send(
            frame(
                "event",
                buildJsonObject {
                    put("event", Events.TALK)
                    putJsonObject("payload") {
                        put("type", type)
                        put("sessionId", talkSessionId)
                        body()
                    }
                },
            ),
        )
    }

    fun closeLatest(
        code: Int = 1001,
        reason: String = "gateway restart",
    ) {
        latest().close(code, reason)
    }

    override fun close() {
        connections.forEach { runCatching { it.close(1001, "gateway shutdown") } }
        server.close()
    }

    private val listener =
        object : WebSocketListener() {
            override fun onOpen(
                webSocket: WebSocket,
                response: Response,
            ) {
                connections += webSocket
                val nonce = "nonce-${++nonceCounter}"
                lastNonce = nonce
                webSocket.send(
                    frame(
                        "event",
                        buildJsonObject {
                            put("event", "connect.challenge")
                            putJsonObject("payload") { put("nonce", nonce) }
                        },
                    ),
                )
            }

            override fun onClosing(
                webSocket: WebSocket,
                code: Int,
                reason: String,
            ) {
                webSocket.close(code, reason)
            }

            override fun onMessage(
                webSocket: WebSocket,
                text: String,
            ) {
                val obj = runCatching { GatewayFrames.json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                val id = obj.string("id")
                val params = obj.objectOrNull("params")
                if (id != null && params != null) {
                    when (obj.string("method")) {
                        Methods.CHAT_ABORT -> chatAborts.add(params)
                        Methods.CHAT_SEND -> chatSends.add(params)
                    }
                }
                // A waiting test may resume immediately and inspect the recorded calls.
                requests.trySend(obj)
                if (id == null) return
                when (obj.string("method")) {
                    Methods.CONNECT -> webSocket.send(connectResponse(id, params))
                    Methods.CHAT_HISTORY ->
                        if (!holdHistory) {
                            when (val result = historyOverride?.invoke(params)) {
                                is PluginAnswer.Ok -> {
                                    webSocket.send(ok(id, result.payload))
                                    return
                                }
                                is PluginAnswer.Fail -> {
                                    webSocket.send(error(id, result.code, result.message))
                                    return
                                }
                                else -> Unit
                            }
                            val entries = historyBySession?.let { it[params.string("sessionKey")].orEmpty() } ?: history
                            webSocket.send(ok(id) { putJsonArray("messages") { entries.forEach { add(it) } } })
                        }
                    Methods.CHAT_MESSAGE_GET -> {
                        val message = fullHistoryMessages[params.string("messageId")]
                        webSocket.send(ok(id) {
                            put("ok", message != null)
                            if (message != null) put("message", message)
                        })
                    }
                    Methods.MODELS_LIST ->
                        webSocket.send(
                            models?.let { ok(id, it) } ?: ok(id) { putJsonArray("models") {} },
                        )
                    Methods.SESSIONS_LIST ->
                        webSocket.send(
                            sessionsRefusal?.let { (code, message) -> error(id, code, message) }
                                ?: ok(id) { putJsonArray("sessions") { sessions.forEach { add(it) } } },
                        )
                    Methods.CHAT_SEND ->
                        if (acknowledgeChatSend) {
                            webSocket.send(ok(id) { put("runId", "run-${runCounter.incrementAndGet()}") })
                        }
                    Methods.SESSIONS_RESET -> webSocket.send(ok(id) { put("key", "${params.string("key")}-reset") })
                    Methods.TALK_SESSION_CREATE -> if (!holdTalkCreate) {
                        webSocket.send(ok(id) {
                            put("sessionId", talkSessionId)
                            put("relaySessionId", "relay-1")
                        })
                    }
                    Methods.TALK_SESSION_APPEND_AUDIO -> Unit
                    Methods.SESSIONS_MESSAGES_SUBSCRIBE, Methods.SESSIONS_MESSAGES_UNSUBSCRIBE -> {
                            val result = if (obj.string("method") == Methods.SESSIONS_MESSAGES_SUBSCRIBE) subscriptionOverride?.invoke() else null
                            when (result) {
                                is PluginAnswer.Fail -> webSocket.send(error(id, result.code, result.message))
                                is PluginAnswer.Ok -> webSocket.send(ok(id, result.payload))
                                else -> webSocket.send(ok(id) { put("key", params.string("key") ?: "") })
                            }
                        }
                    Methods.SESSIONS_PATCH -> {
                        params?.let(onSessionPatch)
                        webSocket.send(ok(id) {})
                    }
                    Methods.CHAT_ABORT -> webSocket.send(ok(id) { abortResult?.let { put("aborted", it) } })
                    Methods.AGENTS_LIST ->
                        webSocket.send(
                            ok(id) {
                                put("mainKey", "main")
                                putJsonArray("agents") {
                                    mainAgentName?.let { name ->
                                        add(buildJsonObject {
                                            put("id", "main")
                                            putJsonObject("identity") { put("name", name) }
                                        })
                                    }
                                    add(
                                        buildJsonObject {
                                            put("id", "review")
                                            putJsonObject("identity") { put("name", "Review") }
                                        },
                                    )
                                    add(buildJsonObject { put("id", "lab") })
                                }
                            },
                        )
                    Methods.TALK_SESSION_CANCEL_OUTPUT,
                    Methods.TALK_SESSION_CLOSE,
                    Methods.TALK_SESSION_SUBMIT_TOOL_RESULT,
                    -> webSocket.send(ok(id) {})
                    Methods.TALK_CLIENT_TOOL_CALL ->
                        webSocket.send(ok(id) { put("runId", "tool-run-${toolRunCounter.incrementAndGet()}") })
                    else ->
                        when (val answer = pluginMethods[obj.string("method")]?.invoke(params)) {
                            is PluginAnswer.Ok -> webSocket.send(ok(id, answer.payload))
                            is PluginAnswer.Fail -> webSocket.send(error(id, answer.code, answer.message))
                            is PluginAnswer.Items ->
                                webSocket.send(
                                    frame(
                                        "res",
                                        buildJsonObject {
                                            put("id", id)
                                            put("ok", true)
                                            putJsonArray("payload") { answer.items.forEach { add(it) } }
                                        },
                                    ),
                                )
                            null -> webSocket.send(error(id, "not_implemented", "no handler"))
                        }
                }
            }
        }

    private fun connectResponse(
        id: String,
        params: JsonObject?,
    ): String {
        val device = params.objectOrNull("device")
        verifiedSignature = verifySignature(params, device)
        val auth = params.objectOrNull("auth")
        val tokenOk = device?.containsKey("deviceToken") != true && when {
            personalIngress && expectedDeviceToken != null ->
                auth?.keys == setOf("deviceToken") && auth.string("deviceToken") == expectedDeviceToken
            personalIngress || expectedToken.isEmpty() -> params?.containsKey("auth") != true
            else -> auth?.keys == setOf("token") && auth.string("token") == expectedToken
        }
        return when {
            authMode == AuthMode.RATE_LIMITED -> frame("res", buildJsonObject {
                put("id", id)
                put("ok", false)
                putJsonObject("error") {
                    put("code", "INVALID_REQUEST")
                    put("retryable", true)
                    put("retryAfterMs", 650)
                    put("message", "Too many attempts")
                    putJsonObject("details") {
                        put("code", "AUTH_RATE_LIMITED")
                        put("authReason", "rate_limited")
                    }
                }
            })
            authMode == AuthMode.TEMPORARY -> error(id, "UNAVAILABLE", "Try later")
            authMode == AuthMode.PAIRING_REQUIRED -> error(id, "pairing_required", "Device is waiting for approval")
            authMode == AuthMode.AUTH_ERROR || !tokenOk || verifiedSignature != true ->
                error(
                    id,
                    "unauthorized",
                    "Bad credentials",
                )
            else ->
                ok(id) {
                    put("protocol", protocol)
                    helloFeatures?.let { put("features", it) }
                    putJsonObject("auth") {
                        put("role", "operator")
                        val method = when {
                            !personalIngress -> "token"
                            expectedDeviceToken != null -> "device-token"
                            else -> "tailscale"
                        }
                        put("method", replyMethod ?: method)
                        if (personalIngress) put("recoveryScope", recoveryScope)
                        deviceToken?.let { put("deviceToken", it) }
                        if (grantedScopes.isNotEmpty() || viewer != null) putJsonArray("scopes") { grantedScopes.forEach { add(it) } }
                        viewer?.let { put("profileActivityViewerId", it) }
                    }
                    if (advertiseSessionMessages) {
                        putJsonObject("features") { putJsonArray("events") { add(Events.SESSION_MESSAGE) } }
                    }
                    putJsonObject(
                        "snapshot",
                    ) { putJsonObject("sessionDefaults") { put("mainSessionKey", mainSessionKey) } }
                }
        }
    }

    private fun verifySignature(
        params: JsonObject?,
        device: JsonObject?,
    ): Boolean {
        val publicKey = device.string("publicKey") ?: return false
        val signature = device.string("signature") ?: return false
        val client = params.objectOrNull("client")
        val scopes =
            params?.get("scopes")?.jsonArray?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: return false
        val payload =
            listOf(
                "v2",
                device.string("id") ?: return false,
                client.string("id") ?: return false,
                client.string("mode") ?: return false,
                params.string("role") ?: return false,
                scopes.joinToString(","),
                device.long("signedAt")?.toString() ?: return false,
                params.objectOrNull("auth").string("token") ?: params.objectOrNull("auth").string("deviceToken").orEmpty(),
                device.string("nonce") ?: return false,
            ).joinToString("|")
        val key = Ed25519PublicKeyParameters(Base64.getUrlDecoder().decode(publicKey), 0)
        val signer = Ed25519Signer().apply { init(false, key) }
        val bytes = payload.toByteArray(Charsets.UTF_8)
        signer.update(bytes, 0, bytes.size)
        return signer.verifySignature(Base64.getUrlDecoder().decode(signature))
    }

    private fun ok(
        id: String,
        payload: JsonObject,
    ): String =
        frame(
            "res",
            buildJsonObject {
                put("id", id)
                put("ok", true)
                put("payload", payload)
            },
        )

    private fun ok(
        id: String,
        payload: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): String = ok(id, buildJsonObject(payload))

    private fun error(
        id: String,
        code: String,
        message: String,
    ): String =
        frame(
            "res",
            buildJsonObject {
                put("id", id)
                put("ok", false)
                putJsonObject("error") {
                    put("code", code)
                    put("message", message)
                }
            },
        )

    private fun frame(
        type: String,
        body: JsonObject,
    ): String =
        GatewayFrames.json.encodeToString(
            JsonObject.serializer(),
            buildJsonObject {
                put("type", type)
                body.forEach { (k, v) ->
                    put(k, v)
                }
            },
        )

    companion object {
        fun historyMessage(
            role: String,
            text: String,
            timestamp: Long,
        ): JsonObject =
            buildJsonObject {
                put("role", role)
                putJsonArray("content") {
                    add(
                        buildJsonObject {
                            put("type", "text")
                            put("text", text)
                        },
                    )
                }
                put("timestamp", timestamp)
            }

        fun sessionRow(
            key: String,
            displayName: String? = null,
            updatedAt: Long = 0,
            agentId: String? = null,
            origin: String? = null,
        ): JsonObject =
            buildJsonObject {
                put("key", key)
                displayName?.let { put("displayName", it) }
                put("updatedAt", updatedAt)
                agentId?.let { put("agentId", it) }
                origin?.let { put("origin", it) }
            }

        fun modelsPayload(): JsonObject =
            buildJsonObject {
                putJsonArray("models") {
                    add(
                        buildJsonObject {
                            put("provider", "openai")
                            put("id", "gpt-5.5")
                            put("name", "GPT 5.5")
                            put("current", true)
                        },
                    )
                    add(
                        buildJsonObject {
                            put("key", "anthropic/claude-opus-5")
                            put("name", "Claude Opus 5")
                        },
                    )
                    add(
                        buildJsonObject {
                            put("provider", "ollama")
                            put("id", "qwen3.5:397b-cloud")
                            put("name", "Qwen 397B")
                            put("available", false)
                        },
                    )
                }
            }
    }
}
