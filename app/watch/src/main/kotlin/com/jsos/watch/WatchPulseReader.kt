package com.jsos.watch

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import com.jsos.core.protocol.LinkState
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.WatchPulseRequest
import com.jsos.core.protocol.WatchPulseResult
import com.jsos.transport.wear.WearLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal fun freshWatchPulse(bpm: Double, sampleMs: Long, startMs: Long, nowMs: Long): Int? =
    bpm.takeIf { it.isFinite() && it in 20.0..300.0 && sampleMs in startMs..nowMs && nowMs - sampleMs <= 10_000 }
        ?.roundToInt()

/** One foreground spot measurement. No passive sampling, history, or persistent health values. */
internal class WatchPulseReader(
    private val context: Context,
    private val scope: CoroutineScope,
    private val link: WearLink,
) {
    val permission: String get() = if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE"
        else Manifest.permission.BODY_SENSORS
    private val active = MutableStateFlow(false)
    val measuring = active.asStateFlow()
    private val sensors = context.getSystemService(SensorManager::class.java)
    private var noContact = false
    private var request: WatchPulseRequest? = null
    private var callback: SensorEventListener? = null
    private var timeout: Job? = null
    private var requestPermission: ((String) -> Unit)? = null
    private var permissionFor: WatchPulseRequest? = null
    private var lastSeq = Long.MIN_VALUE
    private var session = ""

    fun accept(seq: Long, body: WatchPulseRequest) {
        val peer = (link.state.value as? LinkState.Ready)?.peer ?: return
        if (peer.surface != "core" || !peer.watchPulse || !body.belongsTo(peer.session, link.localSession)) return
        if (session != peer.session) {
            discard()
            session = peer.session
            lastSeq = Long.MIN_VALUE
        }
        if (seq <= lastSeq) return
        lastSeq = seq
        if (body.stop) {
            if (request?.id == body.id) finish("cancelled")
            return
        }
        if (request?.id == body.id) return
        if (request != null) finish("cancelled")
        if (permissionFor != null && !allowed()) { reply(body, "permission"); return }
        request = body
        noContact = false
        active.value = true
        timeout = scope.launch { delay(42_000); if (request === body) finish(if (noContact) "not_worn" else "timeout") }
        if (requestPermission == null) reply(body, "open_watch") else beginOrAsk(body)
    }

    private fun allowed() = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun visible(prompt: ((String) -> Unit)?) {
        requestPermission = prompt
        val current = request ?: return
        if (prompt == null) {
            if (permissionFor !== current) finish("cancelled")
        } else beginOrAsk(current)
    }

    private fun beginOrAsk(current: WatchPulseRequest) {
        if (request !== current || callback != null || permissionFor != null) return
        if (allowed()) { begin(current); return }
        val ask = requestPermission ?: return
        permissionFor = current
        try { ask(permission) } catch (_: IllegalStateException) {
            permissionFor = null
            finish("permission")
        }
    }

    fun permissionResult(granted: Boolean) {
        val asked = permissionFor ?: return
        permissionFor = null
        if (request !== asked) return
        if (!granted || !allowed()) finish("permission")
        else if (requestPermission != null) begin(asked)
    }

    fun connection(state: LinkState) {
        val peer = (state as? LinkState.Ready)?.peer
        val current = request
        if (current != null && (peer == null || !current.belongsTo(peer.session, link.localSession))) discard()
    }

    private fun begin(current: WatchPulseRequest) {
        if (request !== current || callback != null) return
        if (!allowed()) { finish("permission"); return }
        val manager = sensors
        val heart = manager?.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        if (manager == null || heart == null) { finish("unavailable"); return }
        val start = SystemClock.elapsedRealtime()
        val sensor = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                if (request !== current || event.sensor.type != Sensor.TYPE_HEART_RATE || event.values.isEmpty()) return
                val at = event.timestamp / 1_000_000L
                val now = SystemClock.elapsedRealtime()
                if (at !in start..now || now - at > 10_000) return
                noContact = event.accuracy == SensorManager.SENSOR_STATUS_NO_CONTACT
                if (noContact || event.accuracy <= SensorManager.SENSOR_STATUS_UNRELIABLE) return
                val value = freshWatchPulse(event.values[0].toDouble(), at, start, now) ?: return
                finish("ok", value, System.currentTimeMillis() - (now - at))
            }
        }
        callback = sensor
        try {
            if (manager.registerListener(sensor, heart, SensorManager.SENSOR_DELAY_NORMAL, Handler(Looper.getMainLooper()))) {
                reply(current, "measuring")
            } else finish("unavailable")
        } catch (_: SecurityException) {
            finish("permission")
        } catch (_: RuntimeException) {
            finish("unavailable")
        }
    }

    private fun finish(status: String, bpm: Int? = null, at: Long = 0L) {
        val current = request ?: return
        discard()
        reply(current, status, bpm, at)
    }

    private fun discard() {
        request = null
        active.value = false
        timeout?.cancel()
        timeout = null
        val old = callback
        callback = null
        if (old != null) sensors?.unregisterListener(old)
    }

    private fun reply(r: WatchPulseRequest, status: String, bpm: Int? = null, at: Long = 0L) {
        val peer = (link.state.value as? LinkState.Ready)?.peer ?: return
        if (peer.surface == "core" && r.belongsTo(peer.session, link.localSession)) {
            val result = WatchPulseResult(r.id, r.owner, r.peer, status, bpm, at)
            link.send(WatchPulseResult.TYPE, ProtocolJson.codec.encodeToJsonElement(WatchPulseResult.serializer(), result))
        }
    }
}
