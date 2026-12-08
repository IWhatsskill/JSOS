package com.jsos.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchReadAloudTest {
    @Test
    fun keepsWordsAndSurrogatePairsAcrossEngineLimits() {
        val text = "Kurze Zeile, 123456🟢ABC ein weiteres Wort"
        val parts = watchSpeechParts(text, 8)
        assertEquals(text, parts.joinToString(""))
        assertTrue(parts.all { it.length <= 8 && !it.last().isHighSurrogate() && !it.first().isLowSurrogate() })
        assertEquals(listOf("Hallo ", "Welt"), watchSpeechParts("Hallo Welt", 7))
        assertTrue(watchSpeechParts("", 6).isEmpty())
    }
}

