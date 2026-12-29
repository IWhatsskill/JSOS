package com.jsos.core.openclaw

import kotlinx.serialization.json.JsonObject

sealed interface ConnectionState {
    data object Disconnected : ConnectionState

    data object Connecting : ConnectionState

    data object Authenticating : ConnectionState

    data class Connected(
        val protocol: Int?,
    ) : ConnectionState

    /** The gateway wants a human to approve this device; the client keeps retrying. */
    data class PairingRequired(
        val message: String,
    ) : ConnectionState

    data class Error(
        val message: String,
    ) : ConnectionState
}

enum class AgentActivity { Ready, Thinking, Writing }

enum class Role { User, Assistant }

/** The state of a submitted question. Acceptance alone never proves a reply. */
enum class FollowUpState { Queued, Processing, Checking, Failed, Answered }

data class ChatMessage(
    val id: String,
    val role: Role,
    val content: String,
    val timestamp: Long,
    /** Spoken, not typed: a voice command, an Agent Wake utterance or a Live Talk transcript. */
    val voice: Boolean = false,
    val timestampKnown: Boolean = true,
    val work: ChatToolRun? = null,
    val gatewayMessageId: String? = null,
    val truncated: Boolean = false,
    val followUp: FollowUpState? = null,
    val replyRunId: String? = null,
    val images: List<ReplyImage> = emptyList(),
    /** Local adjustment to a running answer, not the start of a new turn. */
    val steering: Boolean = false,
)

/** Only a new turn takes the streaming cursor away from the answering agent. */
fun List<ChatMessage>.answerIndex(): Int = indexOfLast {
    it.role == Role.Assistant || (it.followUp == null && !it.steering)
}.takeIf { it >= 0 && this[it].role == Role.Assistant } ?: -1

data class SessionInfo(
    val key: String,
    val displayName: String? = null,
    val label: String? = null,
    val derivedTitle: String? = null,
    val updatedAt: Long? = null,
    val kind: String? = null,
    val agentId: String? = null,
    val origin: String? = null,
    val deliveryContext: JsonObject? = null,
    /** Companion presentation only. The gateway's labels and routing key stay intact. */
    val presentationName: String? = null,
    val usage: SessionContextUsage = SessionContextUsage(),
) {
    /** Public-safe display name derived from the routing key and labels. */
    val name: String
        get() =
            presentationName ?: SessionNames.stableDisplayName(
                key = key,
                label = label,
                displayName = displayName,
                derivedTitle = derivedTitle,
                agentId = agentId,
                origin = origin,
                deliveryContext = deliveryContext,
            )
}

data class ModelOption(
    val label: String,
    val command: String,
    val description: String,
    val contextWindow: Long? = null,
    val supportsFastMode: Boolean? = null,
    val selectable: Boolean = true,
    val effectiveFastMode: String? = null,
) {
    val ref: String get() = command.removePrefix("/model").trim().ifBlank { command }

    val provider: String get() = ref.substringBefore('/', missingDelimiterValue = "").trim().lowercase()
}

/** Display settings confirmed for the caller's still-active gateway and session. */
data class ChatSessionMetadata(val agent: String?, val model: String?, val thinking: String?)

data class ModelOptions(
    val options: List<ModelOption>,
    val currentLabel: String,
    val currentRef: String?,
    val thinkingLevel: String? = null,
    val fastMode: String? = null,
    val thinkingLevels: List<String> = emptyList(),
    val effectiveFastMode: String? = null,
    val sessionAgentId: String? = null,
)

data class ImageAttachment(
    val base64: String,
    val fileName: String? = null,
)

data class MoreHistory(
    val prepended: Int,
    val hasMore: Boolean,
)

/** What a companion surface (HUD, Watch) needs to mirror the conversation as it happens. */
sealed interface ChatEvent {
    data class Thinking(
        val messageId: String,
    ) : ChatEvent

    data class Stream(
        val messageId: String,
        val chunk: String,
        val fullText: String,
    ) : ChatEvent

    data class StreamEnd(
        val messageId: String,
    ) : ChatEvent

    /** [observed] marks a run another client started. Interrupted turns can retain their draft. */
    data class Message(
        val message: ChatMessage,
        val observed: Boolean = false,
        val sessionKey: String? = null,
        val selectionStamp: String? = null,
        val replyRunId: String? = null,
        val completed: Boolean = true,
        val localInsertion: Boolean = false,
    ) : ChatEvent

    data class History(
        val messages: List<ChatMessage>,
    ) : ChatEvent

    data class SessionChanged(
        val sessionKey: String?,
        val sessionName: String?,
    ) : ChatEvent
}
