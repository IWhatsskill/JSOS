package com.jsos.phone.hud

import com.jsos.core.openclaw.PendingQuestion
import com.jsos.core.openclaw.QuestionItem
import com.jsos.core.openclaw.QuestionOption
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** One local, expiring choice. A contact or phone number must never reach the gateway. */
internal class LocalHudChoices(
    private val scope: CoroutineScope,
    private val elapsed: () -> Long,
) {
    private data class Selection(
        val id: String,
        val labels: List<String>,
        val expires: Long,
        val stillCurrent: () -> Boolean,
        val select: (Int) -> Unit,
    )

    private var current: Selection? = null
    val question = MutableStateFlow<PendingQuestion?>(null)

    @Synchronized
    fun show(
        title: String,
        labels: List<String>,
        stillCurrent: () -> Boolean,
        select: (Int) -> Unit,
    ): Boolean {
        if (labels.size !in 1..12 || labels.distinct().size != labels.size || labels.any { it.isBlank() }) return false
        if (!stillCurrent()) return false
        val id = PREFIX + UUID.randomUUID()
        val snapshot = labels.toList()
        current = Selection(id, snapshot, elapsed() + LIFETIME_MS, stillCurrent, select)
        question.value = PendingQuestion(
            id = id,
            questions = listOf(QuestionItem(id, "Anruf", title, snapshot.map { QuestionOption(it) })),
            expiresAtMs = System.currentTimeMillis() + LIFETIME_MS,
        )
        scope.launch {
            delay(LIFETIME_MS)
            clear(id)
        }
        return true
    }

    @Synchronized
    fun clear(id: String? = null) {
        if (id != null && id != current?.id) return
        current = null
        question.value = null
    }

    @Synchronized
    fun discardIfStale() {
        current?.let { if (!it.stillCurrent() || elapsed() >= it.expires) clear(it.id) }
    }

    @Synchronized
    fun accept(id: String, answers: Map<String, List<String>>) {
        val pending = current?.takeIf { it.id == id } ?: return
        clear(id)
        if (elapsed() >= pending.expires || !pending.stillCurrent()) return
        val label = answers[id]?.singleOrNull() ?: return
        val index = pending.labels.indexOf(label)
        if (index >= 0) pending.select(index)
    }

    companion object {
        private const val PREFIX = "local-call-"
        private const val LIFETIME_MS = 45_000L
        fun owns(id: String): Boolean = id.startsWith(PREFIX)
    }
}
