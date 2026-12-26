package com.jsos.phone.ui

import com.jsos.core.openclaw.presentedText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jsos.core.openclaw.AgentActivity
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.GatewayUrl
import com.jsos.core.openclaw.Role
import com.jsos.core.openclaw.SessionNames
import com.jsos.core.openclaw.TalkState
import com.jsos.core.openclaw.isRunning
import com.jsos.core.protocol.LinkState
import com.jsos.design.phone.components.MarkdownLite
import com.jsos.design.phone.screens.GlassesMode
import com.jsos.design.phone.screens.HomeUiState
import com.jsos.design.phone.screens.LatestMessage
import com.jsos.design.phone.screens.LiveStateRow
import com.jsos.design.phone.screens.SessionChipState
import com.jsos.design.phone.screens.ValueTone
import com.jsos.phone.core.CoreRuntime
import com.jsos.phone.core.AttachmentOwner
import com.jsos.phone.core.StagedPhoto
import com.jsos.phone.core.GatewaySettings
import com.jsos.phone.core.GlassesVoiceMode
import com.jsos.phone.tts.TtsSettings
import com.jsos.transport.rokid.HudLinkState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Home (Control Deck) on the live Core state. Values that later phases own are shown as off. */
class HomeViewModel(
    private val runtime: CoreRuntime,
    private val formatTime: (Long) -> String = ::clockTime,
) : ViewModel() {
    private val client = runtime.client

    val state: StateFlow<HomeUiState> =
        combine(
            client.linkSnapshots(runtime.displayedSessions).withoutHidden(runtime.hiddenSessions),
            client.feedSnapshots(),
            runtime.settings,
            combine(runtime.hudLink, runtime.stagedPhotos) { hud, photos -> hud to photos },
            combine(
                runtime.watchLink,
                runtime.tts.enabled,
                runtime.ttsSettings,
                runtime.talk.state,
                runtime.glassesVoiceMode,
                ::Extras,
            ),
            ::homeState,
        ).stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            homeState(
                client.linkNow(runtime.displayedSessions).withoutHidden(runtime.hiddenSessions.value),
                client.feedNow(),
                runtime.settings.value,
                runtime.hudLink.value to runtime.stagedPhotos.value,
                Extras(
                    runtime.watchLink.value,
                    runtime.tts.enabled.value,
                    runtime.ttsSettings.value,
                    runtime.talk.state.value,
                    runtime.glassesVoiceMode.value,
                ),
            ),
        )

    init {
        viewModelScope.launch {
            client.connectionState.collect { connection ->
                if (connection is ConnectionState.Connected) runCatching { client.refreshSessions() }
            }
        }
    }

    fun connect() = runtime.connect()

    fun disconnect() = runtime.disconnect()

    fun setGlassesMode(mode: GlassesMode) = runtime.setGlassesVoiceMode(mode.toCore())

    fun selectSession(chip: SessionChipState) = client.switchSession(chip.key)

    fun newSession() {
        viewModelScope.launch { runCatching { client.createSession() } }
    }

    private fun homeState(
        link: LinkSnapshot,
        feed: FeedSnapshot,
        settings: GatewaySettings,
        hudAndPhoto: Pair<HudLinkState, List<StagedPhoto>>,
        extras: Extras,
    ): HomeUiState {
        val watch = extras.watch
        val hud = hudAndPhoto.first
        val owner = link.gatewayFingerprint?.let { gateway -> link.sessionKey?.let { AttachmentOwner(gateway, it) } }

        val connected = link.connection as? ConnectionState.Connected
        val sessionName = sessionDisplayName(link.sessionKey, link.sessions)
        val listed =
            link.sessions.filter { SessionNames.shouldShowInPicker(it) }.map {
                SessionChipState(
                    name = it.name,
                    unread = link.unread[it.key] ?: 0,
                    selected = it.key == link.sessionKey,
                    key = it.key,
                )
            }
        val sessions =
            link.sessionKey
                ?.takeIf { key -> listed.none { it.key == key } }
                ?.let { key -> listOf(SessionChipState(name = sessionName, selected = true, key = key)) + listed }
                ?: listed
        val transport =
            if (GatewayUrl.isCleartext(
                    settings.toConfig(runtime.clientVersion).webSocketUrl,
                )
            ) {
                "ws"
            } else {
                "wss"
            }
        return HomeUiState(
            sessionName = sessionName,
            sessionOnline = connected != null,
            coreOnline = true,
            gatewayOnline = connected != null,
            hudOnline = hud is HudLinkState.Ready,
            liveState =
                listOf(
                    gatewayRow(link.connection, settings.isConfigured),
                    LiveStateRow(
                        "Protocol",
                        connected?.let { "${it.protocol} · $transport" } ?: "—",
                        if (connected != null) ValueTone.Accent else ValueTone.Muted,
                    ),
                    LiveStateRow("Model", feed.models.currentLabel),
                    LiveStateRow(
                        "Agent",
                        agentStatusLabel(feed.activity, feed.task),
                        if (feed.activity == AgentActivity.Ready &&
                            feed.task == null
                        ) {
                            ValueTone.Muted
                        } else {
                            ValueTone.Live
                        },
                    ),
                    if (extras.talk.isRunning) {
                        LiveStateRow("Voice", "Live Talk", ValueTone.Live)
                    } else {
                        LiveStateRow("Voice", "Ready", ValueTone.Muted)
                    },
                    if (extras.speak) {
                        LiveStateRow("TTS", "ON · ${extras.voice.summary}", ValueTone.Ok)
                    } else {
                        LiveStateRow("TTS", "OFF", ValueTone.Muted)
                    },
                    watchRow(watch),
                ),
            glassesMode = extras.mode.toUi(),
            glassesState = if (hud is HudLinkState.Ready) "ONLINE · ${hud.carrier.label}" else "OFFLINE",
            sessions = sessions,
            latest =
                feed.messages.lastOrNull()?.let {
                    LatestMessage(
                        sender = if (it.role == Role.Assistant) sessionName else "You",
                        time = formatTime(it.timestamp),
                        text = MarkdownLite.plainText(
                            it.presentedText(
                                runtime.displayText(com.jsos.phone.R.string.reply_picture_unavailable, "Image unavailable"),
                                streaming = feed.activity == AgentActivity.Writing,
                            ),
                        ).take(PREVIEW_CHARS),
                    )
                },
            pendingPhotos = hudAndPhoto.second.count { owner != null && it.owner == owner },
            gatewayConfigured = settings.isConfigured,
        )
    }

    /** The watch link in the Live State card; the watch app decides whether it is there. */
    private fun watchRow(link: LinkState): LiveStateRow =
        when (link) {
            is LinkState.Ready -> LiveStateRow("Watch", "Linked · ${link.peer.app}", ValueTone.Ok)
            is LinkState.Handshaking -> LiveStateRow("Watch", "Searching", ValueTone.Muted)
            is LinkState.Down -> LiveStateRow("Watch", "Away", ValueTone.Muted)
            is LinkState.Failed -> LiveStateRow("Watch", link.message, ValueTone.Warn)
            is LinkState.Connecting, LinkState.Idle -> LiveStateRow("Watch", "Not paired", ValueTone.Muted)
        }

    /** The rows below the gateway that change without the gateway. */
    private data class Extras(
        val watch: LinkState,
        val speak: Boolean,
        val voice: TtsSettings,
        val talk: TalkState,
        val mode: GlassesVoiceMode,
    )

    private companion object {
        const val PREVIEW_CHARS = 160
    }

    private fun gatewayRow(
        connection: ConnectionState,
        configured: Boolean,
    ): LiveStateRow =
        when (connection) {
            ConnectionState.Disconnected ->
                LiveStateRow("Gateway", if (configured) "Disconnected" else "Not configured", ValueTone.Muted)
            ConnectionState.Connecting -> LiveStateRow("Gateway", "Connecting…", ValueTone.Accent)
            ConnectionState.Authenticating -> LiveStateRow("Gateway", "Authenticating…", ValueTone.Accent)
            is ConnectionState.Connected -> LiveStateRow("Gateway", "Connected", ValueTone.Ok)
            is ConnectionState.PairingRequired -> LiveStateRow("Gateway", "Pairing required", ValueTone.Warn)
            is ConnectionState.Error -> LiveStateRow("Gateway", connection.message, ValueTone.Warn)
        }
}
