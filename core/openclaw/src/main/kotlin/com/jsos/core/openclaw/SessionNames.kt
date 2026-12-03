package com.jsos.core.openclaw

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * Public-safe session names, ported from JSOS 2.x. Routing keys look like
 * `agent:<agentId>:<origin>:...`; channel titles and phone numbers never leak into a label.
 */
object SessionNames {
    fun stableDisplayName(
        key: String,
        label: String? = null,
        displayName: String? = null,
        derivedTitle: String? = null,
        agentId: String? = null,
        origin: String? = null,
        deliveryContext: JsonObject? = null,
    ): String {
        val keyRoute = parseAgentSessionKey(key)
        val explicitDisplayName = displayName.cleanExplicitSessionLabel()
        val explicitLabel = label.cleanExplicitSessionLabel()
        val explicitDerivedTitle = derivedTitle.cleanExplicitSessionLabel()
        val rawDiscordLabel = displayName.rawDiscordChannelLabel() ?: label.rawDiscordChannelLabel()
        val keyAgentLabel = keyRoute?.agentId?.toAgentLabel()

        if (keyRoute != null) {
            if (keyRoute.origin == "whatsapp") return withAgent("WhatsApp", keyRoute)
            if (keyRoute.origin == "telegram") return withAgent("Telegram", keyRoute)
            if (keyRoute.origin == "main") {
                // A side session of a main session (`…:main:heartbeat`) is not that main session:
                // showing both as "Main" made two different conversations look like one.
                keyRoute.rest?.let { rest ->
                    val title =
                        listOf(explicitDisplayName, explicitLabel, explicitDerivedTitle)
                            .firstOrNull { it != null && !it.isGenericMainLabel() }
                            ?: rest.substringBefore(':').takeIf { it.isPublicPickerLabel() }?.toSideLabel()
                            ?: "Session"
                    return "${keyAgentLabel ?: "Main"} · $title"
                }
                val own =
                    if (keyRoute.agentId == "main") {
                        "Main"
                    } else {
                        explicitDisplayName.takeUnless { it.isGenericMainLabel() }
                            ?: explicitLabel.takeUnless { it.isGenericMainLabel() }
                            ?: keyAgentLabel
                            ?: key
                    }
                return own
            }
            // Origin before agent: "Discord · Review" keeps two agents' channels apart, while the
            // agent's own main session already carries the plain agent name.
            val base =
                explicitDisplayName ?: explicitLabel ?: rawDiscordLabel ?: explicitDerivedTitle
                    ?: keyRoute.origin.toOriginLabel() ?: keyAgentLabel ?: key
            return withAgent(base, keyRoute)
        }

        val agentLabel = agentId?.takeIf { it.isNotBlank() }?.toAgentLabel()
        if (agentLabel != null) {
            return when {
                isWhatsapp(key, origin, displayName, deliveryContext) -> "WhatsApp"
                isTelegram(key, origin, displayName, deliveryContext) -> "Telegram"
                else -> agentLabel
            }
        }

        return when {
            key.startsWith("agent:main:whatsapp:direct:") -> "WhatsApp"
            isTelegram(key, origin, displayName, deliveryContext) -> "Telegram"
            explicitLabel != null -> explicitLabel
            explicitDisplayName != null -> explicitDisplayName
            rawDiscordLabel != null -> rawDiscordLabel
            explicitDerivedTitle != null -> explicitDerivedTitle
            else ->
                origin?.toOriginLabel() ?: key.substringBefore(':').toOriginLabel()
                    ?: key.takeIf { ':' !in it && it.isPublicPickerLabel() } ?: "Session"
        }
    }

    /** The gateway's user conversations, excluding known background jobs. */
    fun shouldShowInPicker(session: SessionInfo): Boolean {
        if (session.key.isBlank()) return false
        val route = parseAgentSessionKey(session.key)
        val origin = route?.origin ?: session.key.substringBefore(':')
        if (listOf(origin, session.origin, session.kind).any { it?.lowercase() in BACKGROUND_ORIGINS }) return false
        val mainSuffix = route?.takeIf { it.origin == "main" }?.rest?.substringBefore(':')?.lowercase()
        return mainSuffix !in BACKGROUND_MAIN_SUFFIXES
    }

    private val BACKGROUND_ORIGINS = setOf("automation", "cron", "heartbeat", "subagent")
    private val BACKGROUND_MAIN_SUFFIXES = setOf("heartbeat", "openclaw-main-autoupdate-smoke", "smoke-test")

    /** Main first, then the messaging origins, then everything else alphabetically. */
    fun sortKey(name: String): String {
        val trimmed = name.trim().lowercase()
        val rank =
            when (trimmed) {
                "main" -> "00"
                "whatsapp" -> "01"
                "telegram" -> "02"
                else -> "90-$trimmed"
            }
        return "$rank|$trimmed"
    }

    private data class AgentSessionKey(
        val agentId: String,
        val origin: String,
        /** Everything after the origin: `agent:main:main:heartbeat` has the rest `heartbeat`. */
        val rest: String? = null,
    )

    private const val SIDE_LABEL_CHARS = 14

    private fun parseAgentSessionKey(key: String): AgentSessionKey? {
        val parts = key.split(":")
        if (parts.size < 3 || parts[0] != "agent") return null
        return AgentSessionKey(
            agentId = parts[1],
            origin = parts[2],
            rest = parts.drop(3).joinToString(":").takeIf { it.isNotBlank() },
        )
    }

