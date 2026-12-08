package com.jsos.glasses

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.ListRow
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.isVoicePinnableChat
import com.jsos.core.protocol.HudChatPinCommand

import com.jsos.design.hud.render.offersChatPin

/** Only the local display copy gets the label for the glasses' current display pin. */
internal object HudChatPinMenu {
    private fun list(document: HudDocument): ListPanel? =
        ((document.root as? Panel)?.children?.singleOrNull() as? ListPanel)

    fun isSelected(document: HudDocument): Boolean {
        if (list(document)?.rows?.singleOrNull { it.selected }?.actionId == ListRow.ACTION_CHAT_PIN) return true
        val menu = (document.root as? Panel)?.children?.filterIsInstance<MenuBar>()
            ?.singleOrNull()?.takeUnless { it.launcher } ?: return false
        return menu.items.getOrNull(menu.selected)?.actionId == ListRow.ACTION_CHAT_PIN
    }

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

    fun label(document: HudDocument, pinned: Boolean, unpinLabel: String = "Lösen"): HudDocument {
        if (!pinned) return document
        val panel = document.root as? Panel ?: return document
        fun labelMenu(menu: MenuBar) = menu.copy(items = menu.items.map {
            if (it.actionId == ListRow.ACTION_CHAT_PIN) it.copy(label = unpinLabel) else it
        })
        val children = panel.children.map { node ->
            when (node) {
                is ListPanel -> node.copy(rows = node.rows.map {
                    if (it.actionId == ListRow.ACTION_CHAT_PIN) it.copy(primary = unpinLabel) else it
                })
                is MenuBar -> labelMenu(node)
                else -> node
            }
        }
        // The template also feeds the local prediction of the compact rail.
        val tools = document.view.chatTools?.let(::labelMenu)
        if (children == panel.children && tools == document.view.chatTools) return document
        return document.copy(root = panel.copy(children = children), view = document.view.copy(chatTools = tools))
    }
}

/** Lives for this HUD visit, including Android's configuration-driven Activity replacements. */
internal class HudChatPinState : ViewModel() {
    var pinned by mutableStateOf(false)
}
