package com.jsos.design.phone.screens

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

data class ChatContextState(
    val modelWindow: Long? = null,
    val sessionWindow: Long? = null,
    val usedTokens: Long? = null,
    val fresh: Boolean? = null,
) {
    fun usedPercent(connected: Boolean): Int? {
        val window = sessionWindow?.takeIf { it > 0 } ?: return null
        val used = usedTokens?.takeIf { it in 0L..window } ?: return null
        if (!connected || fresh != true) return null
        return (used.toDouble() / window * 100).roundToInt()
    }
}

private val tokenNumberFormat = ThreadLocal.withInitial { NumberFormat.getIntegerInstance(Locale.GERMANY) }

fun formatTokenCount(value: Long): String = requireNotNull(tokenNumberFormat.get()).format(value)
