package com.jsos.phone.data

import com.jsos.core.hud.document.HudWeather
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HudWeatherTest {
    private val now = 1_700_000_000L
    private val cell = requireNotNull(WeatherCell.fromFix(50.03, -3.27, 0))

    @Test
    fun coordinatesAreRoundedBeforeUseAndNearbyFixesShareACell() {
        assertEquals(WeatherCell(500, -33), cell)
        assertEquals(cell, WeatherCell.fromFix(50.01, -3.31, 1))
        assertNull(WeatherCell.fromFix(50.01, -3.31, 301_000_000_000L))
        assertNull(WeatherCell.fromFix(50.01, -3.31, -1))
        assertNull(WeatherCell.fromFix(Double.NaN, -3.31, 0))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun reconnectDoesNotWaitForLocationOrReplayThePreviousCity() = runTest {
        val connected = MutableStateFlow(true)
        var fix = CompletableDeferred<WeatherCell?>()
        var requests = 0
        val shown = mutableListOf<HudWeather?>()
        val value = HudWeather(-5, 71, false)
        val readings = weatherForConnection(connected, { fix.await() }) { target ->
            requests++
            if (target == cell) WeatherReading(target, System.currentTimeMillis() / 1000, value) else null
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { readings.toList(shown) }
        runCurrent()
        assertEquals(listOf(null), shown)
        fix.complete(cell)
        runCurrent()
        assertEquals(value, shown.last())

        fun reconnect() {
            connected.value = false
            runCurrent()
            assertNull(shown.last())
            fix = CompletableDeferred()
            connected.value = true
            runCurrent()
            assertNull(shown.last())
        }
        reconnect()
        fix.complete(cell)
        runCurrent()
        assertTrue(requireNotNull(shown.last()).cachedObservedAt != null)
        assertEquals(value, shown.last()?.copy(cachedObservedAt = null))
        assertEquals(1, requests)
        reconnect()
        fix.complete(null)
        runCurrent()
        assertNull(shown.last())
        assertEquals(1, requests)
        reconnect()
        fix.complete(WeatherCell(200, 400))
        runCurrent()
        assertNull(shown.last())
        assertEquals(2, requests)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun retriesNoFixAndNetworkFailureThenReturnsToNormalRefresh() = runTest {
        var fixes = 0
        var requests = 0
        val shown = mutableListOf<HudWeather?>()
        val value = HudWeather(-5, 71, false)
        val readings = weatherForConnection(MutableStateFlow(true), { if (++fixes == 1) null else cell }) { target ->
            if (++requests == 1) null else WeatherReading(target, System.currentTimeMillis() / 1000, value)
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { readings.toList(shown) }
        runCurrent()
        assertEquals(1, fixes)
        assertEquals(0, requests)
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(2, fixes)
        assertEquals(1, requests)
        assertNull(shown.last())
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(value, shown.last())
        assertEquals(2, requests)
        advanceTimeBy(5 * 60_000)
        runCurrent()
        assertEquals(3, fixes)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun cachedWeatherShowsTheProviderAgeOnlyForTheConfirmedCell() = runTest {
        val observation = now - 20 * 60
        var seconds = now
        var location: WeatherCell? = cell
        var online = true
        val value = HudWeather(7, 3, true)
        val seen = mutableListOf<HudWeather?>()
        val readings = weatherForConnection(MutableStateFlow(true), { location }, { seconds }) { at ->
            if (online) WeatherReading(at, observation, value) else null
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { readings.toList(seen) }
        runCurrent()
        assertEquals(value, seen.last())

        online = false
        seconds += 15 * 60
        advanceTimeBy(600_000)
        runCurrent()
        assertEquals(value.copy(cachedObservedAt = observation), seen.last())

        seconds += 26 * 60
        advanceTimeBy(600_000)
        runCurrent()
        assertNull(seen.last())

        location = WeatherCell(555, 111)
        advanceTimeBy(30_000)
        runCurrent()
        assertNull(seen.last())
    }

    @Test
    fun reportsUseProviderTimeAndExpireEvenWhenTheNetworkFails() {
        val json = """{"current":{"time":1700000000,"temperature_2m":-4.8,"weather_code":71,"is_day":0}}"""
        val reading = requireNotNull(WeatherReading.parse(cell, json, now))
        assertEquals(HudWeather(-5, 71, false), reading.value)
        assertTrue(reading.isFresh(now + 1800))
        assertFalse(reading.isFresh(now + 1801))
        assertTrue(reading.isUsable(now + 3600))
        assertNull(WeatherReading.parse(cell, json, now + 3601))
        assertNull(WeatherReading.parse(cell, json.replace(":71", ":null"), now))
        assertNull(WeatherReading.parse(cell, json.replace(":-4.8", ":999"), now))
        assertNull(WeatherReading.parse(cell, json.replace(":0}", ":3}"), now))
    }
}
