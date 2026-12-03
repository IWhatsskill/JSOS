package com.jsos.glasses.ring

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Manual measurements only. Frame layout verified against Anezium/R08-Access-Bridge, revision 5bfb1af. */
internal enum class RingMetric(val key: String, val type: Int, val startArg: Int, val valid: IntRange) {
    PULSE("ring_pulse", 1, 0, 1..255),
    OXYGEN("spo2", 3, 0x25, 1..100),
}

/** A health request may reuse a live link or open one existing bond; it never enters the scan/pair path. */
internal fun <T> useBondedMeasurementConnection(
    alreadyOpen: Boolean, allowBondedStartup: Boolean, findBonded: () -> T?, connect: (T) -> Boolean,
): Boolean {
    if (alreadyOpen) return true
    if (!allowBondedStartup) return false
    return findBonded()?.let(connect) ?: false
}

internal data class RingReading(val status: String, val value: Int? = null, val measuredAtMillis: Long = 0)

/** Main-thread state machine for the existing R08 connection. The ring protocol has no request IDs. */
internal class R08Meter(
    private val scope: CoroutineScope,
    private val subscribe: (valid: () -> Boolean, done: (Boolean) -> Unit) -> Unit,
    private val write: (frame: ByteArray, valid: () -> Boolean, dispatched: () -> Unit, failed: () -> Unit) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val trace: (String) -> Unit = {},
) {
    private enum class Phase { PREPARING, SAMPLING, FINALIZING, DRAINING }

    private class Turn(val id: String, val metric: RingMetric, val report: (RingReading) -> Unit) {
        var phase = Phase.PREPARING
        var lastRaw = 0
        var stopAttempts = 0
        var stopDispatched = false
        var sawProgress = false
    }

    private var active: Turn? = null
    private var timer: Job? = null

    fun start(id: String, metric: RingMetric, report: (RingReading) -> Unit) {
        val prior = active
        if (prior != null) {
            if (prior.id != id) report(RingReading("busy"))
            return
        }
        val turn = Turn(id, metric, report)
        active = turn
        report(RingReading("progress"))
        after(turn, 8_000) { terminal(turn, RingReading("unavailable")) }
        subscribe({ active === turn && turn.phase == Phase.PREPARING }) { ready ->
            if (active !== turn || turn.phase != Phase.PREPARING) return@subscribe
            if (!ready) {
                terminal(turn, RingReading("unavailable"))
            } else {
                write(frame(START, metric, metric.startArg), { active === turn && turn.phase == Phase.PREPARING }, {
                    turn.phase = Phase.SAMPLING
                    trace("ring sensor sampling")
                    after(turn, 25_000) {
                        turn.phase = Phase.FINALIZING
                        trace("ring sensor finalizing")
                        stopFrame(turn)
                    }
                }, {
                    if (active === turn && turn.phase != Phase.DRAINING) terminal(turn, RingReading("error"))
                })
            }
        }
    }

    fun stop(id: String) {
        val turn = active?.takeIf { it.id == id } ?: return
        if (turn.phase == Phase.DRAINING) return
        if (turn.phase == Phase.PREPARING) {
            release()
            return
        }
        // Keep ownership until the stop reply arrives or its bounded drain expires.
        drain(turn)
    }

    fun disconnected() {
        val turn = active ?: return
        if (turn.phase == Phase.DRAINING) release() else terminal(turn, RingReading("unavailable"))
    }

    fun received(bytes: ByteArray) {
        val turn = active ?: return
        if (bytes.size != 16 || bytes[15] != bytes.take(15).sumOf { it.toInt() }.toByte()) return
        if (bytes[1].toInt() != turn.metric.type) return
        val op = bytes[0].toInt() and 0xff
        val kind = op and 0x7f
        if (turn.phase == Phase.DRAINING && turn.stopDispatched && kind == STOP) {
            release()
            return
        }
        val ending = turn.phase == Phase.FINALIZING && turn.stopDispatched && kind == STOP
        if (!ending && !(turn.phase == Phase.SAMPLING && kind == START)) return
        val error = bytes[if (ending) 3 else 2].toInt() and 0xff
        val raw = bytes[if (ending) 2 else 3].toInt() and 0xff
        val result = when {
            error == 1 -> RingReading("not_worn")
            error != 0 || op != kind -> RingReading("error")
            raw in turn.metric.valid -> RingReading("ok", raw, clock())
            ending -> RingReading("timeout")
            else -> {
                if (!turn.sawProgress) {
                    trace("ring sensor progress frame")
                    turn.sawProgress = true
                }
                turn.lastRaw = raw
                return
            }
        }
        if (ending) {
            trace(if (result.value != null) "ring sensor valid final response" else "ring sensor unusable final response")
            terminal(turn, result)
        } else {
            turn.lastRaw = raw
            drain(turn)
            turn.report(result)
        }
    }

    private fun drain(turn: Turn) {
        timer?.cancel()
        turn.phase = Phase.DRAINING
        turn.stopAttempts = 0
        stopFrame(turn)
    }

    private fun stopFrame(turn: Turn) {
        val phase = turn.phase
        ++turn.stopAttempts
        turn.stopDispatched = false
        // A missing GATT callback must not leave the measurement slot occupied indefinitely.
        after(turn, 4_000) { finishStopWait(turn) }
        write(frame(STOP, turn.metric, turn.lastRaw), { active === turn && turn.phase == phase }, {
            turn.stopDispatched = true
            after(turn, 3_000) { finishStopWait(turn) }
        }, { if (active === turn && turn.phase == phase) finishStopWait(turn) })
    }

    private fun finishStopWait(turn: Turn) {
        if (turn.phase == Phase.DRAINING) {
            release()
        } else if (turn.stopAttempts < 2) {
            trace("ring sensor retry final request")
            after(turn, 250) { stopFrame(turn) }
        } else {
            trace("ring sensor no final response")
            terminal(turn, RingReading("timeout"))
        }
    }

    private fun terminal(turn: Turn, reading: RingReading) {
        if (active !== turn) return
        release()
        turn.report(reading)
    }

    private fun release() {
        timer?.cancel()
        timer = null
        active = null
    }

    private fun after(turn: Turn, millis: Long, action: () -> Unit) {
        timer?.cancel()
        timer = scope.launch {
            delay(millis)
            if (active === turn) action()
        }
    }

    private fun frame(op: Int, metric: RingMetric, arg: Int): ByteArray = ByteArray(16).apply {
        this[0] = op.toByte()
        this[1] = metric.type.toByte()
        this[2] = arg.toByte()
        this[15] = (op + metric.type + arg).toByte()
    }

    private companion object {
        const val START = 0x69
        const val STOP = 0x6a
    }
}
