package com.jsos.core.openclaw

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Implementations must encrypt at rest. The journal only knows about unresolved questions. */
interface FollowUpStorage {
    fun read(bucket: String): ByteArray?
    /** Only a durable, encrypted store can isolate an unreadable snapshot safely. */
    fun quarantine(bucket: String): Boolean = false
    fun replace(bucket: String, data: ByteArray?)
}

@Serializable
internal data class StoredFollowUp(
    val session: String,
    val request: String,
    val run: String,
    val answerId: String,
    val localId: String,
    val text: String,
    val time: Long,
    val voice: Boolean,
    val previousOccurrences: Int,
    val consumedId: String?,
)

@Serializable
private data class Snapshot(val version: Int, val bucket: String, val questions: List<StoredFollowUp>)

/** Serialize immutable snapshots in submission order. Disk I/O never holds either client lock. */
internal class FollowUpJournal(
    private val store: FollowUpStorage,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit,
) {
    private var tail: Job? = null

    @Synchronized
    private fun <T> submit(task: () -> T): Deferred<T?> {
        val previous = tail
        return scope.async(Dispatchers.IO) {
            previous?.join()
            try {
                task()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                log("Follow-up storage unavailable")
                null
            }
        }.also { tail = it }
    }

    suspend fun load(bucket: String): List<StoredFollowUp>? = submit {
        try {
            val bytes = store.read(bucket) ?: return@submit emptyList()
            val snapshot = Json.decodeFromString<Snapshot>(bytes.decodeToString(throwOnInvalidSequence = true))
            require(snapshot.version == 1 && snapshot.bucket == bucket)
            val rows = snapshot.questions
            require(rows.size <= FollowUps.MAX_PENDING && rows.distinctBy { it.request }.size == rows.size)
            require(rows.all { it.session.isNotBlank() && it.request.isNotBlank() && it.run.isNotBlank() &&
                it.localId.isNotBlank() && it.answerId.isNotBlank() && it.previousOccurrences >= 0 })
            rows
        } catch (failure: Exception) {
            if (failure is CancellationException || !store.quarantine(bucket)) throw failure
            log("Follow-up journal isolated. Check history before repeating any previous question.")
            emptyList()
        }
    }.await()

    fun write(bucket: String, rows: List<StoredFollowUp>): Deferred<Boolean?> = submit {
        val data = if (rows.isEmpty()) null else Json.encodeToString(Snapshot(1, bucket, rows)).encodeToByteArray()
        store.replace(bucket, data)
        true
    }
}
