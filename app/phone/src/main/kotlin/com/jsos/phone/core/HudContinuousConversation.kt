package com.jsos.phone.core

import com.jsos.phone.voice.SpeechResult
import kotlinx.coroutines.delay

internal enum class HudConversationResult { Continue, Failed, TimedOut }

/** A turn is finished after the existing text reply and optional reading have both settled. */
internal suspend fun runHudContinuousConversation(
    stillCurrent: () -> Boolean,
    listen: suspend () -> SpeechResult?,
    ask: suspend (String) -> HudConversationResult,
    draft: (String) -> Unit,
    reportError: (String) -> Unit,
) {
    while (stillCurrent()) {
        val spoken = listen() ?: return
        if (!stillCurrent()) return
        when (spoken) {
            SpeechResult.Empty -> delay(250)
            is SpeechResult.Error -> {
                reportError(spoken.message)
                return
            }
            is SpeechResult.Text -> {
                val text = spoken.text.trim()
                if (text.isEmpty()) {
                    delay(250)
                    continue
                }
                if (spoken.requiresConfirmation) {
                    draft(text)
                    return
                }
                when (ask(text)) {
                    HudConversationResult.Continue -> Unit
                    HudConversationResult.Failed -> {
                        if (stillCurrent()) {
                            draft(text)
                            reportError("Versand fehlgeschlagen. Der Text bleibt im Entwurf.")
                        }
                        return
                    }
                    HudConversationResult.TimedOut -> {
                        if (stillCurrent()) reportError("Dauer-Zuhören beendet. Die Antwort hat zu lange gedauert.")
                        return
                    }
                }
            }
        }
    }
}
