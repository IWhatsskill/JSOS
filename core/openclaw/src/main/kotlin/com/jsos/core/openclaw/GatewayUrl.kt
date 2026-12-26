package com.jsos.core.openclaw

/**
 * Gateway address rules, unchanged from JSOS 2.x: a bare host stays `ws://` for local and
 * private gateways; a full `wss://` URL opts into TLS. The Origin header follows the scheme.
 */
object GatewayUrl {
    const val DEFAULT_PORT = 18789

    fun webSocketUrl(
        host: String,
        port: Int = DEFAULT_PORT,
    ): String {
        val trimmedHost = host.trim().trimEnd('/')
        return if (hasWebSocketScheme(trimmedHost)) trimmedHost else "ws://${appendPortIfMissing(trimmedHost, port)}"
    }

    fun originUrl(webSocketUrl: String): String {
        val trimmed = webSocketUrl.trim().trimEnd('/')
        val secure = trimmed.startsWith("wss://", ignoreCase = true)
        val withoutScheme =
            when {
                secure -> trimmed.substring("wss://".length)
                trimmed.startsWith("ws://", ignoreCase = true) -> trimmed.substring("ws://".length)
                else -> trimmed
            }
        val authority = withoutScheme.substringBefore("/")
        return "${if (secure) "https" else "http"}://$authority"
    }

    fun isCleartext(webSocketUrl: String): Boolean = webSocketUrl.trim().startsWith("ws://", ignoreCase = true)

    private fun hasWebSocketScheme(value: String): Boolean =
        value.startsWith("ws://", ignoreCase = true) || value.startsWith("wss://", ignoreCase = true)

    private fun appendPortIfMissing(
        value: String,
        port: Int,
    ): String = if (value.contains(Regex(":\\d+$"))) value else "$value:$port"
}

/** Everything the client needs to reach one gateway. The token is a secret: never log it. */
data class GatewayConfig(
    val host: String,
    val port: Int = GatewayUrl.DEFAULT_PORT,
    val token: String,
    val locale: String = "de-DE",
    val clientVersion: String = "3.0.0",
    /** A personal login must never be attempted with the shared gateway credential. */
    val personalLoginSlot: String? = null,
) {
    val webSocketUrl: String get() = GatewayUrl.webSocketUrl(host, port)
    val originUrl: String get() = GatewayUrl.originUrl(webSocketUrl)
}
