package com.jsos.phone.core

import com.jsos.core.openclaw.ChatEvent
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.extension.phone.ExtensionHudApp
import com.jsos.phone.tts.TtsPlayback
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.UUID

internal suspend fun askExtensionConversation(
    tts: TtsPlayback,
    app: ExtensionHudApp,
    words: String,
    stillCurrent: () -> Boolean,
): HudConversationResult {
    val before = app.view.value
    if (!stillCurrent() ||
        before.busy ||
        before.awaitingReply == true ||
        !app.onSend(words, emptyList())
    ) {
        return HudConversationResult.Failed
    }
    // Do not reopen the mic while a room participant or a slot is still responding.
    app.view.first { next ->
        !stillCurrent() ||
            (
                next.entries != before.entries &&
                    !next.busy &&
                    next.awaitingReply != true &&
                    next.entries.none { it.streaming } &&
                    next.entries.lastOrNull()?.own == false
            )
    }
    tts.speaking.first { !it }
    return HudConversationResult.Continue
}

internal suspend fun askDuringContinuousListening(
    client: OpenClawClient,
    tts: TtsPlayback,
    owner: AttachmentOwner,
    selection: String,
    words: String,
    stillCurrent: () -> Boolean,
): HudConversationResult =
    coroutineScope {
        if (!stillCurrent()) return@coroutineScope HudConversationResult.Failed
        val answerId = UUID.randomUUID().toString()
        val finished =
            async(start = CoroutineStart.UNDISPATCHED) {
                var hasReply = false
                client.chatEvents.first { event ->
                    if (event is ChatEvent.Message && event.message.id == answerId) hasReply = true
                    event is ChatEvent.StreamEnd && event.messageId == answerId
                }
                hasReply
            }
        val decided =
            async(start = CoroutineStart.UNDISPATCHED) {
                tts.processedReplies.first { it == answerId }
            }
        try {
            // A submitted turn can still finish after STOP. Only the next capture is cancelled.
            val sent =
                withContext(NonCancellable) {
                    client.sendMessage(
                        words,
                        expectedGateway = owner.gateway,
                        expectedSession = owner.session,
                        localMessageId = null,
                        expectedSelection = selection,
                        assistantMessageId = answerId,
                    )
                }
            if (!sent) return@coroutineScope HudConversationResult.Failed
            if (finished.await()) decided.await()
            tts.speaking.first { !it }
            HudConversationResult.Continue
        } finally {
            finished.cancel()
            decided.cancel()
        }
    }
