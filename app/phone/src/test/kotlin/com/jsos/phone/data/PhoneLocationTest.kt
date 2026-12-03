package com.jsos.phone.data

import android.location.Location
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhoneLocationTest {
    private val providers = listOf("fused", "network")

    @Test
    fun usesFreshNetworkCacheWhenFusedHasNoUsableCachedLocation() = runTest {
        val missingTime = Location("fused")
        val fresh = Location("network").apply { elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() }
        val fix = selectPhoneFix(providers, 300_000_000_000L,
            cached = { if (it == "fused") missingTime else fresh },
            request = { error("A fresh cached location was available") },
        )
        assertSame(fresh, fix)
    }

    @Test
    fun aMissingOrStaleFirstProviderFallsThroughToTheSecond() = runTest {
        val fresh = Location("network").apply { elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() }
        for (fused in listOf(null, Location("fused"))) {
            val tried = mutableListOf<String>()
            val fix = selectPhoneFix(providers, 300_000_000_000L, cached = { null }, request = {
                tried += it
                if (it == "fused") fused else fresh
            })
            assertEquals(providers, tried)
            assertSame(fresh, fix)
        }
    }
}
