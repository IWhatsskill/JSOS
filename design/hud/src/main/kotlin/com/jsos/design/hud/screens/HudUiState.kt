package com.jsos.design.hud.screens

import androidx.compose.ui.graphics.vector.ImageVector

/** The pulse slot in the HUD top strip: one word, plus a ring while a channel is open. */
enum class PulseState(
    val label: String,
    val ring: Boolean,
) {
    READY("READY", ring = false),
    THINK("THINK", ring = false),
    LIVE("LIVE", ring = true),
    LISTEN("LISTEN", ring = true),
    DONE("DONE", ring = false),
    ERROR("ERROR", ring = false),
    LOAD("LOAD", ring = false),
    WAKE("WAKE", ring = true),
    HEAR("HEAR", ring = true),
}

/** Older messages sit on a 24 % rail at 48 %; the wearer's own at 72 %; the streaming one at 100 %. */
enum class HudMessageKind { Older, Recent, Streaming }

data class HudMessageState(
    val label: String,
    val lines: List<String>,
    val kind: HudMessageKind,
    /** The wearer's own: on the right (2.x). */
    val own: Boolean = false,
)

data class HudMenuItem(
    val label: String,
    /** Null when a Core-authored menu names a glyph this build does not have: the label stands alone. */
    val icon: ImageVector?,
)

data class HudConversationState(
    val pulse: PulseState,
    val meta: String,
    val messages: List<HudMessageState>,
    val menu: List<HudMenuItem>,
    val selectedMenu: Int,
)

data class HudListRow(
    val primary: String,
    val secondary: String,
    val selected: Boolean = false,
    val muted: Boolean = false,
    val dashed: Boolean = false,
    /** `*` current or on, `!` unread, `+` new (2.x marks). */
    val mark: String = "",
)

data class HudSessionsState(
    val pulse: PulseState,
    val meta: String,
    val rows: List<HudListRow>,
    val hint: String,
)

enum class SendMode { Ask, Auto }

data class HudStagingState(
    val pulse: PulseState,
    val meta: String,
    val lastMessage: HudMessageState,
    val photos: Int,
    val transcript: String,
    val mode: SendMode,
    val menu: List<HudMenuItem>,
    val selectedMenu: Int,
)
