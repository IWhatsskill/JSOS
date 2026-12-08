package com.jsos.glasses

import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.StagedInput

/** Navigation identity at the first key. A transcript redraw does not start a new window. */
internal data class HudRingWindow(
    val coreSession: String?,
    val hudSession: String,
    val id: Long?,
    val surface: String?,
    val selection: Pair<Int, String>?,
)

internal fun HudDocument?.ringWindow(coreSession: String?, hudSession: String): HudRingWindow =
    HudRingWindow(
        coreSession = coreSession,
        hudSession = hudSession,
        id = this?.view?.windowId,
        surface = this?.windowKey,
        selection = this?.ringSelection(),
    )

private fun HudDocument.ringSelection(): Pair<Int, String>? {
    val children = (root as? Panel)?.children ?: return null
    val menu = children.filterIsInstance<MenuBar>().singleOrNull()
    if (menu != null) {
        return menu.items.getOrNull(menu.selected)?.let { menu.selected to it.actionId.ifBlank { it.label } }
    }
    val list = children.filterIsInstance<ListPanel>().singleOrNull()
    val row = list?.rows?.indexOfFirst { it.selected } ?: -1
    if (row >= 0) {
        val selected = list?.rows?.getOrNull(row) ?: return null
        return row to selected.actionId.ifBlank { selected.primary }
    }
    val draft = children.filterIsInstance<StagedInput>().singleOrNull() ?: return null
    return draft.selected.takeIf { it >= 0 }?.let { it to "draft:${draft.photos}" }
}
