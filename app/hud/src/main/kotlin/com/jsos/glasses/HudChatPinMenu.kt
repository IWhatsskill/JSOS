package com.jsos.glasses

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.ListRow
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.isVoicePinnableChat
import com.jsos.core.protocol.HudChatPinCommand

import com.jsos.design.hud.render.offersChatPin

/** Only the local display copy gets the label for the glasses' current display pin. */
internal object HudChatPinMenu {
    private fun list(document: HudDocument): ListPanel? =
        ((document.root as? Panel)?.children?.singleOrNull() as? ListPanel)

    fun isSelected(document: HudDocument): Boolean =
        list(document)?.rows?.singleOrNull { it.selected }?.actionId == ListRow.ACTION_CHAT_PIN

    /** A tap on an older frame may still belong to the same updating chat, but never to a new prompt. */
    fun sameTapTarget(displayed: HudDocument, current: HudDocument): Boolean {
        if (displayed === current) return true
        if (displayed.windowKey.isEmpty() || displayed.windowKey != current.windowKey) return false
        return (displayed.offersChatPin() && current.offersChatPin()) ||
            (isSelected(displayed) && isSelected(current))
    }

    fun acceptsCommand(
        request: HudChatPinCommand,
        displayed: HudDocument?,
        current: HudDocument?,
        coreSession: String,
        hudSession: String,
    ): Boolean =
        displayed != null && current != null && displayed.isVoicePinnableChat() && current.isVoicePinnableChat() &&
            displayed.windowKey == current.windowKey && request.matches(coreSession, hudSession, displayed.view.windowId)

    fun label(document: HudDocument, pinned: Boolean): HudDocument {
        if (!pinned) return document
        val list = list(document) ?: return document
        if (list.rows.none { it.actionId == ListRow.ACTION_CHAT_PIN }) return document
        val rows = list.rows.map { if (it.actionId == ListRow.ACTION_CHAT_PIN) it.copy(primary = "Lösen") else it }
        return document.copy(root = (document.root as Panel).copy(children = listOf(list.copy(rows = rows))))
    }
}

/** Lives for this HUD visit, including Android's configuration-driven Activity replacements. */
internal class HudChatPinState : ViewModel() {
    var pinned by mutableStateOf(false)
}
