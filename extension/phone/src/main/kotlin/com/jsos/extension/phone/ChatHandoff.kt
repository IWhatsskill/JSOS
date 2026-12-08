package com.jsos.extension.phone

import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.SessionNames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

data class HandoffChat(val id: String, val title: String, val detail: String = "")

data class HandoffMessage(val speaker: String, val text: String)

data class HandoffTranscript(
    val messages: List<HandoffMessage>,
    val totalMessages: Int = messages.size,
    val shortened: Boolean = false,
)

data class HandoffChoice(val title: String, val detail: String = "")

data class HandoffPage(
    val title: String,
    val choices: List<HandoffChoice> = emptyList(),
    val preview: String = "",
    val status: String = "",
    val confirmsSend: Boolean = false,
    val sending: Boolean = false,
)

/** One handoff draft per surface. Sources are addressed by ID and are never opened as a side effect. */
class ChatHandoff(
    private val client: OpenClawClient,
    private val scope: CoroutineScope,
    private val sourceName: String,
    private val chats: List<HandoffChat>,
    private val read: suspend (HandoffChat) -> HandoffTranscript?,
) {
    private data class Target(val key: String, val title: String)
    private data class Draft(val chat: HandoffChat, val quote: String, val coverage: String)
    private enum class Step { SOURCE, LOADING, TARGET, REVIEW, SENDING, RESULT }

    private val gateway = client.currentGatewayFingerprint
    private var step = Step.SOURCE
    private var draft: Draft? = null
    private var targets: List<Target> = emptyList()
    private var target: Target? = null
    private var task: Job? = null
    private var closed = false
    private val _page = MutableStateFlow(sourcePage())
    val page = _page.asStateFlow()

    private fun sourcePage() = HandoffPage(
        "An JARVIS · Chat wählen",
        chats.map { HandoffChoice(it.title, it.detail) },
        status = if (chats.isEmpty()) "Keine gespeicherten Chats verfügbar." else "",
    )

    @Synchronized
    fun choose(shown: HandoffPage, index: Int) {
        if (closed || shown !== _page.value || index !in shown.choices.indices) return
        when (step) {
            Step.SOURCE -> load(chats[index])
            Step.TARGET -> {
                target = targets[index]
                showReview()
            }
            Step.REVIEW -> if (index == 0) showTargets() else send()
            else -> Unit
        }
    }

    /** True when the previous stage owns the back action. Otherwise the caller closes the picker. */
    @Synchronized
    fun back(): Boolean = when (step) {
        Step.LOADING, Step.TARGET -> {
            task?.cancel()
            step = Step.SOURCE
            _page.value = sourcePage()
            true
        }
        Step.REVIEW -> {
            showTargets()
            true
        }
        Step.SENDING -> true
        Step.RESULT, Step.SOURCE -> false
    }

    @Synchronized
    fun close() {
        closed = true
        if (step != Step.SENDING) task?.cancel()
    }

    private fun load(chat: HandoffChat) {
        step = Step.LOADING
        _page.value = HandoffPage("An JARVIS", status = "Lade ${chat.title} …")
        task = scope.launch {
            val result = try {
                val transcript = read(chat)
                val excerpt = transcript?.let { excerpt(chat, it) }
                val destinations = if (excerpt != null) jarvisTargets() else emptyList()
                excerpt to destinations
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null to emptyList()
            }
            synchronized(this@ChatHandoff) {
                if (closed || step != Step.LOADING) return@launch
                draft = result.first
                targets = result.second
                when {
                    draft == null -> result("Für diesen Chat ist zurzeit kein Verlauf verfügbar.")
                    targets.isEmpty() -> result("Kein erreichbarer JARVIS-Zielchat.")
                    else -> showTargets()
                }
            }
        }
    }

    private fun showTargets() {
        step = Step.TARGET
        _page.value = HandoffPage(
            "JARVIS-Zielchat wählen",
            targets.map { HandoffChoice(it.title) },
            status = draft?.chat?.title.orEmpty(),
        )
    }

    private fun showReview() {
        val content = checkNotNull(draft)
        val destination = checkNotNull(target)
        step = Step.REVIEW
        _page.value = HandoffPage(
            title = "Vorschau",
            choices = listOf(HandoffChoice("Ziel ändern"), HandoffChoice("Senden", destination.title)),
            preview = "Ziel: ${destination.title}\nQuelle: $sourceName · ${content.chat.title}\n${content.coverage}\n\n${content.quote}",
            confirmsSend = true,
        )
    }

    private fun send() {
        val fingerprint = gateway
        val content = checkNotNull(draft)
        val destination = checkNotNull(target)
        if (fingerprint == null || fingerprint != client.currentGatewayFingerprint) {
            result("Gateway gewechselt. Wähle den Zielchat erneut.")
            return
        }
        step = Step.SENDING
        _page.value = HandoffPage("An JARVIS", status = "Wird gesendet …", sending = true)
        val key = UUID.randomUUID().toString()
        task = scope.launch {
            val quote = content.quote.lineSequence().joinToString("\n") { "> $it" }
            val message = "Weitergegebener Chat aus $sourceName · ${content.chat.title}\n" +
                "${content.coverage}\n\n$quote"
            val sent = client.sendToSession(
                tag = "chat-handoff:$key", sessionKey = destination.key, text = message,
                idempotencyKey = key, expectedGatewayFingerprint = fingerprint,
            )
            synchronized(this@ChatHandoff) {
                if (!closed) result(if (sent) "An ${destination.title} gesendet."
                    else "Versand nicht bestätigt. Bitte prüfe den Zielchat vor einem erneuten Senden.")
            }
        }
    }

    private fun result(message: String) {
        step = Step.RESULT
        _page.value = HandoffPage("An JARVIS", status = message)
    }

    private suspend fun jarvisTargets(): List<Target> {
        val fingerprint = gateway ?: return emptyList()
        if (client.currentGatewayFingerprint != fingerprint) return emptyList()
        val catalog = client.listAgents() ?: return emptyList()
        val named = catalog.agents.filter { it.id.equals("jarvis", true) || it.name.equals("jarvis", true) }
        val agent = when (named.size) {
            1 -> named.single()
            0 -> catalog.agents.singleOrNull { it.id == "main" && it.id == catalog.defaultId }
            else -> null
        } ?: return emptyList()
        client.refreshSessions()
        if (client.currentGatewayFingerprint != fingerprint) return emptyList()
        val prefix = "agent:${agent.id}:"
        return client.sessions.value.asSequence()
            .filter { it.key.startsWith(prefix) && SessionNames.shouldShowInPicker(it) }
            .distinctBy { it.key }
            .take(100)
            .map { Target(it.key, it.name.take(64)) }
            .toList()
    }

    private fun excerpt(chat: HandoffChat, transcript: HandoffTranscript): Draft? {
        val entries = transcript.messages.filter { it.text.isNotBlank() }
        var remaining = 3200
        var shortened = transcript.shortened
        val parts = mutableListOf<String>()
        for (entry in entries.asReversed()) {
            val prefix = entry.speaker.lineSequence().first().take(35) + ": "
            val allowance = remaining - prefix.length
            if (allowance < 50) break
            val text = entry.text.trim()
            if (text.length > allowance && parts.isNotEmpty()) break
            val shown = if (text.length > allowance) {
                shortened = true
                "… " + text.takeLast(allowance - 2)
            } else text
            parts += prefix + shown
            remaining -= prefix.length + shown.length + 2
        }
        if (parts.isEmpty()) return null
        val total = maxOf(transcript.totalMessages, entries.size)
        val coverage = if (parts.size < total || shortened) "${parts.size} von $total Nachrichten · Auszug"
            else "$total Nachrichten"
        return Draft(chat, parts.asReversed().joinToString("\n\n"), coverage)
    }
}
