package com.jsos.phone.data

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.jsos.phone.core.CoreService
import com.jsos.phone.core.PhoneMeasurementState
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.transformLatest

internal fun Context.hasPreciseLocation(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

internal fun phoneInForeground(): Boolean {
    val state = ActivityManager.RunningAppProcessInfo()
    ActivityManager.getMyMemoryState(state)
    return state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
}

private const val FIX_MS = 6_000L
internal data class SpeedUpdate(val reading: PhoneMeasurementState, val validForMs: Long = 0)
private fun speedStatus(message: String) = SpeedUpdate(PhoneMeasurementState("speed", "–", message))

internal fun speedReading(fix: Location, elapsedMs: Long, wallMs: Long): SpeedUpdate {
    val age = elapsedMs - fix.elapsedRealtimeNanos / 1_000_000L
    if (fix.elapsedRealtimeNanos <= 0 || age !in 0 until FIX_MS || !fix.hasSpeed() ||
        !fix.speed.isFinite() || fix.speed < 0f) return speedStatus("Pixel · Kein frischer GPS-Wert")
    if (fix.hasSpeedAccuracy() && (!fix.speedAccuracyMetersPerSecond.isFinite() ||
            fix.speedAccuracyMetersPerSecond !in 0f..2f)) return speedStatus("Pixel · GPS ungenau")
    if (!fix.hasSpeedAccuracy() && (!fix.hasAccuracy() || fix.accuracy !in 0f..40f)) return speedStatus("Pixel · GPS ungenau")
    val speed = (fix.speed * 3.6).roundToInt()
    return SpeedUpdate(PhoneMeasurementState("speed", "$speed km/h", "Pixel · GPS", wallMs - age), FIX_MS - age)
}

/** The GPS listener exists only while this HUD is subscribed. Never request coordinates for display or storage. */
@SuppressLint("MissingPermission")
@OptIn(ExperimentalCoroutinesApi::class)
internal fun speedUpdates(context: Context): Flow<PhoneMeasurementState> = callbackFlow {
    val manager = context.getSystemService(LocationManager::class.java)
    when {
        !context.hasPreciseLocation() -> { trySend(speedStatus("Genauen Standort in Core freigeben")); close(); return@callbackFlow }
        !phoneInForeground() && !CoreService.locationReady -> { trySend(speedStatus("JSOS auf Pixel öffnen")); close(); return@callbackFlow }
        manager == null || !manager.allProviders.contains(LocationManager.GPS_PROVIDER) ||
            !manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> {
            trySend(speedStatus("Pixel · GPS ausgeschaltet")); close(); return@callbackFlow
        }
    }
    val gps = checkNotNull(manager)
    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            trySend(speedReading(location, SystemClock.elapsedRealtime(), System.currentTimeMillis()))
        }
        override fun onProviderDisabled(provider: String) { trySend(speedStatus("Pixel · GPS ausgeschaltet")) }
        override fun onProviderEnabled(provider: String) { trySend(speedStatus("Pixel · GPS wird gesucht")) }
        @Deprecated("Legacy Android callback")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }
    trySend(speedStatus("Pixel · GPS wird gesucht"))
    try {
        gps.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, listener, Looper.getMainLooper())
    } catch (_: SecurityException) {
        trySend(speedStatus("Standortfreigabe prüfen")); close(); return@callbackFlow
    } catch (_: IllegalArgumentException) {
        trySend(speedStatus("Pixel · GPS nicht verfügbar")); close(); return@callbackFlow
    }
    awaitClose { gps.removeUpdates(listener) }
}.transformLatest { update ->
    emit(update.reading)
    if (update.validForMs > 0) {
        delay(update.validForMs)
        emit(speedStatus("Pixel · Kein frischer GPS-Wert").reading)
    }
}
