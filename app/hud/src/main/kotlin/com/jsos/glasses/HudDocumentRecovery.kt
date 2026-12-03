package com.jsos.glasses

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Wait for the full document itself. A carrier accepting SYNC is not proof of delivery. */
internal class HudDocumentRecovery(
    private val scope: CoroutineScope,
    private val sync: () -> Unit,
) {
    private var peer: String? = null
    private var visible = false
    private var missingRevision = 0L
    private var retry: Job? = null
    var waiting = false
        private set

    fun onPeer(next: String?) {
        if (peer == next) return
        retry?.cancel()
        retry = null
        peer = next
        missingRevision = 0L
        waiting = next != null
        schedule()
    }

    fun setVisible(active: Boolean) {
        if (visible == active) return
        visible = active
        if (active) {
            requestWhole()
        } else {
            retry?.cancel()
            retry = null
        }
    }

    fun requestWhole(minRevision: Long = 0) {
        if (peer == null) return
        missingRevision = maxOf(missingRevision, minRevision)
        waiting = true
        schedule()
    }

    fun canAccept(owner: String, revision: Long): Boolean = owner == peer && revision >= missingRevision

    fun receivedWhole(owner: String) {
        if (owner != peer) return
        waiting = false
        missingRevision = 0L
        retry?.cancel()
        retry = null
    }

    private fun schedule() {
        if (!waiting || !visible || retry?.isActive == true) return
        retry = scope.launch {
            var waitMs = 1_000L
            while (waiting && visible) {
                sync()
                delay(waitMs)
                waitMs = (waitMs * 2).coerceAtMost(8_000L)
            }
        }
    }
}
