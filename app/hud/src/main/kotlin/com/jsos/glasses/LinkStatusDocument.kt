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

/**
 * What the glasses show before Core's first document: the link state and a local EXIT action. Chip
 * labels stay one short word - the status strip wraps anything longer on the glasses (E1 proof).
 */
object LinkStatusDocument {
    fun build(
        state: LinkState,
        version: String,
    ): HudDocument {
        val (label, tone, hint) =
            when (state) {
                LinkState.Idle -> Triple("OFF", Tone.NEUTRAL, "Link not started")
                is LinkState.Connecting -> Triple("START", Tone.NEUTRAL, "Starting the CXR bridge")
                is LinkState.Handshaking -> Triple("SEARCH", Tone.WARN, "Waiting for JSOS Core on the phone")
                is LinkState.Ready -> Triple("READY", Tone.OK, "Core ${state.peer.app} connected")
                is LinkState.Down -> Triple("LOST", Tone.WARN, state.reason ?: "Phone link dropped")
                is LinkState.Failed -> Triple("FAILED", Tone.ERROR, state.message)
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
                                items = listOf(MenuItem("EXIT", "stop", MenuItem.ACTION_EXIT)),
                                selected = 0,
                                pages = listOf(1),
                            ),
                        ),
                ),
        )
    }
}
