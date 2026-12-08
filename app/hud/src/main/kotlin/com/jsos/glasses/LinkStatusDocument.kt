package com.jsos.glasses

import com.jsos.core.hud.document.Emphasis
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.MenuItem
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.StatusItem
import com.jsos.core.hud.document.StatusStrip
import com.jsos.core.hud.document.TextBlock
import com.jsos.core.hud.document.Tone
import com.jsos.core.protocol.LinkState
import com.jsos.design.localization.UiResources

/**
 * What the glasses show before Core's first document: the link state and a local EXIT action. Chip
 * labels stay one short word - the status strip wraps anything longer on the glasses (E1 proof).
 */
object LinkStatusDocument {
    fun build(
        state: LinkState,
        version: String,
        strings: UiResources? = null,
    ): HudDocument {
        fun text(id: Int, fallback: String, vararg args: Any): String = strings?.text(id, *args) ?: fallback

        val (label, tone, hint) =
            when (state) {
                LinkState.Idle -> Triple(
                    text(R.string.hud_local_state_off, "OFF"), Tone.NEUTRAL,
                    text(R.string.hud_local_link_idle, "Link not started"),
                )
                is LinkState.Connecting -> Triple(
                    text(R.string.hud_local_state_start, "START"), Tone.NEUTRAL,
                    text(R.string.hud_local_link_start, "Starting the CXR bridge"),
                )
                is LinkState.Handshaking -> Triple(
                    text(R.string.hud_local_state_search, "SEARCH"), Tone.WARN,
                    text(R.string.hud_local_link_search, "Waiting for JSOS Core on the phone"),
                )
                is LinkState.Ready -> Triple(
                    text(R.string.hud_local_state_ready, "READY"), Tone.OK,
                    text(R.string.hud_local_link_ready, "Core ${state.peer.app} connected", state.peer.app),
                )
                is LinkState.Down -> Triple(
                    text(R.string.hud_local_state_lost, "LOST"), Tone.WARN,
                    state.reason ?: text(R.string.hud_local_link_lost, "Phone link dropped"),
                )
                is LinkState.Failed -> Triple(
                    text(R.string.hud_local_state_failed, "FAILED"), Tone.ERROR, state.message,
                )
            }
        return HudDocument(
            revision = 0,
            root =
                Panel(
                    children =
                        listOf(
                            StatusStrip(listOf(StatusItem("JSOS HUD $version"), StatusItem("LINK $label", tone))),
                            TextBlock(hint, Emphasis.MUTED),
                            MenuBar(
                                items = listOf(MenuItem(text(R.string.hud_local_exit, "EXIT"), "stop", MenuItem.ACTION_EXIT)),
                                selected = 0,
                                pages = listOf(1),
                            ),
                        ),
                ),
        )
    }
}
