package com.jsos.glasses

import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudPrediction
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.MenuItem
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.protocol.Gesture

/** Only selecting the explicit menu action leaves the HUD; voice/back gestures keep their meaning. */
internal object HudExitMenu {
    fun activatedBy(
        gesture: Gesture,
        document: HudDocument,
    ): Boolean {
        if (gesture != Gesture.TAP) return false
        val root = document.root as? Panel ?: return false
        // Lists take precedence in the renderer; a staged input must not select an underlying menu.
        if (root.children.any { it is ListPanel || (it is StagedInput && it.selected >= 0) }) return false
        val menu = HudPrediction.menuOf(document) ?: return false
        return menu.items.getOrNull(menu.selected)?.actionId == MenuItem.ACTION_EXIT
    }
}
