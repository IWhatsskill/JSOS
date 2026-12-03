package com.jsos.design.hud.sample

import com.jsos.core.hud.document.Emphasis
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.ListRow
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.StatusItem
import com.jsos.core.hud.document.StatusStrip
import com.jsos.core.hud.document.TextBlock
import com.jsos.core.hud.document.Tone
import com.jsos.design.hud.screens.HudConversationState
import com.jsos.design.hud.screens.HudListRow
import com.jsos.design.hud.screens.HudMenuItem
import com.jsos.design.hud.screens.HudMessageKind
import com.jsos.design.hud.screens.HudMessageState
import com.jsos.design.hud.screens.HudSessionsState
import com.jsos.design.hud.screens.HudStagingState
import com.jsos.design.hud.screens.PulseState
import com.jsos.design.hud.screens.SendMode
import com.jsos.design.icons.JsosIcons

/** Sample HUD states reproducing the step-B canvas; public demo labels only. */
object HudSamples {
    private val menuPageOne =
        listOf(
            HudMenuItem("CAM", JsosIcons.Camera),
            HudMenuItem("CODEX", JsosIcons.Code),
            HudMenuItem("MIC", JsosIcons.Mic),
            HudMenuItem("AR", JsosIcons.Hud),
        )

    private val menuPageTwo =
        listOf(
            HudMenuItem("JSOS", JsosIcons.Home),
            HudMenuItem("SESS", JsosIcons.List),
            HudMenuItem("SIZE", JsosIcons.Size),
            HudMenuItem("MORE", JsosIcons.More),
        )

    val conversation =
        HudConversationState(
            pulse = PulseState.READY,
            meta = "[OK] | REVIEW | 21:11 34%",
            messages =
                listOf(
                    HudMessageState("REVIEW", listOf("Session reset. Ready when you are."), HudMessageKind.Older),
                    HudMessageState("YOU", listOf("What is on my calendar tomorrow morning?"), HudMessageKind.Recent),
                    HudMessageState(
                        "REVIEW",
                        listOf(
                            "Two things tomorrow morning:",
                            "- 09:30 dentist",
                            "- 11:00 JSOS review call",
                            "The rest of the morning is free",
                        ),
                        HudMessageKind.Streaming,
                    ),
                ),
            menu = menuPageOne,
            selectedMenu = 2,
        )

    val sessions =
        HudSessionsState(
            pulse = PulseState.READY,
            meta = "[OK] | REVIEW | 21:12 34%",
            rows =
                listOf(
                    HudListRow("Review – Web", "main · 5 new", selected = true),
                    HudListRow("Review – Phone", "voice"),
                    HudListRow("Codex – Admin", "bridge"),
                    HudListRow("Research", "2 d ago"),
                    HudListRow("Scratch", "empty", muted = true),
                    HudListRow("New session", "", dashed = true),
                ),
            hint = "SWIPE SELECT · TAP OPEN · 2XTAP BACK",
        )

    val staging =
        HudStagingState(
            pulse = PulseState.LISTEN,
            meta = "[OK] | REVIEW | 21:13 33%",
            lastMessage =
                HudMessageState(
                    "REVIEW",
                    listOf("Two things tomorrow morning: 09:30 dentist, 11:00 JSOS review call."),
                    HudMessageKind.Older,
                ),
            photos = 1,
            transcript = "Is this the right cable for the glasses charger?",
            mode = SendMode.Ask,
            menu = menuPageTwo,
            selectedMenu = -1,
        )

    /** A Core-authored document exercising every node type and tone. */
    val document =
        HudDocument(
            revision = 7,
            root =
                Panel(
                    outlined = false,
                    children =
                        listOf(
                            StatusStrip(
                                listOf(
                                    StatusItem("READY", Tone.OK),
                                    StatusItem("LIVE", Tone.LIVE),
                                    StatusItem("HUD 34%", Tone.NEUTRAL),
                                    StatusItem("RETRY", Tone.WARN),
                                    StatusItem("GATEWAY", Tone.ERROR),
                                ),
                            ),
                            Panel(
                                children =
                                    listOf(
                                        TextBlock("Rendered from a HudDocument, revision 7.", Emphasis.STRONG),
                                        TextBlock(
                                            "Panels, text and status arrive from Core; the glasses only draw.",
                                            Emphasis.NORMAL,
                                        ),
                                        TextBlock("Muted line for metadata.", Emphasis.MUTED),
                                    ),
                            ),
                        ),
                ),
        )

    /** An agent asks to run a command (2.x EXEC APPROVAL); DENY chosen, as the card opens. */
    val approvalCard =
        HudDocument(
            revision = 21,
            root =
                Panel(
                    outlined = false,
                    children =
                        listOf(
                            ListPanel(
                                title = "EXEC APPROVAL",
                                rows = listOf(ListRow("ALLOW ONCE"), ListRow("DENY", selected = true)),
                                hint = "SWIPE select  TAP confirm  2xTAP deny",
                                lines =
                                    listOf(
                                        "AGENT review  HOST gateway",
                                        "\$ git push origin main",
                                        "CWD /work/demo",
                                        "! Pushes to the remote",
                                        "UNTIL 14:32",
                                    ),
                                alert = true,
                            ),
                        ),
                ),
        )

    /** An agent's question (2.x ASK_USER), the first of two; Green marked, Blue chosen. */
    val questionCard =
        HudDocument(
            revision = 22,
            root =
                Panel(
                    outlined = false,
                    children =
                        listOf(
                            ListPanel(
                                title = "COLOUR 1/2",
                                rows =
                                    listOf(
                                        ListRow("Green", mark = "*"),
                                        ListRow("Blue", "Like the sky", selected = true),
                                        ListRow("OTHER", "speak your own"),
                                    ),
                                hint = "SWIPE option  TAP mark  2xTAP next  HOLD cancel",
                                lines = listOf("Which colour should the HUD use?", "UNTIL 14:35"),
                                alert = true,
                            ),
                        ),
                ),
        )
}
