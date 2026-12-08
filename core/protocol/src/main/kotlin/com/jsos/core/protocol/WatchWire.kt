package com.jsos.core.protocol

import kotlinx.serialization.Serializable

/** Wear-only, bidirectional contract. A command refers to the precise conversation visible when it began. */
object WatchWire {
    const val STATE = "watch.state"
    const val ACTION = "watch.action"
    const val RESULT = "watch.result"
    const val CHANNEL_OPEN = "channel.open"
    const val CHANNEL_CLOSE = "channel.close"
    const val CHANNEL_STOP = "channel.stop"
    const val SEND = "chat.send"
    const val SESSION = "session.select"
    const val MODEL = "model.select"
    const val OUTPUT = "tts.output"
    const val UI_LANGUAGE = "ui.language"
    const val LIVE_START = "live.start"
    const val LIVE_STOP = "live.stop"
    const val HUD_DARK = "hud.dark"
    const val HUD_WAKE = "hud.wake"
}

@Serializable
data class WatchOption(val id: String, val label: String, val group: String = "", val channel: String = "")

@Serializable
data class WatchMessage(val role: String, val text: String, val id: String = "")

@Serializable
data class WatchSnapshot(
    val context: String,
    val sessionName: String = "",
    val agentName: String = "",
    val modelName: String = "",
    val connected: Boolean = false,
    val busy: Boolean = false,
    val currentChannel: String = "core",
    val channels: List<WatchOption> = emptyList(),
    val moreSessions: Boolean = false,
    val moreModels: Boolean = false,
    val moreChannels: Boolean = false,
    val currentSession: String = "",
    val currentModel: String = "",
    val sessions: List<WatchOption> = emptyList(),
    val models: List<WatchOption> = emptyList(),
    val messages: List<WatchMessage> = emptyList(),
    val capabilities: Set<String> = emptySet(),
    val talkState: String = "idle",
    val hudDark: Boolean = false,
    val hudConnected: Boolean = false,
    val hudDarkKnown: Boolean = false,
    val output: String = "",
    val selectedOutput: String = "",
    val outputs: List<WatchOption> = emptyList(),
    val transcript: String = "",
    val uiLanguage: String? = null,
    val resolvedUiLanguage: String? = null,
)

@Serializable
data class WatchAction(val id: String, val context: String, val kind: String, val value: String = "")

@Serializable
data class WatchResult(val id: String, val ok: Boolean, val message: String, val messageCode: String = "")
