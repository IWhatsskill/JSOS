package com.jsos.phone.hud

import com.jsos.core.openclaw.SessionInfo
import com.jsos.core.openclaw.SessionNames
import com.jsos.extension.phone.ExtensionHudApp
import java.util.Locale

/** Apps may differ only by a space or a hyphen in dictation. Session names keep all separators. */
internal fun <T> matchingVoiceTargets(
    spoken: String, candidates: List<T>, compact: Boolean = false,
    names: (T) -> List<String?>,
): List<T> {
    fun normalized(text: String): String = text.trim().lowercase(Locale.ROOT).let { value ->
        if (compact) value.filterNot { it == ' ' || it == '-' } else value
    }
    val wanted = normalized(spoken)
    return if (wanted.isEmpty()) emptyList() else candidates.filter { candidate ->
        names(candidate).any { it != null && normalized(it) == wanted }
    }
}

internal fun ExtensionHudApp.voiceNames() = listOf(id, label, launcherLabel)

/** Resolve only already present sessions on the active connection, applying the picker's hide rule. */
internal fun matchingVoiceSessions(
    spoken: String, rooms: List<SessionInfo>, active: String?, hidden: Set<String>, displayedName: (SessionInfo) -> String,
): List<SessionInfo> {
    val selectable = rooms.filter { it.key !in hidden && (it.key == active || SessionNames.shouldShowInPicker(it)) }.distinctBy { it.key }
    // The picker also keeps an already open room while the roster is being refreshed.
    val roomsNow = if (active != null && active !in hidden && selectable.none { it.key == active })
        selectable + SessionInfo(active) else selectable
    return matchingVoiceTargets(spoken, roomsNow) { listOf(it.key, displayedName(it), it.name, it.displayName, it.label, it.derivedTitle) }
}
