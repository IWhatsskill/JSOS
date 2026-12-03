package com.jsos.design.watch.screens

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.jsos.core.protocol.WatchMessage
import com.jsos.core.protocol.WatchSnapshot
import com.jsos.core.protocol.WatchWire
import com.jsos.design.watch.JsosWatchDarkColors

/** The phone palette's Absolutely world, with the same warm foreground and semantic online green. */
val WatchCoreColors = JsosWatchDarkColors.copy(
    background = Color(0xFF1C1C1A),
    surface = Color(0xFF232320),
    surfaceRaised = Color(0xFF292825),
    border = Color(0xFF47443C),
    text = Color(0xFFE4DFD4),
    muted = Color(0xFFBBB3A5),
    disabled = Color(0xFF968F84),
    accent = Color(0xFFD97757),
    accentSoft = Color(0xFF432D24),
    ok = Color(0xFF54D881),
    okSoft = Color(0xFF1E3428),
)

@Immutable
data class CompanionState(
    val linkLabel: String,
    val current: Boolean,
    val snapshot: WatchSnapshot? = null,
    val legacyMessages: List<WatchMessage> = emptyList(),
    val draft: String = "",
    val pending: Boolean = false,
    val previousSend: Boolean = false,
    val notice: String = "",
) {
    val messages: List<WatchMessage> get() = snapshot?.messages ?: legacyMessages
    fun can(kind: String): Boolean = current && !pending && !(previousSend && kind == WatchWire.SEND) && snapshot?.capabilities?.contains(kind) == true
}

enum class WatchPage(val title: String) {
    Deck("JSOS"), Chat("Gespräch"), Voice("Live Talk"), VoiceDetail("Sprachdetails"), Regie("Regie"), Tools("Werkzeuge"),
    Sessions("Sitzungen"), Channels("Kanäle"), Models("Modelle"), Output("Ausgabe"), Status("Verbindung"),
    Glasses("Brille"), Draft("Diktat"),
}
