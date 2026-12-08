package com.jsos.phone.tts

import com.jsos.core.openclaw.ChatEvent
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.Role
import com.jsos.core.openclaw.TalkSession
import com.jsos.design.phone.components.MarkdownLite
import com.jsos.phone.audio.SpeechMotionFrame
import com.jsos.phone.hud.HudReadingSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** An admitted reading, including the time spent waiting for the first spoken sample. */
data class HudQueuedReading(val source: HudReadingSource, val messageId: String? = null)

/**
 * Reply mode SPEAK: reads finished replies to runs this device started aloud. Runs started by
 * other clients (terminal, Discord, another phone) stay silent, so working with the agent
 * elsewhere never turns the phone into a narrator. Replies that arrived as speech (Live Talk
 * transcripts) and anything during a live call are skipped; a new reply, a new input or a
 * stop cuts the current utterance. Markdown is flattened before speaking.
 */
class TtsPlayback(
    private val client: OpenClawClient,
    private val talk: TalkSession,
    private val engine: TtsEngine,
    scope: CoroutineScope,
    enabledInitially: Boolean = false,
    private val onEnabledChanged: (Boolean) -> Unit = {},
    /** Where replies are read (2.x TTS OUT). */
    private val output: () -> TtsOutput = { TtsOutput.GLASSES },
    /** Sends the audio there before a reply is read; null after it, to give the route back. */
    private val route: (TtsOutput?) -> Unit = {},
    private val onReadingMotion: (SpeechMotionFrame?) -> Unit = {},
    private val log: (String) -> Unit = {},
) {
    private var userEnabled = enabledInitially
    private var forcedEnabled = false
    private val _enabled = MutableStateFlow(enabledInitially)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private var playbackGeneration = 0L
    private val _queuedReading = MutableStateFlow<HudQueuedReading?>(null)
    internal val queuedReading: StateFlow<HudQueuedReading?> = _queuedReading.asStateFlow()
    private val _readingSource = MutableStateFlow<HudReadingSource?>(null)
    internal val readingSource = _readingSource.asStateFlow()
    internal fun ownsReading(source: HudReadingSource, generation: Long): Boolean =
        synchronized(visualLock) { visualTurn == generation && _readingSource.value == source }
    private val visualLock = Any()
    private var visualTurn = 0L
    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()
    /** Emitted after the normal TTS choice for a local reply, including when reading is disabled. */
    internal val processedReplies = MutableSharedFlow<String>(extraBufferCapacity = 8)

    val provider: String get() = engine.provider

    init {
        scope.launch {
            client.chatEvents.collect { event ->
                if (event is ChatEvent.Message && !event.observed && event.message.role == Role.Assistant) {
                    onMessage(event)
                    processedReplies.tryEmit(event.message.id)
                }
            }
        }
    }

    @Synchronized
    fun setEnabled(on: Boolean) {
        if (userEnabled == on) return
        userEnabled = on
        updateEnabled(persistUserChoice = true)
    }

    @Synchronized
    fun toggle() = setEnabled(!userEnabled)

    /** Temporarily read new replies without changing the saved SPEAK choice. */
    @Synchronized
    fun setForcedEnabled(on: Boolean) {
        if (forcedEnabled == on) return
        forcedEnabled = on
        updateEnabled(persistUserChoice = false)
    }

    private fun updateEnabled(persistUserChoice: Boolean) {
        val wasEnabled = _enabled.value
        _enabled.value = userEnabled || forcedEnabled
        if (persistUserChoice) onEnabledChanged(userEnabled)
        if (wasEnabled && !_enabled.value) stop()
    }

    /**
     * Reads [text] now, with [voice] of the chosen provider when given, where TTS OUT says - for
     * an extension (a room of agents). [onDone] gets false when nothing was read.
     */
    @Synchronized
    fun read(
        text: String,
        voice: String? = null,
        onDone: (Boolean) -> Unit = {},
    ) = readFor(HudReadingSource.Chat(client.currentSessionKey.value ?: OpenClawClient.MAIN_SESSION), text, voice, onDone)

    @Synchronized
    internal fun readFor(
        source: HudReadingSource?,
        text: String,
        voice: String? = null,
        onDone: (Boolean) -> Unit = {},
    ) {
        val out = output()
        if (out == TtsOutput.OFF || text.isBlank() || talk.isActive) {
            onDone(false)
            return
        }
        play(out, source?.let { HudQueuedReading(it) }, text, voice, onDone)
    }

    /** Cuts the current utterance (new input, Live Talk start, user stop). */
    @Synchronized
    fun stop() {
        val turn = ++playbackGeneration
        resetVisual(turn)
        val wasSpeaking = _speaking.value
        engine.stop()
        if (turn == playbackGeneration) {
            if (wasSpeaking) route(null)
            _speaking.value = false
        }
    }

    fun release() {
        stop()
        engine.release()
    }

    @Synchronized
    private fun onMessage(event: ChatEvent.Message) {
        val message = event.message
        if (!_enabled.value || message.role != Role.Assistant || message.voice || event.observed) return
        if (talk.isActive) return
        val text = MarkdownLite.plainText(message.content).take(MAX_CHARS)
        if (text.isBlank()) return
        val out = output()
        if (out == TtsOutput.OFF) return
        log("tts speaking ${text.length} chars on ${out.name.lowercase()}")
        val source = HudReadingSource.Chat(event.sessionKey ?: OpenClawClient.MAIN_SESSION)
        play(out, HudQueuedReading(source, message.id), text)
    }

    private fun play(
        out: TtsOutput,
        reading: HudQueuedReading?,
        text: String,
        voice: String? = null,
        onDone: (Boolean) -> Unit = {},
    ) {
        val turn = ++playbackGeneration
        resetVisual(turn, reading)
        _speaking.value = true
        try {
            route(out)
            engine.speakTracked(text, voice, { frame ->
                if (reading != null) synchronized(visualLock) {
                    if (turn == visualTurn && (_readingSource.value != null || (!frame.reset && frame.level > 0.025f))) {
                        onReadingMotion(frame.copy(generation = turn))
                        _readingSource.value = reading.source
                    }
                }
            }) { interrupted ->
                finishReading(turn)
                onDone(!interrupted)
            }
        } catch (failure: Exception) {
            if (turn != playbackGeneration) throw failure
            log("tts could not start: " + failure.javaClass.simpleName)
            finishReading(turn)
            onDone(false)
        }
    }

    private fun resetVisual(turn: Long, queued: HudQueuedReading? = null) = synchronized(visualLock) {
        visualTurn = turn
        _readingSource.value = null
        _queuedReading.value = queued
        onReadingMotion(null)
    }

    @Synchronized
    private fun finishReading(turn: Long) {
        if (turn != playbackGeneration) return
        resetVisual(++playbackGeneration)
        route(null)
        _speaking.value = false
    }

    private companion object {
        const val MAX_CHARS = 4_000
    }
}
