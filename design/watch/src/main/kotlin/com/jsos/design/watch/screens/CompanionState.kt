package com.jsos.design.watch.screens

import androidx.compose.runtime.Composable
import com.jsos.design.watch.R
import com.jsos.design.localization.uiString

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

enum class WatchPage(val titleRes: Int) {
    Deck(R.string.watch_deck), Chat(R.string.watch_chat), Voice(R.string.watch_live_talk), VoiceDetail(R.string.watch_voice_details),
    Regie(R.string.watch_controls), Tools(R.string.watch_tools), Sessions(R.string.watch_sessions), Channels(R.string.watch_channels),
    Models(R.string.watch_models), Output(R.string.watch_output), Status(R.string.watch_connection), Glasses(R.string.watch_glasses),
    Draft(R.string.watch_dictation), Language(R.string.watch_language);

    val title: String @Composable get() = uiString(titleRes)
}
