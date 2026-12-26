package com.jsos.core.openclaw

import kotlinx.serialization.json.JsonObject

/** Access under the client run lock. Restoring an entry never initiates a send. */
internal class FollowUps {
    data class Owner(val gateway: String, val session: String)

    class Entry(
        val owner: Owner,
        val request: String,
        val answerId: String,
        val question: ChatMessage,
        val previousOccurrences: Int,
        val submittedDuring: String? = null,
    ) {
        var run = request
        var state = FollowUpState.Queued
        // Preserve the receipt and duplicate guard even when only server history owns the row.
        var historyOnly = false
        var parentUnconfirmed = false
        var admitted = false
        var consumedId: String? = null
        var answer: ChatMessage? = null
        var deferred: JsonObject? = null
        var sequence: Long? = null
        val terminal get() = state == FollowUpState.Answered || state == FollowUpState.Failed
        fun row() = question.copy(followUp = state, replyRunId = run, gatewayMessageId = consumedId)
    }

    companion object { const val MAX_PENDING = 32 }

    private val entries = mutableListOf<Entry>()
    private val completed = linkedSetOf<Pair<Owner, String>>()

    fun clear() {
        entries.clear()
        completed.clear()
    }

    /** Include a reservation before socket dispatch. A crash in that gap leaves an uncertain input. */
    fun snapshot(): List<StoredFollowUp> = entries.filterNot { it.terminal }.map {
        StoredFollowUp(it.owner.session, it.request, it.run, it.answerId, it.question.id,
            it.question.content, it.question.timestamp, it.question.voice, it.previousOccurrences, it.consumedId)
    }

    fun restore(gateway: String, pending: List<StoredFollowUp>) {
        clear()
        pending.forEach { saved ->
            // Older clients journalled the stop command as a pending question.
            if (saved.text.trim().equals("/stop", ignoreCase = true)) return@forEach
            val owner = Owner(gateway, saved.session)
            val row = ChatMessage(saved.localId, Role.User, saved.text, saved.time, voice = saved.voice)
            entries += Entry(owner, saved.request, saved.answerId, row, saved.previousOccurrences).apply {
                run = saved.run
                // An input receipt alone cannot establish that the old run is still alive.
                parentUnconfirmed = true
                consumedId = saved.consumedId
                admitted = true
                state = FollowUpState.Checking
            }
        }
    }

    fun connectionLost() {
        entries.filterNot { it.terminal }.forEach { it.state = FollowUpState.Checking }
    }

    fun reserve(
        owner: Owner, request: String, answer: String, row: ChatMessage, current: List<ChatMessage>,
        submittedDuring: String? = null,
    ): Entry? {
        // Never evict an unanswered question to make space for a new one.
        if (entries.count { !it.terminal } >= MAX_PENDING) return null
        val previous = current.count { it.role == Role.User && it.content == row.content }
        return Entry(owner, request, answer, row, previous, submittedDuring).also { entries.add(it) }
    }

    fun discard(entry: Entry) { entries.remove(entry) }

    fun find(owner: Owner, run: String?): Entry? =
        entries.firstOrNull { it.owner == owner && (it.run == run || it.request == run) }

    fun waiting(owner: Owner) = entries.filter { it.owner == owner && !it.terminal }

    fun ids(owner: Owner) = waiting(owner).map { it.run }.distinct()

    fun needsCheck(owner: Owner) = entries.any { it.owner == owner && it.admitted && !it.terminal }

    fun duplicate(owner: Owner, text: String, localId: String?): Boolean = waiting(owner).any {
        (localId != null && it.question.id == localId) ||
            (text.isNotBlank() && it.question.content == text)
    }

    /** Put the live answer before any younger questions, including before the first delta. */
    fun placeAnswer(owner: Owner, id: String, rows: List<ChatMessage>): Int {
        val own = entries.indexOfFirst { it.owner == owner && it.answerId == id }
        val younger = entries.drop(own + 1).firstOrNull {
            it.owner == owner && !it.terminal && it.admitted
        } ?: return rows.size
        return rows.indexOfFirst { it.id == younger.question.id }.takeIf { it >= 0 } ?: rows.size
    }

    private fun remember(owner: Owner, run: String) {
        completed.add(owner to run)
        while (completed.size > 96) completed.remove(completed.first())
    }

    fun isClosed(owner: Owner, run: String?) = run != null && owner to run in completed

    // A reply to a pending question may have been consumed by the interrupted turn.
    // Keep independent queued work and allow a later answer to settle the same entry.
    fun interrupted(owner: Owner, run: String): List<ChatMessage> =
        waiting(owner).mapNotNull { entry ->
            if (entry.submittedDuring != run || entry.run == run) return@mapNotNull null
            entry.parentUnconfirmed = true
            if (entry.state != FollowUpState.Processing) return@mapNotNull null
            entry.state = FollowUpState.Checking
            if (entry.admitted && !entry.historyOnly) entry.row() else null
        }

    fun close(owner: Owner, run: String?, answer: ChatMessage?, success: Boolean) {
        if (run == null) return
        remember(owner, run)
        find(owner, run)?.let { entry ->
            entry.deferred = null
            entry.answer = answer
            entry.state = when {
                !success -> FollowUpState.Failed
                answer != null -> FollowUpState.Answered
                else -> FollowUpState.Checking
            }
        }
        while (entries.count { it.terminal } > 32) entries.remove(entries.first { it.terminal })
    }

