package com.jsos.core.openclaw

import kotlinx.serialization.json.JsonObject

/** Gateway-reported active-session values; the model catalogue's maximum is a separate field. */
data class SessionContextUsage(
    val contextTokens: Long? = null,
    val totalTokens: Long? = null,
    val totalTokensFresh: Boolean? = null,
) {
    companion object {
        internal fun fromRow(row: JsonObject): SessionContextUsage =
            SessionContextUsage(
                contextTokens = row.long("contextTokens")?.takeIf { it > 0 },
                totalTokens = row.long("totalTokens")?.takeIf { it >= 0 },
                totalTokensFresh = row.string("totalTokensFresh")?.toBooleanStrictOrNull(),
            )
    }
}
