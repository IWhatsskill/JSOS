package com.jsos.design.hud.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.jsos.design.hud.R
import com.jsos.design.hud.components.HudListPanel
import com.jsos.design.hud.components.HudMenuBar
import com.jsos.design.hud.components.HudMessage
import com.jsos.design.hud.components.HudScaffold
import com.jsos.design.hud.components.HudSendModeRow
import com.jsos.design.hud.components.HudStagingBox
import com.jsos.design.hud.components.HudTopStrip
import com.jsos.design.localization.uiString

/** Conversation view: top strip, messages (newest last, streaming outlined), menu at the bottom. */
@Composable
fun HudConversationScreen(
    state: HudConversationState,
    guide: Boolean = false,
) {
    HudScaffold(guide = guide) {
        HudTopStrip(pulse = state.pulse, meta = state.meta)
        state.messages.forEach { HudMessage(it) }
        Spacer(modifier = Modifier.weight(1f))
        HudMenuBar(items = state.menu, selectedIndex = state.selectedMenu)
    }
}

/** Session picker: a titled list panel with the selection frame and the gesture hint. */
@Composable
fun HudSessionsScreen(
    state: HudSessionsState,
    guide: Boolean = false,
) {
    HudScaffold(guide = guide) {
        HudTopStrip(pulse = state.pulse, meta = state.meta)
        HudListPanel(title = uiString(R.string.hud_render_sessions), rows = state.rows, hint = state.hint)
    }
}

/** Staged input: the last reply for context, then the staging box, send mode and menu page two. */
@Composable
fun HudStagingScreen(
    state: HudStagingState,
    guide: Boolean = false,
) {
    HudScaffold(guide = guide) {
        HudTopStrip(pulse = state.pulse, meta = state.meta)
        HudMessage(state.lastMessage)
        Spacer(modifier = Modifier.weight(1f))
        HudStagingBox(photos = state.photos, transcript = state.transcript)
        HudSendModeRow(mode = state.mode, hint = uiString(R.string.hud_render_send_hint))
        HudMenuBar(items = state.menu, selectedIndex = state.selectedMenu)
    }
}
