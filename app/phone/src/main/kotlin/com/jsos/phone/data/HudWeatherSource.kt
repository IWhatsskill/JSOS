package com.jsos.phone.data

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import com.jsos.core.hud.document.HudWeather
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

private val maxFixAgeNanos = TimeUnit.MINUTES.toNanos(5)

/** One decimal degree is sufficient for local weather. Only these rounded coordinates go on the wire. */
internal data class WeatherCell(val latitudeTenths: Int, val longitudeTenths: Int) {
    companion object {
        fun fromFix(latitude: Double, longitude: Double, ageNanos: Long): WeatherCell? {
            if (ageNanos !in 0..maxFixAgeNanos || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
            return WeatherCell((latitude * 10).roundToInt(), (longitude * 10).roundToInt())
        }
    }
}

internal data class WeatherReading(val cell: WeatherCell, val observedAt: Long, val value: HudWeather) {
    fun isFresh(now: Long) = observedAt in (now - 30 * 60)..(now + 5 * 60)
    fun isUsable(now: Long) = observedAt in (now - 60 * 60)..(now + 5 * 60)

    companion object {
        fun parse(cell: WeatherCell, body: String, now: Long): WeatherReading? {
            val root = Json.parseToJsonElement(body) as? JsonObject ?: return null
            val obj = root["current"] as? JsonObject ?: return null
            val time = (obj["time"] as? JsonPrimitive)?.longOrNull ?: return null
            val temperature = (obj["temperature_2m"] as? JsonPrimitive)?.doubleOrNull ?: return null
            val code = (obj["weather_code"] as? JsonPrimitive)?.intOrNull ?: return null
            val day = (obj["is_day"] as? JsonPrimitive)?.intOrNull ?: return null
            if (temperature !in -100.0..70.0 || code !in 0..99 || day !in 0..1) return null
            return WeatherReading(cell, time, HudWeather(temperature.roundToInt(), code, day == 1)).takeIf { it.isUsable(now) }
        }
    }
}

/** Weather is opt-in. The cache lasts only for this opt-in session and never stores a location on disk. */
internal class HudWeatherSource(private val context: Context) {
    private val prefs = context.getSharedPreferences("jsos_hud", Context.MODE_PRIVATE)
    private val selection = MutableStateFlow(prefs.getBoolean("weather", false) && hasApproximateLocation(context))
    val enabled = selection.asStateFlow()
    private val http by lazy { OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).build() }

    private var lastDiagnostic = ""

    @Synchronized private fun diagnostic(status: String) {
        if (lastDiagnostic != status) {
            lastDiagnostic = status
            Log.i("JsosCore", "HUD weather: $status")
        }
    }

    fun setEnabled(on: Boolean) {
        val allowed = on && hasApproximateLocation(context)
        prefs.edit { putBoolean("weather", allowed) }
        selection.value = allowed
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun whileConnected(connected: Flow<Boolean>): Flow<HudWeather?> = enabled.flatMapLatest { on ->
        if (!on) return@flatMapLatest flowOf(null)
        weatherForConnection(connected, ::locateCell, fetch = ::fetch).map { reading ->
            if (hasApproximateLocation(context)) reading else {
                setEnabled(false)
                null
            }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun locateCell(): WeatherCell? {
        val fix = currentCoordinates(context, maxCachedAgeNanos = maxFixAgeNanos)
        val cell = fix?.let { WeatherCell.fromFix(it.latitude, it.longitude, SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) }
        if (cell == null) diagnostic("no fresh location fix")
        return cell
    }

    private suspend fun fetch(cell: WeatherCell): WeatherReading? = suspendCancellableCoroutine { wait ->
        val url = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
            .addQueryParameter("latitude", (cell.latitudeTenths / 10.0).toString())
            .addQueryParameter("longitude", (cell.longitudeTenths / 10.0).toString())
            .addQueryParameter("current", "temperature_2m,weather_code,is_day")
            .addQueryParameter("timeformat", "unixtime")
            .build()
        val call = http.newCall(Request.Builder().url(url).build())
        wait.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (wait.isActive) diagnostic("network failure")
                wait.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                val reading = try {
                    response.use {
                        if (it.isSuccessful) WeatherReading.parse(cell, it.body.string(), System.currentTimeMillis() / 1000)
                        else null
                    }
                } catch (_: IOException) {
                    if (wait.isActive) diagnostic("network failure")
                    wait.resume(null)
                    return
                } catch (_: SerializationException) {
                    null
                }
                if (wait.isActive) diagnostic(when {
                    !response.isSuccessful -> "HTTP ${response.code}"
                    reading == null -> "stale or invalid provider data"
                    else -> "fresh provider data"
                })
                wait.resume(reading)
            }
        })
    }
}

/** Begin every connection with an empty slot: a slow location fix must never delay navigation. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun weatherForConnection(
    connected: Flow<Boolean>,
    locate: suspend () -> WeatherCell?,
    nowSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
    fetch: suspend (WeatherCell) -> WeatherReading?,
): Flow<HudWeather?> = flow {
    var cache: WeatherReading? = null
    emitAll(connected.distinctUntilChanged().transformLatest<Boolean, HudWeather?> { linked ->
        emit(null)
        if (!linked) return@transformLatest
        var retryMs = 30_000L
        while (true) {
            val cell = locate()
            val now = nowSeconds()
            if (cache != null && cache?.cell != cell) {
                cache = null
                emit(null)
            }
            val refreshed = if (cell != null && cache?.isFresh(now) != true) {
                cache?.takeIf { it.isUsable(now) }?.let { emit(it.value.copy(cachedObservedAt = it.observedAt)) }
                fetch(cell)?.takeIf { it.cell == cell }
            } else null
            if (refreshed != null) cache = refreshed
            val afterFetch = nowSeconds()
            val reading = cache?.takeIf { it.isUsable(afterFetch) }
            emit(reading?.let {
                if (refreshed != null && it.isFresh(afterFetch)) it.value
                else it.value.copy(cachedObservedAt = it.observedAt)
            })
            if (reading == null) {
                delay(retryMs)
                retryMs = (retryMs * 2).coerceAtMost(5 * 60_000L)
            } else {
                retryMs = 30_000L
                delay(10 * 60_000L)
            }
        }
    })
}