    /** Receipts attest input custody. Only a matching assistant row attests completion. */
    fun reconcile(
        owner: Owner,
        payload: JsonObject?,
        rows: List<ChatMessage>,
        liveId: String?,
    ): List<ChatMessage> {
        val relevant = entries.filter { it.owner == owner && it.admitted }
        if (relevant.isEmpty()) return rows
        val receipts = (payload.arrayOrNull("inputReceipts").orEmpty() + payload.arrayOrNull("inputConsumptions").orEmpty())
            .filterIsInstance<JsonObject>().associateBy { it.string("runId") }
        val pending = payload.objectOrNull("pendingInputs").arrayOrNull("items").orEmpty()
            .filterIsInstance<JsonObject>().associateBy { it.string("runId") }
        val result = rows.toMutableList()
        val insertions = mutableListOf<Pair<Int, ChatMessage>>()
        val localRows = mutableListOf<ChatMessage>()
        val claimed = mutableSetOf<Int>()
        for (entry in relevant) {
            val receipt = receipts[entry.run] ?: receipts[entry.request]
            val item = pending[entry.run] ?: pending[entry.request]
            val consumed = receipt.string("consumedByEventId")
            if (consumed != null) entry.consumedId = consumed
            if (!entry.terminal) {
                entry.state = when {
                    receipt.boolean("cancelled") || item.string("state") in setOf("cancelled", "interrupted") ->
                        FollowUpState.Failed
                    consumed != null && entry.parentUnconfirmed && entry.answerId != liveId -> FollowUpState.Checking
                    consumed != null -> FollowUpState.Processing
                    receipt.string("state") == "pending" || item.string("state") == "queued" -> FollowUpState.Queued
                    else -> entry.state
                }
            }

            val userIndex = result.indices.firstOrNull { i ->
                val m = result[i]
                i !in claimed && m.role == Role.User &&
                    (entry.consumedId == null || m.gatewayMessageId == null || m.gatewayMessageId == entry.consumedId) &&
                    (m.id == entry.question.id || m.replyRunId == entry.run ||
                        (entry.consumedId != null && m.gatewayMessageId == entry.consumedId))
            } ?: rows.indices.filter { rows[it].role == Role.User && rows[it].content == entry.question.content }
                .getOrNull(entry.previousOccurrences)?.takeIf {
                    entry.consumedId == null && it !in claimed && item == null && receipt == null && rows[it].replyRunId == null
                }
            val answerIndex = result.indices.firstOrNull { i ->
                val m = result[i]
                m.role == Role.Assistant && (m.id == entry.answerId || m.replyRunId == entry.run ||
                    (entry.answer?.gatewayMessageId != null && m.gatewayMessageId == entry.answer?.gatewayMessageId))
            } ?: userIndex?.plus(1)?.takeIf { i ->
                val row = rows.getOrNull(i)
                row?.role == Role.Assistant && row.replyRunId == null && !row.truncated &&
                    (entry.answer?.let { it.content == row.content && it.images == row.images } == true ||
                        (item == null && (receipt == null || consumed != null) && entry.answer == null && !entry.terminal))
            }
            // The final event must still close a live stream and trigger speech, even if a
            // concurrent history read already contains its text.
            if (answerIndex != null && entry.answerId == liveId) {
                result[answerIndex] = result[answerIndex].copy(id = liveId)
            } else if (answerIndex != null && !result[answerIndex].truncated &&
                (result[answerIndex].content.isNotBlank() || result[answerIndex].images.isNotEmpty()) &&
                entry.state != FollowUpState.Failed
            ) {
                entry.state = FollowUpState.Answered
                entry.answer = result[answerIndex]
                remember(entry.owner, entry.run)
            }
            // The input can be committed while its answer is still unknown. When the page
            // has advanced, never append a second copy below a different conversation turn.
            // Positive queue or streaming evidence takes priority over an old receipt.
            val pendingNow = (item != null && item.string("state") !in setOf("cancelled", "interrupted")) ||
                (receipt.string("state") == "pending" && !receipt.boolean("cancelled"))
            val advanced = rows.withIndex().any { (i, row) ->
                i != userIndex && i != answerIndex && row.id != liveId && row.timestampKnown &&
                    row.timestamp > entry.question.timestamp && row.replyRunId != entry.run &&
                    (row.role == Role.User || userIndex == null)
            }
            entry.historyOnly = !pendingNow && liveId != entry.answerId && entry.deferred == null &&
                (entry.consumedId != null || entry.terminal) && advanced
            if (userIndex != null) {
                claimed.add(userIndex)
                val server = result[userIndex]
                result[userIndex] = server.copy(
                    id = entry.question.id,
                    followUp = entry.state.takeUnless { entry.historyOnly },
                    replyRunId = entry.run,
                    voice = entry.question.voice,
                )
            } else if (!entry.historyOnly) {
                if (answerIndex != null) insertions.add(answerIndex to entry.row())
                else localRows.add(entry.row())
            }
            // A late final can beat the next history page. Keep the actual answer even
            // when the original question has already scrolled out of the window.
            if (answerIndex == null) entry.answer?.let(localRows::add)
            if ((userIndex != null || entry.historyOnly) && entry.terminal && (answerIndex != null || entry.state == FollowUpState.Failed)) {
                entries.remove(entry)
            }
        }
        insertions.asReversed().sortedByDescending { it.first }.forEach { (index, row) -> result.add(index, row) }
        localRows.forEach { result.insertByTime(it) }
        while (entries.count { it.terminal } > 32) entries.remove(entries.first { it.terminal })
        return result.distinctBy { it.id }
    }
}

// Keep the gateway's order intact. Never infer a timestamp for an undated history entry.
internal fun MutableList<ChatMessage>.insertByTime(row: ChatMessage) {
    val index = indexOfFirst { it.timestampKnown && row.timestampKnown && it.timestamp > row.timestamp }
    if (index < 0) add(row) else add(index, row)
}
