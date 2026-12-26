package com.jsos.phone.ui

import com.jsos.core.openclaw.AgentActivity
import com.jsos.core.openclaw.ChatMessage
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.ModelOptions
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.SessionInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Connection and session facts the screens combine. */
internal data class LinkSnapshot(
    val connection: ConnectionState,
    val sessionKey: String?,
    val sessions: List<SessionInfo>,
    val unread: Map<String, Int>,
    val gatewayFingerprint: String? = null,
)

/** Conversation facts the screens combine. */
internal data class FeedSnapshot(
    val messages: List<ChatMessage>,
    val activity: AgentActivity,
    val models: ModelOptions,
    /** Tool the agent is running ("exec"), from the gateway's agent events. */
    val task: String? = null,
    val work: com.jsos.core.openclaw.WorkKind = com.jsos.core.openclaw.WorkKind.THINK,
)

internal fun OpenClawClient.linkSnapshots(
    displayedSessions: StateFlow<List<SessionInfo>> = sessions,
): Flow<LinkSnapshot> =
    combine(connectionState, currentSessionKey, displayedSessions, unreadSessions) { connection, key, listed, unread ->
        LinkSnapshot(connection, key, listed, unread, currentGatewayFingerprint)
    }

internal fun OpenClawClient.feedSnapshots(): Flow<FeedSnapshot> =
    combine(messages, agentActivity, modelOptions, agentTask, toolRun) { rows, state, models, name, tools ->
        FeedSnapshot(rows, state, models, name, com.jsos.core.openclaw.activeWork(name, tools))
    }

/** The link without the sessions hidden on this phone; the open session always stays. */
internal fun LinkSnapshot.withoutHidden(hidden: Set<String>): LinkSnapshot =
    if (hidden.isEmpty()) this else copy(sessions = sessions.filter { it.key == sessionKey || it.key !in hidden })

internal fun Flow<LinkSnapshot>.withoutHidden(hidden: Flow<Set<String>>): Flow<LinkSnapshot> =
    combine(this, hidden) { link, keys -> link.withoutHidden(keys) }

internal fun OpenClawClient.linkNow(
    displayedSessions: StateFlow<List<SessionInfo>> = sessions,
): LinkSnapshot =
    LinkSnapshot(
        connectionState.value,
        currentSessionKey.value,
        displayedSessions.value,
        unreadSessions.value,
        currentGatewayFingerprint,
    )

internal fun OpenClawClient.feedNow(): FeedSnapshot =
    FeedSnapshot(messages.value, agentActivity.value, modelOptions.value, agentTask.value,
        com.jsos.core.openclaw.activeWork(agentTask.value, toolRun.value))

/** "Idle", "Thinking", "Writing" or "Working · exec" for status rows and chips. */
internal fun agentStatusLabel(
    activity: AgentActivity,
    task: String?,
): String =
    when {
        task != null -> "Working · $task"
        activity == AgentActivity.Thinking -> "Thinking"
        activity == AgentActivity.Writing -> "Writing"
        else -> "Idle"
    }

/** Display name of a session: the listed name, else the stable name derived from the key. */
internal fun sessionDisplayName(
    key: String?,
    sessions: List<SessionInfo>,
): String = sessions.firstOrNull { it.key == key }?.name ?: key?.let { SessionInfo(key = it).name } ?: "Main"

internal fun clockTime(timestampMs: Long): String =
    Instant.ofEpochMilli(timestampMs).atZone(ZoneId.systemDefault()).format(CLOCK)

private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal const val STOP_TIMEOUT_MS = 5_000L
