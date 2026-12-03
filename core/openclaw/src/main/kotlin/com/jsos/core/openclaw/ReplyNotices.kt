package com.jsos.core.openclaw

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.security.MessageDigest
import java.util.Base64

internal enum class ReplySource { CHAT, ROSTER }

/** Combines chat and roster notifications without double-waking or announcing a cancelled run. */
internal class ReplyNotices(private val clock: () -> Long, private val currentGeneration: () -> Long) {
    private data class CompletedReply(
        val key: String,
        val runId: String?,
        val messageId: String?,
        val fingerprint: String,
        val at: Long,
        val sources: Set<ReplySource>,
    )

    private val replyNoticeLock = Any()
    private val seenAssistantReplies = ArrayDeque<CompletedReply>()
    private val nonReplyRunIds = LinkedHashSet<String>()
    private val wakeRuns = LinkedHashSet<Pair<String, String>>()
    private val wakeEvents = MutableSharedFlow<String>(extraBufferCapacity = 64)
    private val completedEvents = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val wakes = wakeEvents.asSharedFlow()
    val completed = completedEvents.asSharedFlow()

    @Volatile var mainKey = OpenClawClient.MAIN_SESSION

    fun canonicalKey(key: String): String = if (key == OpenClawClient.MAIN_SESSION) mainKey else key

    fun clear() = synchronized(replyNoticeLock) {
        seenAssistantReplies.clear()
        wakeRuns.clear()
        nonReplyRunIds.clear()
    }

    fun hasWoken(key: String, runId: String): Boolean =
        synchronized(replyNoticeLock) { (canonicalKey(key) to runId) in wakeRuns }

    fun suppress(runId: String) {
        synchronized(replyNoticeLock) { rememberReplyId(nonReplyRunIds, runId) }
    }

    fun accept(
        generation: Long,
        key: String,
        runId: String?,
        messageId: String?,
        answer: String,
        source: ReplySource,
        streaming: Boolean,
    ) {
        if (streaming && (runId == null || "NO_REPLY".startsWith(answer) || "HEARTBEAT_OK".startsWith(answer))) return
        val reply = if (streaming) null else {
            val fingerprint = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(answer.encodeToByteArray()))
            CompletedReply(canonicalKey(key), runId, messageId, fingerprint, clock(), setOf(source))
        }
        synchronized(replyNoticeLock) {
            if (generation != currentGeneration() || (runId != null && runId in nonReplyRunIds)) return
            if (reply != null) {
                if (!rememberCompletedReply(reply, source)) return
                completedEvents.tryEmit(key)
            }
            if (runId == null || rememberReplyId(wakeRuns, (reply?.key ?: canonicalKey(key)) to runId)) {
                wakeEvents.tryEmit(key)
            }
        }
    }

    /** Caller holds [replyNoticeLock]. Keep explicit identities across same-gateway reconnects. */
    private fun rememberCompletedReply(
        reply: CompletedReply,
        source: ReplySource,
    ): Boolean {
        val exact = seenAssistantReplies.indexOfFirst { earlier ->
            earlier.key == reply.key &&
                ((reply.runId != null && earlier.runId == reply.runId) ||
                    (reply.messageId != null && earlier.messageId == reply.messageId))
        }
        // Older transcript rows can omit runId while chat ends omit messageId. Pair one short-lived
        // opposite-source copy. Same-text replies with distinct identities still get their own notice.
        val duplicate =
            if (exact >= 0) {
                exact
            } else {
                seenAssistantReplies.indexOfFirst { earlier ->
                    earlier.key == reply.key &&
                        source !in earlier.sources &&
                        earlier.fingerprint == reply.fingerprint &&
                        reply.at - earlier.at in 0L..REPLY_COPY_WINDOW_MS &&
                        (reply.runId == null || earlier.runId == null) &&
                        (reply.messageId == null || earlier.messageId == null)
                }
            }
        if (duplicate >= 0) {
            val earlier = seenAssistantReplies[duplicate]
            seenAssistantReplies[duplicate] =
                earlier.copy(
                    runId = earlier.runId ?: reply.runId,
                    messageId = earlier.messageId ?: reply.messageId,
                    sources = earlier.sources + source,
                )
            return false
        }
        seenAssistantReplies.addLast(reply)
        if (seenAssistantReplies.size > MAX_REPLY_NOTICE_IDS) seenAssistantReplies.removeFirst()
        return true
    }

    private fun <T> rememberReplyId(
        ids: LinkedHashSet<T>,
        value: T,
    ): Boolean {
        if (!ids.add(value)) return false
        if (ids.size > MAX_REPLY_NOTICE_IDS) ids.remove(ids.first())
        return true
    }

    private companion object {
        const val MAX_REPLY_NOTICE_IDS = 256
        const val REPLY_COPY_WINDOW_MS = 5_000L
    }
}
