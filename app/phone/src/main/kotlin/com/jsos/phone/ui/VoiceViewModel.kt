package com.jsos.phone.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.TalkState
import com.jsos.core.openclaw.voice.AgentWake
import com.jsos.core.openclaw.voice.VoiceCommands
import com.jsos.core.openclaw.voice.VoiceResult
import com.jsos.design.phone.components.StatusTone
import com.jsos.design.phone.screens.GlassesMode
import com.jsos.design.phone.screens.LiveTalkState
import com.jsos.design.phone.screens.VoiceUiState
import com.jsos.phone.core.CoreRuntime
import com.jsos.phone.core.AttachmentOwner
import com.jsos.phone.hud.HudPhoneDictationPreview
import com.jsos.phone.core.currentChatOwner
import com.jsos.phone.voice.UtteranceRecognition
import com.jsos.phone.core.GlassesVoiceMode
import com.jsos.phone.voice.SpeechResult
import com.jsos.transport.rokid.HudLinkState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Voice tab on the live Core state: one-shot voice commands (tap the Voice Engine card),
 * Agent Wake (hands-free, an agent name first) and Live Talk over the gateway. TTS is D3b-2.
 */
class VoiceViewModel(
    private val runtime: CoreRuntime,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val talk = runtime.talk
    private val client = runtime.client
    private val micGranted = MutableStateFlow(false)
    private val startedAt = MutableStateFlow<Long?>(null)
    private val transcript = MutableStateFlow<String?>(null)
    private val stt = MutableStateFlow<Stt>(Stt.Idle)
    private val wake = MutableStateFlow(Wake())
    private val partial = MutableStateFlow<String?>(null)
    private var wakeGeneration = 0L
    private var wakeFailures = 0
    private var wakeDelay: kotlinx.coroutines.Job? = null
    private var oneShot: HudPhoneDictationPreview.Turn? = null
    private val ticker =
        flow {
            while (true) {
                emit(clock())
                delay(TICK_MS)
            }
        }

    val state: StateFlow<VoiceUiState> =
        combine(
            combine(talk.state, client.connectionState, micGranted, stt, wake, ::Link),
            combine(startedAt, transcript, ticker, talk.micLevel, runtime.talkOutput, ::Session),
            combine(
                partial,
                runtime.tts.enabled,
                runtime.tts.speaking,
                runtime.glassesVoiceMode,
                runtime.hudLink,
                ::Extras,
            ),
            ::voiceState,
        ).stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            voiceState(
                Link(talk.state.value, client.connectionState.value, micGranted.value, stt.value, wake.value),
                Session(startedAt.value, transcript.value, clock(), talk.micLevel.value, runtime.talkOutput.value),
                Extras(
                    partial.value,
                    runtime.tts.enabled.value,
                    runtime.tts.speaking.value,
                    runtime.glassesVoiceMode.value,
                    runtime.hudLink.value,
                ),
            ),
        )

    init {
        viewModelScope.launch {
            client.linkSnapshots().collect { link ->
                val turn = oneShot ?: return@collect
                if (turn.owner != client.currentChatOwner() || link.connection !is ConnectionState.Connected && turn.owner != null) {
                    cancelOneShot()
                }
            }
        }
        viewModelScope.launch {
            talk.state.collect { if (it is TalkState.Idle || it is TalkState.Error) startedAt.value = null }
        }
        viewModelScope.launch {
            talk.transcripts.collect { line ->
                val who = if (line.role.equals("user", ignoreCase = true)) "you" else "assistant"
                transcript.value = "$who: ${line.text}"
            }
        }
    }

    fun setMicGranted(granted: Boolean) {
        micGranted.value = granted
    }

    /** Tap on the TTS card: read replies aloud on or off (persisted by the runtime). */
    fun toggleTts() = runtime.tts.toggle()

    // ---- one-shot voice command ----

    /** Listens once and sends the result to the current session; false without microphone permission. */
    fun listenOnce(): Boolean {
        if (!micGranted.value || wake.value.on || stt.value is Stt.Listening) return false
        runtime.tts.stop()
        stt.value = Stt.Listening
        partial.value = null
        val preview = runtime.phoneDictationPreview
        val turn = preview.begin(client.currentChatOwner(), microphone = true)
        oneShot = turn
        var recognizing = true
        runtime.speech.listenWithLevel(runtime.speechLanguage, onLevel = preview.levelListener(turn), onPartial = { heard ->
            viewModelScope.launch {
                if (!recognizing || !ownsOneShot(turn)) return@launch
                partial.value = heard
                val words = if (heard == UtteranceRecognition.HEARING) "" else (VoiceCommands.interpret(heard) as? VoiceResult.Text)?.text.orEmpty()
                preview.update(turn, words, listening = true)
            }
        }) { result ->
            viewModelScope.launch {
                if (!recognizing) return@launch
                recognizing = false
                if (!ownsOneShot(turn)) {
                    if (oneShot === turn) cancelOneShot()
                    return@launch
                }
                partial.value = null
                handleOneShot(turn, result)
            }
        }
        return true
    }

    private fun ownsOneShot(turn: HudPhoneDictationPreview.Turn) =
        oneShot === turn && turn.owner == client.currentChatOwner() && runtime.phoneDictationPreview.owns(turn)

    private fun cancelOneShot() {
        val turn = oneShot ?: return
        runtime.phoneDictationPreview.end(turn)
        partial.value = null
        stt.value = Stt.Idle
        oneShot = null
    }

    override fun onCleared() {
        stopWake()
        cancelOneShot()
    }

    private suspend fun handleOneShot(turn: HudPhoneDictationPreview.Turn, result: SpeechResult) {
        val next = when (result) {
            SpeechResult.Empty -> Stt.NoSpeech
            is SpeechResult.Error -> Stt.Error(result.message)
            is SpeechResult.Text ->
                when (val interpreted = if (result.text.trim() == UtteranceRecognition.HEARING) VoiceResult.Empty else VoiceCommands.interpret(result.text)) {
                    VoiceResult.Empty -> Stt.NoSpeech
                    is VoiceResult.Command -> when (interpreted.command) {
                        "foto", "take photo" -> {
                            runtime.phoneDictationPreview.end(turn)
                            oneShot = null
                            stageVoicePhoto(turn.owner)
                            return
                        }
                        else -> Stt.LocalCommand(interpreted.command)
                    }
                    is VoiceResult.Text -> {
                        val localId = runtime.phoneDictationPreview.sending(turn, interpreted.text)
                        if (send(interpreted.text, turn.owner, localId)) Stt.Sent else Stt.Error("Not sent")
                    }
                }
        }
        if (oneShot === turn) {
            oneShot = null
            stt.value = next
        }
        runtime.phoneDictationPreview.end(turn)
    }

    private fun stageVoicePhoto(owner: AttachmentOwner?) {
        if (owner == null || owner != client.currentChatOwner()) {
            stt.value = Stt.Error("Wähle zuerst einen Chat.")
            return
        }
        val selection = client.selectionStamp
        val pending = Stt.Photo("Foto wird aufgenommen…")
        stt.value = pending
        fun current() = client.selectionStamp == selection && owner == client.currentChatOwner()
        runtime.captureChatGlassesPhoto(
            stage = { photo -> current() && runtime.phonePhotoDrafts.offer(owner, photo) },
            result = { ok, message ->
                val outcome = when {
                    !current() -> Stt.Error("Sitzung gewechselt. Foto verworfen.")
                    ok -> Stt.Photo("Foto im Entwurf. Mit SEND abschicken.")
                    else -> Stt.Error(message)
                }
                stt.compareAndSet(pending, outcome)
            },
        )
    }

    private suspend fun send(text: String, owner: AttachmentOwner? = null, localMessageId: String? = null): Boolean =
        runCatching {
            if (owner != null && owner != client.currentChatOwner()) return@runCatching false
            if (text.startsWith("/")) {
                client.sendSlashCommand(text, voice = true)
            } else {
                client.sendMessage(text, voice = true, expectedGateway = owner?.gateway, expectedSession = owner?.session, localMessageId = localMessageId)
            }
        }.getOrDefault(false)

    // ---- Agent Wake ----

    /** Hands-free mode: an agent name first, then the request. False without microphone permission. */
    fun startWake(): Boolean {
        if (!micGranted.value) return false
        if (wake.value.on) return true
        cancelOneShot()
        runtime.stopLiveTalk()
        runtime.tts.stop()
        wakeGeneration++
        wakeFailures = 0
        wake.value = Wake(on = true, status = "ARMED", hint = "say an agent name first")
        viewModelScope.launch { runCatching { client.refreshSessions() } }
        listenForWake()
        return true
    }

    fun stopWake() {
        if (!wake.value.on) return
        wakeGeneration++
        wakeDelay?.cancel()
        wakeDelay = null
        wake.value = Wake()
        partial.value = null
        runtime.speech.stop()
    }

    private fun listenForWake() {
        if (!wake.value.on) return
        val generation = wakeGeneration
        runtime.speech.listen(runtime.speechLanguage, onPartial = { if (wakeGeneration == generation) partial.value = it }) { result ->
            if (generation != wakeGeneration || !wake.value.on) return@listen
            partial.value = null
            handleWake(result)
            if (result is SpeechResult.Error) wakeFailures++ else wakeFailures = 0
            if (wakeFailures >= 4) {
                stopWake()
                wake.update { it.copy(status = "ERROR", hint = "Spracherkennung pausiert. Bitte erneut starten.") }
            } else if (wake.value.on) {
                wakeDelay = viewModelScope.launch {
                    if (wakeFailures > 0) delay(1_000L shl (wakeFailures - 1))
                    else kotlinx.coroutines.yield()
                    if (generation == wakeGeneration) listenForWake()
                }
            }
        }
    }

    private fun handleWake(result: SpeechResult) {
        val text =
            when (result) {
                is SpeechResult.Text -> result.text
                is SpeechResult.Empty -> return
                is SpeechResult.Error -> {
                    wake.update { it.copy(status = "ERROR", hint = result.message) }
                    return
                }
            }
        val decision = AgentWake.route(text, client.sessions.value, wake.value.sessionKey)
        when (decision.action) {
            AgentWake.Action.SendToAgent, AgentWake.Action.ContinueActive -> {
                val session = decision.session ?: return
                val message = decision.message.takeIf { it.isNotBlank() } ?: return
                wake.update { it.copy(sessionKey = session.key, status = session.name.uppercase(), hint = "sending") }
                viewModelScope.launch {
                    if (client.currentSessionKey.value != session.key) client.switchSession(session.key)
                    val ok = send(message)
                    wake.update { it.copy(hint = if (ok) "sent" else "not sent") }
                }
            }
            AgentWake.Action.SwitchOnly -> {
                val session = decision.session ?: return
                wake.update { it.copy(sessionKey = session.key, status = session.name.uppercase(), hint = "listening") }
                if (client.currentSessionKey.value != session.key) client.switchSession(session.key)
            }
            AgentWake.Action.ClearActive ->
                wake.update {
                    it.copy(sessionKey = null, status = "ARMED", hint = "say an agent name first")
                }
            AgentWake.Action.Sleep -> stopWake()
            AgentWake.Action.NoMatch -> wake.update { it.copy(status = "NAME?", hint = "start with an agent name") }
            AgentWake.Action.Empty -> Unit
        }
    }

    // ---- Live Talk ----

    /** Starts Live Talk; returns false when the microphone permission is missing. */
    fun startLiveTalk(): Boolean {
        if (!micGranted.value) return false
        cancelOneShot()
        stopWake()
        transcript.value = null
        startedAt.value = clock()
        runtime.startLiveTalk()
        return true
    }

    fun setGlassesMode(mode: GlassesMode) = runtime.setGlassesVoiceMode(mode.toCore())

    fun stopLiveTalk() {
        runtime.stopLiveTalk()
        startedAt.value = null
    }

    // ---- state ----

    private sealed interface Stt {
        data object Idle : Stt

        data object Listening : Stt

        data object Sent : Stt

        data object NoSpeech : Stt

        class Photo(val hint: String) : Stt

        data class LocalCommand(
            val command: String,
        ) : Stt

        data class Error(
            val message: String,
        ) : Stt
    }

    private data class Wake(
        val on: Boolean = false,
        val sessionKey: String? = null,
        val status: String = "OFF",
        val hint: String? = null,
    )

    private data class Link(
        val talk: TalkState,
        val connection: ConnectionState,
        val micGranted: Boolean,
        val stt: Stt,
        val wake: Wake,
    )

    private data class Session(
        val startedAt: Long?,
        val transcript: String?,
        /** Last tick; only forces a recompute, the label reads the clock itself. */
        val tick: Long,
        val micLevel: Int,
        val output: String,
    )

    private data class Extras(
        val partial: String?,
        val ttsOn: Boolean,
        val ttsSpeaking: Boolean,
        val mode: GlassesVoiceMode,
        val hud: HudLinkState,
    )

    private fun voiceState(
        link: Link,
        session: Session,
        extras: Extras,
    ): VoiceUiState {
        val partialText = extras.partial
        val connected = link.connection is ConnectionState.Connected
        val live =
            link.talk is TalkState.Connecting || link.talk is TalkState.Listening || link.talk is TalkState.Speaking
        val (status, tone) =
            when {
                !connected -> "OFFLINE" to StatusTone.Warn
                !link.micGranted -> "MIC PERMISSION" to StatusTone.Warn
                !runtime.speech.available -> "NO RECOGNISER" to StatusTone.Warn
                link.stt is Stt.Listening -> "LISTENING" to StatusTone.Live
                link.stt is Stt.Error -> "ERROR" to StatusTone.Error
                link.stt is Stt.Sent -> "SENT" to StatusTone.Ok
                link.stt is Stt.NoSpeech -> "NO SPEECH" to StatusTone.Busy
                link.stt is Stt.Photo -> "FOTO" to StatusTone.Ok
                link.stt is Stt.LocalCommand -> "COMMAND" to StatusTone.Busy
                else -> "READY" to StatusTone.Ok
            }
        val talkStatus =
            when (link.talk) {
                is TalkState.Connecting -> "connecting…"
                is TalkState.Listening -> "listening"
                is TalkState.Speaking -> "assistant speaking"
                is TalkState.Error -> link.talk.message
                is TalkState.Idle -> null
            }
        val wakeHint =
            if (link.wake.on) {
                listOfNotNull(link.wake.status, partialText ?: link.wake.hint).joinToString(" · ")
            } else {
                "Say an agent name first. Continue speaking without repeating it."
            }
        return VoiceUiState(
            engineStatus = status,
            engineTone = tone,
            // As 2.x: OpenAI Realtime with the OpenAI key, the device recogniser otherwise.
            engineModel =
                if (runtime.ttsSettings.value.openAiKey
                        .isNotBlank()
                ) {
                    "OPENAI"
                } else {
                    "DEVICE"
                },
            wakeOn = link.wake.on,
            wakeHint = wakeHint,
            liveTalk =
                LiveTalkState(
                    live = live,
                    output = session.output,
                    elapsed = session.startedAt?.takeIf { live }?.let { elapsedLabel(clock() - it) },
                    transcript = (session.transcript ?: talkStatus)?.takeIf { live || link.talk is TalkState.Error },
                    level = if (live) session.micLevel else 0,
                ),
            glassesMode = extras.mode.toUi(),
            glassesState = (extras.hud as? HudLinkState.Ready)?.let { "ONLINE · ${it.carrier.label}" } ?: "OFFLINE",
            ttsOn = extras.ttsOn,
            ttsProvider =
                when {
                    !extras.ttsOn -> "off"
                    extras.ttsSpeaking -> "${runtime.tts.provider} · speaking"
                    else -> runtime.tts.provider
                },
            note =
                listOf(
                    "Einmal sprechen sendet eine Nachricht an die aktuelle Sitzung. Agent Wake hört auf den Agentennamen.",
                    if (session.output == "phone speaker") {
                        "Live Talk on the speaker: let the assistant finish, the microphone pauses meanwhile."
                    } else {
                        "Live Talk on a headset: speak while the assistant talks to interrupt."
                    },
                ) +
                    listOfNotNull(
                        (link.stt as? Stt.Error)?.let { "Voice: ${it.message}" },
                        (link.stt as? Stt.Photo)?.hint,
                        (link.stt as? Stt.LocalCommand)?.let { "Command \"${it.command}\" is not wired yet." },
                        (link.talk as? TalkState.Error)?.let { "${it.message} · Gespräch erneut starten." },
                    ),
        )
    }

    private fun elapsedLabel(ms: Long): String {
        val seconds = (ms / 1000).coerceAtLeast(0)
        return "%02d:%02d".format(seconds / 60, seconds % 60)
    }

    private companion object {
        const val TICK_MS = 1_000L
    }
}

/** The phone's segmented control for the glasses' voice button, in Core's terms and back. */
internal fun GlassesVoiceMode.toUi(): GlassesMode =
    when (this) {
        GlassesVoiceMode.COMMAND -> GlassesMode.Command
        GlassesVoiceMode.LIVE -> GlassesMode.Live
    }

internal fun GlassesMode.toCore(): GlassesVoiceMode =
    when (this) {
        GlassesMode.Command -> GlassesVoiceMode.COMMAND
        GlassesMode.Live -> GlassesVoiceMode.LIVE
    }
