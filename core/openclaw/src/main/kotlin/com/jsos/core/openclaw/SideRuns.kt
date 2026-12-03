package com.jsos.core.openclaw

/**
 * A run in a session other than the open one, started with [OpenClawClient.sendToSession] - for
 * several agents at once (a room of agents) without touching the conversation on screen. Each
 * carries the caller's [tag]. A run that takes longer than the client waits ends as [TimedOut];
 * its answer may still come as [LateFinal] for a while.
 */
sealed interface SideRunEvent {
    val tag: String

    data class Accepted(
        override val tag: String,
        val runId: String,
        val sessionKey: String,
    ) : SideRunEvent

    /** The whole text so far. */
    data class Text(
        override val tag: String,
        val text: String,
    ) : SideRunEvent

    data class Final(
        override val tag: String,
        val text: String,
    ) : SideRunEvent

    data class TimedOut(
        override val tag: String,
    ) : SideRunEvent

    data class LateFinal(
        override val tag: String,
        val text: String,
    ) : SideRunEvent

    data class Stopped(
        override val tag: String,
    ) : SideRunEvent

    /** [requestNotSent] allows a caller to wait for the intended gateway without risking a resend. */
    data class Error(
        override val tag: String,
        val message: String,
        val deliveryUncertain: Boolean = false,
        val requestNotSent: Boolean = false,
    ) : SideRunEvent
}

/** The agents the gateway has configured (`agents.list`), with how their sessions are keyed. */
data class AgentCatalog(
    val defaultId: String = "main",
    val mainKey: String = "main",
    /** `per-sender` (one session per agent: `agent:<id>:<mainKey>`) or `global`. */
    val scope: String = "per-sender",
    val agents: List<AgentInfo> = emptyList(),
    /** The default advertised by the server, without the legacy local fallback. */
    val reportedDefaultId: String? = null,
)

data class AgentInfo(
    val id: String,
    val name: String? = null,
    val emoji: String? = null,
    val defaultPermissionMode: String? = null,
)

/** Model and thinking level for a session before a side run; null sets the gateway's default. */
data class SessionSettings(
    val model: String? = null,
    val thinking: String? = null,
)

/** The WebSocket upgrade to [originUrl] was refused with [httpCode] (302/401/403: the proxy wants a login). */
data class HandshakeRejection(
    val originUrl: String,
    val httpCode: Int,
    val selection: Long,
) {
    val loginRequired: Boolean get() =
        httpCode == HTTP_FOUND ||
            httpCode == HTTP_UNAUTHORIZED ||
            httpCode == HTTP_FORBIDDEN

    private companion object {
        const val HTTP_FOUND = 302
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
    }
}
