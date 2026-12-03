package com.jsos.watch

import org.junit.Assert.*
import org.junit.Test

class WatchPulseReaderTest {
    @Test fun requiresANewSampleFromTheCurrentMeasurement() {
        assertEquals(72, freshWatchPulse(72.4, 101, 100, 103))
        assertNull(freshWatchPulse(72.0, 99, 100, 103))
        assertNull(freshWatchPulse(72.0, 104, 100, 103))
        assertNull(freshWatchPulse(72.0, 101, 100, 10_102))
        assertNull(freshWatchPulse(Double.NaN, 101, 100, 103))
        assertNull(freshWatchPulse(0.0, 101, 100, 103))
    }
}
