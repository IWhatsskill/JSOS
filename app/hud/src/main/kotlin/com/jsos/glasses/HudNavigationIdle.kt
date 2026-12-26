package com.jsos.glasses

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the automatic sleep presentation independent of refreshed route documents. */
internal class HudNavigationIdle(
    private val scope: CoroutineScope,
    private val timeoutMs: () -> Long,
    private val present: (Boolean) -> Unit,
) {
    private var eligible = false
    private var sleeping = false
    private var timer: Job? = null

    fun setEligible(next: Boolean) {
        if (eligible == next) return
        eligible = next
        restart()
    }

    /** The first interaction wakes the rest of the HUD, without applying an action to it. */
    fun onInput(): Boolean {
        if (!eligible) return false
        val consumed = sleeping
        restart()
        return consumed
    }

    private fun restart() {
        timer?.cancel()
        timer = null
        setSleeping(false)
        if (eligible) {
            timer = scope.launch {
                delay(timeoutMs().coerceAtLeast(1L))
                setSleeping(true)
            }
        }
    }

    private fun setSleeping(next: Boolean) {
        if (sleeping == next) return
        sleeping = next
        present(next)
    }
}
