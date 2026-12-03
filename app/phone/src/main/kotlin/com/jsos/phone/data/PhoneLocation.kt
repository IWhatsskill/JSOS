package com.jsos.phone.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

internal fun hasApproximateLocation(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

internal suspend fun currentCoordinates(context: Context, maxCachedAgeNanos: Long? = null): Location? {
    if (!hasApproximateLocation(context)) return null
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    if (!LocationManagerCompat.isLocationEnabled(manager)) return null
    val providers = listOf("fused", LocationManager.NETWORK_PROVIDER)
        .filter { it in manager.allProviders && manager.isProviderEnabled(it) }
    return selectPhoneFix(
        providers, maxCachedAgeNanos,
        cached = { provider ->
            try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        },
        request = { provider ->
            withTimeoutOrNull(8_000L) {
                suspendCancellableCoroutine { continuation ->
                    val signal = CancellationSignal()
                    continuation.invokeOnCancellation { signal.cancel() }
                    try {
                        LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) { location ->
                            if (continuation.isActive) continuation.resume(location)
                        }
                    } catch (_: SecurityException) {
                        if (continuation.isActive) continuation.resume(null)
                    } catch (_: IllegalArgumentException) {
                        if (continuation.isActive) continuation.resume(null)
                    }
                }
            }
        },
    )
}

/** Only weather opts in to a recent cached fix. Explicit chat attachments still request a live fix. */
internal suspend fun selectPhoneFix(
    providers: List<String>,
    maxCachedAgeNanos: Long?,
    cached: (String) -> Location?,
    request: suspend (String) -> Location?,
): Location? {
    fun acceptable(fix: Location): Boolean = maxCachedAgeNanos == null ||
        (fix.elapsedRealtimeNanos > 0 && SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos in 0..maxCachedAgeNanos)
    if (maxCachedAgeNanos != null) {
        providers.mapNotNull(cached).filter(::acceptable).maxByOrNull { it.elapsedRealtimeNanos }?.let { return it }
    }
    for (provider in providers) request(provider)?.takeIf(::acceptable)?.let { return it }
    return null
}
