package com.jsos.core.openclaw

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class SessionContextUsageTest {
    @Test
    fun parsesReportedUsageWithoutBorrowingOtherTokenCounters() {
        val row = buildJsonObject {
            put("contextTokens", 4096)
            put("totalTokens", 0)
            put("totalTokensFresh", false)
            put("inputTokens", 100)
        }
        assertEquals(SessionContextUsage(4096, 0, false), SessionContextUsage.fromRow(row))
        val partial = buildJsonObject { put("contextTokens", -1); put("outputTokens", 500) }
        assertEquals(SessionContextUsage(), SessionContextUsage.fromRow(partial))
    }

    @Test
    fun catalogUsesOnlyPositiveReportedModelWindow() {
        val data = buildJsonObject {
            putJsonArray("models") {
                add(buildJsonObject { put("provider", "local"); put("id", "a"); put("contextWindow", 40960); put("contextTokens", 2048); put("supportsFastMode", false); put("manualSelectionAllowed", false); put("effectiveFastMode", "automatic") })
                add(buildJsonObject { put("provider", "local"); put("id", "b"); put("contextWindow", 16384) })
                add(buildJsonObject { put("provider", "local"); put("id", "c"); put("contextWindow", 0) })
            }
        }
        val models = ModelCatalog.parse(data).options.associateBy { it.ref }
        val restricted = models.getValue("local/a")
        assertEquals(2048L, restricted.contextWindow)
        assertFalse(restricted.selectable)
        assertEquals(false, restricted.supportsFastMode)
        assertEquals("auto", restricted.effectiveFastMode)
        assertEquals(16384L, models.getValue("local/b").contextWindow)
        assertNull(models.getValue("local/b").supportsFastMode)
        assertNull(models.getValue("local/c").contextWindow)
    }
}
