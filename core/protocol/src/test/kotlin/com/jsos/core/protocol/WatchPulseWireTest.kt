package com.jsos.core.protocol

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WatchPulseWireTest {
    @Test fun resultIsBoundToOneOwnerWatchAndRequest() {
        val r = WatchPulseRequest("one", "core", "watch")
        val response = WatchPulseResult("one", "core", "watch", "ok", 71, 1234)
        assertTrue(r.belongsTo("core", "watch"))
        assertFalse(r.belongsTo("core", "other"))
        assertFalse(r.copy(id = "").belongsTo("core", "watch"))
        assertTrue(response.matches(r))
        assertFalse(response.copy(id = "two").matches(r))
        assertFalse(response.copy(owner = "old").matches(r))
    }
}
