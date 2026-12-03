package com.jsos.phone.data

import android.location.Location
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhoneSpeedTest {
    private fun fix() = Location("gps").apply {
        elapsedRealtimeNanos = 5_000_000_000
        accuracy = 8f
        speed = 10f
    }

    @Test fun usesNativeSpeedAndMonotonicAgeIncludingMeasuredZero() {
        val l = fix()
        val first = speedReading(l, 6_000, 1_000_000)
        assertEquals("36 km/h", first.reading.value)
        assertEquals(999_000L, first.reading.observedAtMs)
        assertEquals(5_000L, first.validForMs)
        l.speed = 0f
        assertEquals("0 km/h", speedReading(l, 6_000, 1_000_000).reading.value)
    }

    @Test fun noZeroOrLastValueIsInventedForMissingOldOrInaccurateFix() {
        val l = fix()
        assertNull(speedReading(l, 13_000, 1_000_000).reading.observedAtMs)
        l.speedAccuracyMetersPerSecond = 4f
        assertNull(speedReading(l, 6_000, 1_000_000).reading.observedAtMs)
        l.removeSpeed()
        assertNull(speedReading(l, 6_000, 1_000_000).reading.observedAtMs)
    }
}