    /** Generic names of another agent's sessions carry the agent, so two agents never collide. */
    private fun withAgent(
        base: String,
        route: AgentSessionKey,
    ): String {
        if (route.agentId == "main" || route.agentId.isBlank()) return base
        val agent = route.agentId.toAgentLabel()
        return if (base.equals(agent, ignoreCase = true) ||
            base.contains(agent, ignoreCase = true)
        ) {
            base
        } else {
            "$base · $agent"
        }
    }

    /** `heartbeat`, `openclaw-main-autoupdate-smoke` → a short, readable suffix. */
    private fun String.toSideLabel(): String =
        substringBefore(':')
            .replace('-', ' ')
            .replace('_', ' ')
            .trim()
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
            .take(SIDE_LABEL_CHARS)
            .trimEnd()

    private fun String?.isGenericMainLabel(): Boolean =
        this != null && lowercase() in setOf("main", "home", "default", "chat")

    private fun String.toOriginLabel(): String? =
        when (lowercase()) {
            "discord" -> "Discord"
            "slack" -> "Slack"
            "signal" -> "Signal"
            "imessage" -> "iMessage"
            "cron" -> "Automation"
            else -> null
        }

    private fun String.toAgentLabel(): String =
        when (lowercase()) {
            "main" -> "Main"
            else -> toReadableAgentLabel()
        }

    private fun String?.cleanExplicitSessionLabel(): String? {
        val trimmed = this?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (trimmed.startsWith("discord:", ignoreCase = true)) return null
        if (trimmed.startsWith("agent:", ignoreCase = true)) return null
        val withoutTransportPrefix = trimmed.removePrefixIgnoreCase("DC-").removePrefixIgnoreCase("Web-")
        val withoutAgentSuffix = withoutTransportPrefix.replace(Regex("\\s*\\([^)]*\\)\\s*$"), "").trim()
        return withoutAgentSuffix.withoutIdentifierTokens()?.toAgentLabel()
    }

    private fun String?.rawDiscordChannelLabel(): String? {
        val trimmed = this?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (!trimmed.startsWith("discord:", ignoreCase = true)) return null
        val channel = trimmed.substringAfterLast("#", missingDelimiterValue = "").trim()
        return channel.withoutIdentifierTokens()?.toAgentLabel()
    }

    /**
     * Drops snowflake ids, phone-number-like runs and hex hashes from a label and trims emoji
     * or punctuation at the edges ("1234567890123456789 #general" -> "general",
     * "\uD83E\uDD9E-review" -> "review"); null when nothing readable remains.
     */
    private fun String.withoutIdentifierTokens(): String? =
        replace(IDENTIFIER_TOKEN, " ")
            .replace(Regex("\\s+"), " ")
            .trim { !it.isLetterOrDigit() }
            .takeIf { it.isNotBlank() }

    private val IDENTIFIER_TOKEN =
        Regex(
            "\\+?[\\d\\s().-]{8,}|\\b[0-9a-f]{16,}\\b|\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f-]{12,}\\b",
            RegexOption.IGNORE_CASE,
        )

    private fun String.removePrefixIgnoreCase(prefix: String): String =
        if (startsWith(prefix, ignoreCase = true)) substring(prefix.length) else this

    private fun String.toReadableAgentLabel(): String {
        val normalized = removePrefix("discord-").takeIf { it.isNotBlank() } ?: this
        return normalized
            .split('-', '_')
            .filter { it.isNotBlank() }
            .joinToString("-") { it.toReadableAgentToken() }
            .ifBlank { this }
    }

    private fun String.toReadableAgentToken(): String =
        when (lowercase()) {
            "ai" -> "AI"
            "api" -> "API"
            "cli" -> "CLI"
            "codex" -> "Codex"
            "coding" -> "Coding"
            "dc" -> "DC"
            "general" -> "General"
            "gpt" -> "GPT"
            "hud" -> "HUD"
            "jsos" -> "JSOS"
            "lab" -> "Lab"
            "qwen" -> "Qwen"
            "stt" -> "STT"
            "tts" -> "TTS"
            "ui" -> "UI"
            "ux" -> "UX"
            else -> replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }

    private fun String.isPublicPickerLabel(): Boolean {
        val trimmed = trim()
        if (trimmed.isBlank()) return false
        if (trimmed.startsWith("agent:", ignoreCase = true)) return false
        if (trimmed.startsWith("discord:", ignoreCase = true)) return false
        if (trimmed.matches(Regex("[+\\d\\s().-]{6,}"))) return false
        if (IDENTIFIER_TOKEN.containsMatchIn(trimmed)) return false
        return true
    }

    private fun isWhatsapp(
        key: String,
        origin: String?,
        displayName: String?,
        deliveryContext: JsonObject?,
    ): Boolean =
        key.contains(":whatsapp:") ||
            origin.equals("whatsapp", ignoreCase = true) ||
            displayName?.startsWith("whatsapp", ignoreCase = true) == true ||
            deliveryContext.hasAny("phoneNumber", "contactId")

    private fun isTelegram(
        key: String,
        origin: String?,
        displayName: String?,
        deliveryContext: JsonObject?,
    ): Boolean =
        key.contains(":telegram:") ||
            origin.equals("telegram", ignoreCase = true) ||
            displayName?.startsWith("telegram", ignoreCase = true) == true ||
            deliveryContext.string("channel").equals("telegram", ignoreCase = true)

    private fun JsonObject?.hasAny(vararg names: String): Boolean {
        if (this == null) return false
        return names.any { name -> containsKey(name) && get(name) !is JsonNull }
    }
}
