package com.jsos.phone.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import com.jsos.phone.voice.SpeechResult
import kotlinx.coroutines.delay

internal enum class HudConversationResult { Continue, Failed, TimedOut }
internal enum class ListeningGate { OPEN, CARD, LINK, CHANGED }
internal enum class ListeningEnd { STOP, CLOSED, CHANGED, LINK, MIC, DRAFT, FAILED, OTHER_AUDIO }

internal fun listeningGate(same: Boolean, linked: Boolean, prompt: Boolean): ListeningGate = when {
    !same -> ListeningGate.CHANGED
    !linked -> ListeningGate.LINK
    prompt -> ListeningGate.CARD
    else -> ListeningGate.OPEN
}

/** Cancel just the old capture while waiting. This never repeats a submitted turn. */
internal suspend fun guardListening(
    gates: Flow<ListeningGate>,
    end: (ListeningEnd) -> Unit,
    run: suspend () -> Unit,
) {
    gates.distinctUntilChanged().collectLatest { gate ->
        when (gate) {
            ListeningGate.OPEN -> run()
            ListeningGate.CARD -> Unit
            ListeningGate.LINK -> {
                delay(30_000L)
                end(ListeningEnd.LINK)
            }
            ListeningGate.CHANGED -> end(ListeningEnd.CHANGED)
        }
    }
}

/** A turn is finished after the existing text reply and optional reading have both settled. */
internal suspend fun runHudContinuousConversation(
    stillCurrent: () -> Boolean,
    listen: suspend () -> SpeechResult?,
    ask: suspend (String) -> HudConversationResult,
    draft: (String) -> Unit,
    reportError: (String) -> Unit,
    control: (String) -> Boolean = { false },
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
                if (control(text)) continue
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
