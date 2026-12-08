package com.jsos.phone.core

import com.jsos.design.localization.UiLanguages

import com.jsos.extension.phone.ExtensionWatchChannel
import java.util.UUID
import com.jsos.core.openclaw.AgentActivity
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.Role
import com.jsos.core.openclaw.SessionInfo
import com.jsos.core.openclaw.SessionNames
import com.jsos.core.openclaw.TalkState
import com.jsos.core.openclaw.isRunning
import com.jsos.core.protocol.LinkState
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.WatchAction
import com.jsos.core.protocol.WatchMessage
import com.jsos.core.protocol.WatchOption
import com.jsos.core.protocol.WatchResult
import com.jsos.core.protocol.WatchSnapshot
import com.jsos.core.protocol.WatchWire
import com.jsos.phone.tts.TtsOutput
import com.jsos.transport.rokid.HudLinkState
import com.jsos.transport.wear.WearLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Phone-side owner of confirmed watch state. Commands are handled on the link's single main dispatcher. */
internal class WatchCompanion(
    private val watch: WearLink,
    private val client: OpenClawClient,
    private val displayed: StateFlow<List<SessionInfo>>,
    private val channels: StateFlow<List<ExtensionWatchChannel>>,
    private val hiddenSessions: StateFlow<Set<String>>,
    private val hiddenModels: StateFlow<Set<String>>,
    private val talk: StateFlow<TalkState>,
    private val spoken: StateFlow<Pair<String, String>?>,
    private val liveOutput: StateFlow<String>,
    private val ttsOutput: StateFlow<TtsOutput>,
    private val hud: StateFlow<HudLinkState>,
    private val hudReported: StateFlow<Pair<String, Boolean>?>,
    private val darkVoice: StateFlow<Boolean>,
    private val setOutput: (TtsOutput) -> Unit,
    private val setLive: (Boolean) -> Boolean,
    private val setDark: (Boolean) -> Boolean,
    private val scope: CoroutineScope,
    private val uiLanguage: StateFlow<String>? = null,
    private val setUiLanguage: (String) -> Unit = {},
    private val resolvedUiLanguage: StateFlow<String>? = null,
) {
    private val codec get() = ProtocolJson.codec

    private fun peer() = (watch.state.value as? LinkState.Ready)?.peer?.takeIf { it.surface == "watch" && it.watchControls }

    private val selectedChannel = MutableStateFlow("core")
    private var routeRevision = 0L
    private data class Binding(val local: String, val remote: String, val route: Long, val source: String?)
    private var binding: Binding? = null
    private var token: String? = null

    private fun channel() = channels.value.singleOrNull { it.id == selectedChannel.value }

    private fun context(): String? {
        val remote = peer()?.session?.takeIf { it.isNotBlank() } ?: return null
        val source = if (selectedChannel.value == "core") client.selectionStamp else channel()?.state?.value?.context
        val now = Binding(watch.localSession, remote, routeRevision, source)
        if (binding != now) {
            binding = now
            token = UUID.randomUUID().toString()
        }
        return token
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        val channelChanges = combine(channels, selectedChannel) { available, id -> available.singleOrNull { it.id == id } }
            .flatMapLatest { adapter -> adapter?.state?.map { Unit } ?: flowOf(Unit) }
        val sources = listOf(watch.state, client.connectionState, client.currentSessionKey, client.messages, displayed,
            client.modelOptions, client.agentCatalog, client.agentActivity, hiddenSessions, hiddenModels, talk, spoken, liveOutput,
            ttsOutput, hud, hudReported, darkVoice, selectedChannel, channels, channelChanges, uiLanguage ?: flowOf(""), resolvedUiLanguage ?: flowOf(""))
        scope.launch {
            combine(sources.map { source -> source.map { Unit } }) { Unit }.conflate().map { snapshot() }
                .distinctUntilChanged().collect { state ->
                    if (state == null) return@collect
                    publish(state)
                    delay(180) // Bound update rate while text streams.
                }
        }
        scope.launch {
            // Ordered processing also serializes repeated toggles/dictations during reconnection.
            val results = LinkedHashMap<Pair<String, String>, WatchResult>()
            watch.incoming.collect { envelope ->
                if (envelope.type != WatchWire.ACTION || peer() == null) return@collect
                val action = runCatching { codec.decodeFromJsonElement(WatchAction.serializer(), envelope.body) }.getOrNull()
                    ?: return@collect
                if (action.id.isBlank() || action.id.length > 80 || action.context.length > 128) return@collect
                val origin = peer()?.session ?: return@collect
                val key = action.context to action.id
                val result = results[key] ?: try {
                    execute(action)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    WatchResult(action.id, false, "Core konnte den Auftrag nicht bestätigen.", "core_failed")
                }
                results[key] = result
                if (results.size > 64) results.remove(results.keys.first())
                if (peer()?.session == origin) watch.send(WatchWire.RESULT, codec.encodeToJsonElement(WatchResult.serializer(), result))
            }
        }
    }

    private suspend fun publish(first: WatchSnapshot) {
        val owner = watch.state.value as? LinkState.Ready ?: return
        var state = first
        for (attempt in 0..3) {
            if (watch.state.value !== owner) return
            if (watch.send(WatchWire.STATE, codec.encodeToJsonElement(WatchSnapshot.serializer(), state))) return
            if (attempt == 3) return
            val changed = withTimeoutOrNull(150L shl attempt) { watch.state.first { it !== owner } }
            if (changed != null || watch.state.value !== owner) return
            state = snapshot() ?: return
        }
    }

    private fun snapshot(): WatchSnapshot? {
        val identity = context() ?: return null
        val isCore = selectedChannel.value == "core"
        val adapter = channel()
        val bridge = adapter?.state?.value
        val connected = if (isCore) client.connectionState.value is ConnectionState.Connected else bridge?.connected == true
        val key = client.currentSessionKey.value.orEmpty()
        val sessions = if (connected && isCore) displayed.value.filter { it.key !in hiddenSessions.value && SessionNames.shouldShowInPicker(it) } else emptyList()
        val current = sessions.firstOrNull { it.key == key }
        val catalog = client.modelOptions.value
        val models = if (connected && isCore) catalog.options.filter { it.selectable && it.ref.trim().lowercase() !in hiddenModels.value } else emptyList()
        val visibleChat = isCore && connected && key.isNotBlank() && key !in hiddenSessions.value
        val readyHud = hud.value as? HudLinkState.Ready
        val reading = hudReported.value?.takeIf { readyHud?.watchDisplayControl == true && it.first == readyHud.peerSession }
        val state = talk.value
        val caps = buildSet {
            add(WatchWire.OUTPUT)
            if (uiLanguage != null) add(WatchWire.UI_LANGUAGE)
            if (channels.value.isNotEmpty()) add(WatchWire.CHANNEL_OPEN)
            if (!isCore) add(WatchWire.CHANNEL_CLOSE)
            if (bridge?.canSend == true && bridge.connected) add(WatchWire.SEND)
            if (bridge?.canStop == true) add(WatchWire.CHANNEL_STOP)
            if (sessions.isNotEmpty()) add(WatchWire.SESSION)
            if (visibleChat && client.agentActivity.value == AgentActivity.Ready) {
                add(WatchWire.SEND)
                if (models.isNotEmpty()) add(WatchWire.MODEL)
            }
            if (visibleChat && !state.isRunning) add(WatchWire.LIVE_START)
            if (isCore && state.isRunning) add(WatchWire.LIVE_STOP)
            if (reading != null) {
                if (darkVoice.value && !reading.second) add(WatchWire.HUD_DARK)
                if (reading.second) add(WatchWire.HUD_WAKE)
            }
        }
        val snapshot = WatchSnapshot(
            context = identity, uiLanguage = uiLanguage?.value, resolvedUiLanguage = resolvedUiLanguage?.value, connected = connected, currentSession = key.takeIf { visibleChat }.orEmpty(),
            currentChannel = selectedChannel.value, channels = channels.value.map { WatchOption(it.id, it.label) },
            busy = if (isCore) visibleChat && client.agentActivity.value != AgentActivity.Ready else bridge?.busy == true,
            sessionName = bridge?.sessionName ?: current?.name.orEmpty(), agentName = adapter?.label ?: current?.let { agent(it) }.orEmpty(),
            modelName = catalog.currentLabel.takeIf { visibleChat }.orEmpty(),
            currentModel = catalog.currentRef.takeIf { visibleChat }.orEmpty(),
            sessions = sessions.map { WatchOption(it.key, it.name, agent(it), channel(it)) },
            models = models.map { WatchOption(it.ref, it.label, it.provider) },
            messages = when {
                bridge != null -> boundedMessages(bridge.messages.asReversed().asSequence().map {
                    WatchMessage(if (it.own) "user" else "assistant", it.text)
                })
                visibleChat -> watchMessages(client.messages.value)
                else -> emptyList()
            },
            capabilities = caps, talkState = if (!isCore) "idle" else when (state) {
                TalkState.Idle -> "idle"
                TalkState.Connecting -> "starting"
                TalkState.Listening -> "listening"
                TalkState.Speaking -> "speaking"
                is TalkState.Error -> "failed"
            },
            transcript = if (!isCore) "" else if (state is TalkState.Error) "Live Talk fehlgeschlagen" else spoken.value?.second.orEmpty().takeLast(1200),
            output = liveOutput.value.takeIf { state.isRunning }.orEmpty(), selectedOutput = ttsOutput.value.name,
            outputs = OUTPUTS, hudDarkKnown = reading != null, hudDark = reading?.second == true, hudConnected = readyHud != null,
        )
        return snapshot.takeIf { identity == context() }?.let(WatchPayload::fit)
    }

    private suspend fun execute(action: WatchAction): WatchResult {
        fun result(ok: Boolean, label: String, code: String) = WatchResult(action.id, ok, label, code)
        val stamp = client.selectionStamp
        val snap = snapshot()
        if (snap == null || snap.context != action.context || (selectedChannel.value == "core" && stamp != client.selectionStamp)) {
            return result(false, "Verbindung oder Gespräch gewechselt.", "context_changed")
        }
        val running = talk.value.isRunning
        if (selectedChannel.value == "core" && action.kind == WatchWire.LIVE_START && running) return result(true, "Live Talk läuft.", "live_running")
        if (selectedChannel.value == "core" && action.kind == WatchWire.LIVE_STOP && !running) return result(true, "Live Talk ist beendet.", "live_ended")
        if (action.kind !in snap.capabilities) return result(false, "Diese Aktion ist gerade nicht verfügbar.", "action_now_unavailable")
        val gateway = client.currentGatewayFingerprint
        val adapter = channel()
        val source = binding?.source
        val ok = when (action.kind) {
            WatchWire.CHANNEL_OPEN, WatchWire.CHANNEL_CLOSE -> {
                val id = if (action.kind == WatchWire.CHANNEL_CLOSE) "core" else channels.value.firstOrNull { WatchPayload.handle(it.id) == action.value }?.id ?: return result(false, "Kanal nicht verfügbar.", "channel_unavailable")
                if (id != "core" && snap.channels.none { it.id == action.value }) false else {
                    if (id != selectedChannel.value) {
                        routeRevision++
                        selectedChannel.value = id
                    }
                    true
                }
            }
            WatchWire.CHANNEL_STOP -> adapter != null && source != null && adapter.stop(source)
            WatchWire.SEND -> when {
                action.value.isBlank() || action.value.length > 8_000 -> false
                snap.currentChannel != "core" -> adapter != null && source != null && adapter.send(source, action.value.trim())
                gateway == null -> false
                else -> client.sendMessage(action.value.trim(), voice = true, expectedGateway = gateway,
                    expectedSession = client.currentSessionKey.value, localMessageId = null, expectedSelection = stamp)
            }
            WatchWire.SESSION -> {
                if (snap.sessions.none { it.id == action.value }) false else {
                    val target = displayed.value.firstOrNull { WatchPayload.handle(it.key) == action.value }?.key
                    if (target == null) false else {
                        client.switchSession(target, expectedSelection = stamp)
                        client.currentSessionKey.value == target
                    }
                }
            }
            WatchWire.MODEL -> {
                val option = client.modelOptions.value.options.firstOrNull { WatchPayload.handle(it.ref) == action.value && it.selectable }
                option != null && gateway != null && snap.models.any { it.id == action.value } &&
                    client.sendSlashCommand(option.command, expectedGateway = gateway, expectedSession = client.currentSessionKey.value, expectedSelection = stamp)
            }
            WatchWire.UI_LANGUAGE -> {
                val language = UiLanguages.normalizedTag(action.value) ?: return result(false, "Diese Aktion ist gerade nicht verfügbar.", "action_now_unavailable")
                setUiLanguage(language)
                uiLanguage?.value == language
            }
            WatchWire.OUTPUT -> {
                val target = TtsOutput.entries.firstOrNull { it.name == action.value } ?: return result(false, "Unbekannte Ausgabe.", "unknown_output")
                setOutput(target)
                true
            }
            WatchWire.LIVE_START, WatchWire.LIVE_STOP -> setLive(action.kind == WatchWire.LIVE_START)
            WatchWire.HUD_DARK, WatchWire.HUD_WAKE -> {
                val target = action.kind == WatchWire.HUD_DARK
                val owner = (hud.value as? HudLinkState.Ready)?.peerSession
                owner != null && setDark(target) && withTimeoutOrNull(3_000) {
                    hudReported.first { it?.first == owner && it.second == target }
                } != null
            }
            else -> false
        }
        return when {
            !ok -> result(false, "Core konnte den Auftrag nicht bestätigen.", "core_failed")
            action.kind == WatchWire.MODEL -> result(true, "Modellwechsel angefragt.", "model_requested")
            action.kind == WatchWire.LIVE_START -> result(true, "Live Talk wird gestartet.", "live_starting")
            action.kind == WatchWire.CHANNEL_STOP -> result(true, "Stopp angefragt.", "stop_requested")
            action.kind == WatchWire.SEND && snap.currentChannel != "core" -> result(true, "An die Bridge übergeben.", "sent_bridge")
            action.kind == WatchWire.SEND -> result(true, "Nachricht gesendet.", "sent")
            else -> result(true, "Übernommen.", "applied")
        }
    }

    private fun agent(row: SessionInfo): String {
        val catalog = client.agentCatalog.value
        val id = row.agentId?.takeIf(String::isNotBlank)
            ?: row.key.split(':', limit = 3).takeIf { it.size >= 3 && it[0] == "agent" }?.get(1)
            ?: catalog?.defaultId.orEmpty()
        return catalog?.agents?.firstOrNull { it.id.equals(id, ignoreCase = true) }?.name?.takeIf(String::isNotBlank) ?: id
    }

    private fun channel(row: SessionInfo): String {
        val origin = row.key.split(':').takeIf { it.size >= 3 && it[0] == "agent" }?.get(2) ?: row.origin
        return when (origin?.lowercase()) {
            "whatsapp" -> "WhatsApp"
            "telegram" -> "Telegram"
            "discord" -> "Discord"
            "slack" -> "Slack"
            "signal" -> "Signal"
            "matrix" -> "Matrix"
            "webchat" -> "Webchat"
            else -> ""
        }
    }

    companion object {
        private val OUTPUTS = listOf(WatchOption("GLASSES", "Brille"), WatchOption("PHONE", "Pixel"), WatchOption("OFF", "Aus"))

        /** Bound history by total text; keep the latest messages in full whenever they fit. */
        internal fun watchMessages(rows: List<com.jsos.core.openclaw.ChatMessage>): List<WatchMessage> =
            boundedMessages(rows.asReversed().asSequence().map { WatchMessage(if (it.role == Role.User) "user" else "assistant", it.content, it.id) })

        private fun boundedMessages(newestFirst: Sequence<WatchMessage>): List<WatchMessage> {
            var room = 12_000
            val chosen = mutableListOf<WatchMessage>()
            for (row in newestFirst) {
                if (row.text.isBlank()) continue
                val text = if (row.text.length <= room) row.text else "…" + row.text.takeLast(room - 1)
                chosen += row.copy(text = text)
                room -= text.length
                if (room < 2 || chosen.size == 24) break
            }
            return chosen.asReversed()
        }
    }
}
