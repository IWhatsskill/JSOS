package com.jsos.phone.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VocabularyTest {
    @Test
    fun `the words come once, in order, cleaned and capped`() {
        val words =
            Vocabulary.build(
                Vocabulary.BASE,
                listOf("ASSIST", "Review"),
                Vocabulary.parse("assist, Mama;\n  Tante Erna  ,"),
                listOf("Bad<Word>\nX"),
            )
        assertEquals(listOf("JSOS", "OpenClaw", "ASSIST", "Review", "Mama", "Tante Erna", "Bad Word X"), words)
        assertEquals(Vocabulary.MAX_TERMS, Vocabulary.build((1..100).map { "w$it" }).size)
    }
}
