package com.jsos.phone.voice

/**
 * The names and words a recogniser is told to expect: JSOS's own, the gateway's agents, what
 * the user typed in Settings (comma or line separated) and what extensions add. Kept short on
 * purpose - a long list makes models hear words that were not said.
 */
object Vocabulary {
    val BASE = listOf("JSOS", "OpenClaw")
    const val MAX_TERMS = 60
    const val MAX_TERM_CHARS = 40

    fun build(vararg sources: List<String>): List<String> {
        val seen = LinkedHashMap<String, String>()
        sources.asList().flatten().forEach { raw ->
            val term =
                raw
                    .trim()
                    .replace(Regex("[\\r\\n<>]+"), " ")
                    .replace(Regex("\\s+"), " ")
                    .take(MAX_TERM_CHARS)
            if (term.isNotEmpty()) seen.putIfAbsent(term.lowercase(), term)
        }
        return seen.values.take(MAX_TERMS)
    }

    /** the user's own words from the settings field. */
    fun parse(typed: String): List<String> = typed.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
}
