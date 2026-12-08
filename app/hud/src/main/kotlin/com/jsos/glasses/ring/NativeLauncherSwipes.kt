package com.jsos.glasses.ring

/** One accepted physical swipe becomes one dispatch. Late callbacks belong to their original step. */
internal class NativeLauncherSwipes {
    class Step(val forward: Boolean)

    private val pending = ArrayDeque<Boolean>()
    private var inFlight: Step? = null
    val hasPending: Boolean get() = pending.isNotEmpty()

    fun enqueue(forward: Boolean) {
        pending.addLast(forward)
    }

    fun start(): Step? {
        if (inFlight != null) return null
        val forward = pending.removeFirstOrNull() ?: return null
        return Step(forward).also { inFlight = it }
    }

    fun finish(step: Step): Boolean {
        if (inFlight !== step) return false
        inFlight = null
        return true
    }

    fun clear() {
        pending.clear()
        inFlight = null
    }
}
