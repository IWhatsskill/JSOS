package com.jsos.core.openclaw

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Gateway request methods used by JSOS. */
object Methods {
    const val CONNECT = "connect"
    const val CHAT_SEND = "chat.send"
    const val CHAT_ABORT = "chat.abort"
    const val AGENTS_LIST = "agents.list"
    const val SESSIONS_PATCH = "sessions.patch"
    const val SESSIONS_DESCRIBE = "sessions.describe"
    const val CHAT_HISTORY = "chat.history"
    const val CHAT_MESSAGE_GET = "chat.message.get"
    const val SESSIONS_LIST = "sessions.list"
    const val SESSIONS_SUBSCRIBE = "sessions.subscribe"
    const val SESSIONS_CREATE = "sessions.create"
    const val SESSIONS_RESET = "sessions.reset"
    const val SESSIONS_MESSAGES_SUBSCRIBE = "sessions.messages.subscribe"
    const val SESSIONS_MESSAGES_UNSUBSCRIBE = "sessions.messages.unsubscribe"
    const val SESSION_CREATE = "session.create"
    const val MODELS_LIST = "models.list"
    const val TALK_SESSION_CREATE = "talk.session.create"
    const val TALK_SESSION_APPEND_AUDIO = "talk.session.appendAudio"
    const val TALK_SESSION_CANCEL_OUTPUT = "talk.session.cancelOutput"
    const val TALK_SESSION_CLOSE = "talk.session.close"
    const val TALK_SESSION_SUBMIT_TOOL_RESULT = "talk.session.submitToolResult"
    const val TALK_CLIENT_TOOL_CALL = "talk.client.toolCall"
    const val EXEC_APPROVAL_LIST = "exec.approval.list"
    const val EXEC_APPROVAL_RESOLVE = "exec.approval.resolve"
    const val SYSTEM_AGENT_APPROVAL_LIST = "openclaw.approval.list"
    const val PLUGIN_APPROVAL_LIST = "plugin.approval.list"
    const val PLUGIN_APPROVAL_RESOLVE = "plugin.approval.resolve"
    const val APPROVAL_RESOLVE = "approval.resolve"
    const val QUESTION_LIST = "question.list"
    const val QUESTION_RESOLVE = "question.resolve"
}

/** Gateway event names used by JSOS. */
object Events {
    const val CONNECT_CHALLENGE = "connect.challenge"
    const val CHAT = "chat"
    const val SESSION_MESSAGE = "session.message"
    const val SESSIONS_CHANGED = "sessions.changed"
    const val AGENT = "agent"
    const val TALK = "talk.event"
    const val HEARTBEAT = "heartbeat"
    const val TICK = "tick"
    const val EXEC_APPROVAL_REQUESTED = "exec.approval.requested"
    const val EXEC_APPROVAL_RESOLVED = "exec.approval.resolved"
    const val SYSTEM_AGENT_APPROVAL_REQUESTED = "openclaw.approval.requested"
    const val SYSTEM_AGENT_APPROVAL_RESOLVED = "openclaw.approval.resolved"
    const val PLUGIN_APPROVAL_REQUESTED = "plugin.approval.requested"
    const val PLUGIN_APPROVAL_RESOLVED = "plugin.approval.resolved"
    const val QUESTION_REQUESTED = "question.requested"
    const val QUESTION_RESOLVED = "question.resolved"
}

/** One frame from the gateway: a response to one of our requests or a server-pushed event. */
sealed interface GatewayFrame {
    data class Response(
        val id: String,
        val ok: Boolean,
        val payload: JsonObject?,
        val error: JsonObject?,
        /** The payload when it is a bare array, as the approval lists answer; null otherwise. */
        val items: List<JsonElement>? = null,
    ) : GatewayFrame {
        val errorCode: String? get() = error.string("code")
        val errorMessage: String? get() = error.string("message")
    }

    data class Event(
        val name: String,
        val payload: JsonObject?,
        val seq: Long?,
    ) : GatewayFrame
}

object GatewayFrames {
    val json: Json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

    /** Parses a frame; anything that is not a JSON object with a known `type` yields null. */
    fun parse(text: String): GatewayFrame? {
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        return when (obj.string("type")) {
            "res" ->
                GatewayFrame.Response(
                    id = obj.string("id") ?: return null,
                    ok = obj["ok"]?.jsonPrimitive?.booleanOrNull ?: false,
                    payload = obj.objectOrNull("payload"),
                    error = obj.objectOrNull("error"),
                    items = obj.arrayOrNull("payload"),
                )
            "event" ->
                GatewayFrame.Event(
                    name = obj.string("event") ?: return null,
                    payload = obj.objectOrNull("payload"),
                    seq = obj["seq"]?.jsonPrimitive?.longOrNull,
                )
            else -> null
        }
    }

    fun request(
        id: String,
        method: String,
        params: JsonObject?,
    ): String =
        json.encodeToString(
            JsonObject.serializer(),
            buildJsonObject {
                put("type", "req")
                put("id", id)
                put("method", method)
                if (params != null) put("params", params)
            },
        )
}

// Small, explicit JSON accessors; the gateway payloads are loosely typed on purpose.

fun JsonObject?.string(name: String): String? {
    val value = this?.get(name) ?: return null
    if (value is JsonNull) return null
    return (value as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
}

fun JsonObject?.long(name: String): Long? = (this?.get(name) as? JsonPrimitive)?.longOrNull

fun JsonObject?.int(name: String): Int? = (this?.get(name) as? JsonPrimitive)?.intOrNull

fun JsonObject?.boolean(name: String): Boolean = (this?.get(name) as? JsonPrimitive)?.booleanOrNull ?: false

fun JsonObject?.objectOrNull(name: String): JsonObject? = this?.get(name) as? JsonObject

fun JsonObject?.arrayOrNull(name: String): List<JsonElement>? =
    runCatching {
        this?.get(name)?.jsonArray?.toList()
    }.getOrNull()
