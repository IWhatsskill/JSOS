package com.jsos.phone.data

import android.content.Context
import android.content.pm.PackageManager
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.ReadRecordsRequestUsingFilters
import android.health.connect.ReadRecordsResponse
import android.health.connect.TimeInstantRangeFilter
import android.health.connect.datatypes.BloodPressureRecord
import android.os.Build
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.jsos.phone.core.PhoneMeasurementState
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.suspendCancellableCoroutine

internal const val READ_PRESSURE = "android.permission.health.READ_BLOOD_PRESSURE"
internal const val READ_HEALTH_BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"
internal fun Context.granted(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

internal fun healthAvailable(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && context.getSystemService(HealthConnectManager::class.java) != null

internal fun backgroundReadSupported(context: Context): Boolean = try {
    context.packageManager.getPermissionInfo(READ_HEALTH_BACKGROUND, 0) != null
} catch (_: PackageManager.NameNotFoundException) { false }

private fun status(reason: String) = PhoneMeasurementState("pressure", "–", reason)

internal suspend fun readLastPressure(context: Context): PhoneMeasurementState {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return status("JSOS-Blutdruck benötigt Android 14+")
    if (!healthAvailable(context)) return status("Health Connect nicht verfügbar")
    if (!context.granted(READ_PRESSURE)) return status("Blutdruck in Core freigeben")
    if (!phoneInForeground() && !context.granted(READ_HEALTH_BACKGROUND)) return status("Pixel öffnen oder Hintergrundzugriff erlauben")
    return readPressure(context)
}

@RequiresApi(34)
private suspend fun readPressure(context: Context): PhoneMeasurementState = suspendCancellableCoroutine { continuation ->
    val now = Instant.now()
    val timeRange = TimeInstantRangeFilter.Builder().setStartTime(now.minus(Duration.ofDays(30))).setEndTime(now).build()
    val query = ReadRecordsRequestUsingFilters.Builder(BloodPressureRecord::class.java)
        .setTimeRangeFilter(timeRange).setAscending(false).setPageSize(1).build()
    val callback = object : OutcomeReceiver<ReadRecordsResponse<BloodPressureRecord>, HealthConnectException> {
        override fun onResult(result: ReadRecordsResponse<BloodPressureRecord>) {
            if (!continuation.isActive) return
            val record = result.records.firstOrNull()
            if (record == null) { continuation.resume(status("Health Connect · Kein Wert in 30 Tagen")); return }
            val systolic = record.systolic.inMillimetersOfMercury
            val diastolic = record.diastolic.inMillimetersOfMercury
            if (!systolic.isFinite() || !diastolic.isFinite() || systolic <= 0 || diastolic <= 0 || record.time.isAfter(now)) {
                continuation.resume(status("Health Connect · Ungültiger Wert")); return
            }
            val pkg = record.metadata.dataOrigin.packageName
            val origin = try {
                context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
                    .filterNot(Char::isISOControl).trim().take(32)
            } catch (_: PackageManager.NameNotFoundException) { "" }
            continuation.resume(PhoneMeasurementState("pressure", "${systolic.roundToInt()}/${diastolic.roundToInt()} mmHg",
                if (origin.isBlank()) "Health Connect · Letzter Wert" else "Health Connect · $origin", record.time.toEpochMilli()))
        }
        override fun onError(error: HealthConnectException) {
            if (continuation.isActive) continuation.resume(status(if (error.errorCode == HealthConnectException.ERROR_SECURITY)
                "Health Connect · Freigabe prüfen" else "Health Connect · Abruf fehlgeschlagen"))
        }
    }
    try {
        context.getSystemService(HealthConnectManager::class.java)!!.readRecords(query, ContextCompat.getMainExecutor(context), callback)
    } catch (_: SecurityException) {
        if (continuation.isActive) continuation.resume(status("Health Connect · Freigabe prüfen"))
    }
}
