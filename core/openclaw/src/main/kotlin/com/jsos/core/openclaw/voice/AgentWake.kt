package com.jsos.core.openclaw.voice

import com.jsos.core.openclaw.SessionInfo
import java.util.Locale

/**
 * Routes Agent Wake utterances to a session, ported from JSOS 2.x `AgentWakeRouter`. An agent
 * name counts only at the start of an utterance ("Review, wie spät ist es"), so ordinary text
 * never switches sessions by accident; a lone name switches without sending; sleep and stop
 * words end or reset the mode.
 */
object AgentWake {
    enum class Action { SendToAgent, SwitchOnly, ContinueActive, ClearActive, Sleep, NoMatch, Empty }

    data class Decision(
        val action: Action,
        val session: SessionInfo? = null,
        val message: String = "",
        val label: String? = null,
    )

    private data class AgentAliases(
        val label: String,
        val aliases: List<String>,
    )

    private val clearActiveCommands = setOf("stop", "stopp", "stop session", "session stop")
    private val sleepCommands = setOf("wake off", "agent wake off", "wake mode off", "ruhe", "pause", "schlafen")

    fun route(
        rawText: String,
        sessions: List<SessionInfo>,
        activeSessionKey: String?,
    ): Decision {
        val text = rawText.trim()
        val normalized = normalize(text)
        if (normalized.isBlank()) return Decision(Action.Empty)
        if (normalized in sleepCommands) return Decision(Action.Sleep)
        if (normalized in clearActiveCommands) return Decision(Action.ClearActive)

        val leading = findLeadingAgent(normalized, agentsFor(sessions))
        if (leading != null) {
            val (agent, aliasWords) = leading
            val session = sessions.firstOrNull { it.name.equals(agent.label, ignoreCase = true) }
            val message = dropLeadingWords(text, aliasWords).trim().trimStart(',', ':', '-').trim()
            return when {
                session == null -> Decision(Action.NoMatch, message = text, label = agent.label)
                message.isBlank() -> Decision(Action.SwitchOnly, session = session, label = agent.label)
                else -> Decision(Action.SendToAgent, session = session, message = message, label = agent.label)
            }
        }
        val active = activeSessionKey?.let { key -> sessions.firstOrNull { it.key == key } }
        return if (active != null) {
            Decision(Action.ContinueActive, session = active, message = text, label = active.name)
        } else {
            Decision(Action.NoMatch, message = text)
        }
    }

    private fun agentsFor(sessions: List<SessionInfo>): List<AgentAliases> =
        sessions
            .map { it.name.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .map { label ->
                val aliases =
                    buildList {
                        add(label)
                        // "Discord · Review" also answers to "Review"; the agent part comes last.
                        label
                            .substringAfterLast('·', "")
                            .trim()
                            .takeIf { it.isNotBlank() }
                            ?.let { add(it) }
                        when (label.lowercase(Locale.ROOT)) {
                            "main" -> addAll(listOf("assistant", "primary", "hauptagent"))
                            "whatsapp" -> addAll(listOf("whatsepp", "whatsap", "whats app", "what's app"))
                        }
                    }
                AgentAliases(label, aliases.distinct())
            }

    private fun findLeadingAgent(
        normalizedText: String,
        agents: List<AgentAliases>,
    ): Pair<AgentAliases, Int>? {
        val words = normalizedText.split(' ').filter { it.isNotBlank() }
        for (agent in agents) {
            for (alias in agent.aliases.sortedByDescending { normalize(it).length }) {
                val normalizedAlias = normalize(alias)
                if (normalizedAlias.isBlank()) continue
                val aliasWords = normalizedAlias.split(' ').filter { it.isNotBlank() }
                if (normalizedText == normalizedAlias || normalizedText.startsWith("$normalizedAlias ")) {
                    return agent to aliasWords.size
                }
            }
        }
        for (agent in agents) {
            for (alias in agent.aliases.sortedByDescending { normalize(it).length }) {
                val aliasWords = normalize(alias).split(' ').filter { it.isNotBlank() }
                if (aliasWords.size == 1 && words.isNotEmpty() && fuzzyWordMatch(words.first(), aliasWords.first())) {
                    return agent to 1
                }
            }
        }
        return null
    }

    private fun fuzzyWordMatch(
        word: String,
        alias: String,
    ): Boolean {
        if (word.length < 4 || alias.length < 4) return false
        if (word.firstOrNull() != alias.firstOrNull()) return false
        val maxDistance = if (alias.length >= 6) 2 else 1
        return levenshtein(word, alias) <= maxDistance
    }

    private fun levenshtein(
        a: String,
        b: String,
    ): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val previous = IntArray(b.length + 1) { it }
        val current = IntArray(b.length + 1)
        for (i in a.indices) {
            current[0] = i + 1
            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                current[j + 1] = minOf(current[j] + 1, previous[j + 1] + 1, previous[j] + cost)
            }
            current.copyInto(previous)
        }
        return previous[b.length]
    }

    private fun normalize(text: String): String =
        text
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9äöüß]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private fun dropLeadingWords(
        text: String,
        count: Int,
    ): String {
        if (count <= 0) return text
        val parts = text.trim().split(Regex("\\s+"), limit = count + 1)
        return parts.getOrElse(count) { "" }
    }
}
