package com.jsos.design.watch.sample

import com.jsos.design.watch.screens.WatchChip
import com.jsos.design.watch.screens.WatchHomeState
import com.jsos.design.watch.screens.WatchTalkState
import com.jsos.design.watch.screens.WatchTone

/** Sample Watch states reproducing the step-B canvas; public demo labels only. */
object WatchSamples {
    val home =
        WatchHomeState(
            session = "Review",
            model = "GPT 5.5",
            status = "READY",
            statusTone = WatchTone.Ok,
            talkSelected = true,
            chips = listOf(WatchChip("Gateway", WatchTone.Ok), WatchChip("HUD off", WatchTone.Warn)),
        )

    val talk =
        WatchTalkState(
            title = "Live Talk",
            stateLabel = "LISTENING",
            transcript = "What is on my calendar tomorrow morning…",
        )
}
