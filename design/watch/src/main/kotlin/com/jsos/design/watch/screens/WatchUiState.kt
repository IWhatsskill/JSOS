package com.jsos.design.watch.screens

/** Semantic tone of a Watch signal; mapped to palette roles by the components. */
enum class WatchTone { Ok, Live, Busy, Warn, Error, Off }

data class WatchChip(
    val label: String,
    val tone: WatchTone,
)

data class WatchHomeState(
    val session: String,
    val model: String,
    val status: String,
    val statusTone: WatchTone,
    val talkSelected: Boolean,
    val chips: List<WatchChip>,
)

data class WatchTalkState(
    val title: String,
    val stateLabel: String,
    val transcript: String,
)
