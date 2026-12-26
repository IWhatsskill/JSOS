package com.jsos.phone.tts

import com.jsos.core.openclaw.presentedText
import com.jsos.core.openclaw.ChatEvent
import com.jsos.core.openclaw.ConnectionState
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
 * Reply mode SPEAK reads newly finished replies from the selected chat in order.
 * Spoken transcripts and Live Talk audio are handled by their own paths. An explicit stop
 * cuts playback and discards pending automatic replies.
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
    private val quiet: () -> Boolean = { false },
) {
    private var userEnabled = enabledInitially
    private var forcedEnabled = false
    private val _enabled = MutableStateFlow(enabledInitially)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private data class AutomaticReply(
        val selection: String,
        val reading: HudQueuedReading,
        val text: String,
        val observed: Boolean,
        val localInsertion: Boolean,
        val direct: Boolean,
    )

    private val pending = ArrayDeque<AutomaticReply>()
    private val spokenIdentities = linkedSetOf<String>()
    private var activeAutomaticReply: AutomaticReply? = null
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
                when (event) {
                    is ChatEvent.Message -> if (event.message.role == Role.Assistant) {
                        onMessage(event)
                        if (!event.observed) processedReplies.tryEmit(event.message.id)
                    }
                    is ChatEvent.SessionChanged -> discardStaleReplies()
                    else -> Unit
                }
            }
        }
        scope.launch { client.connectionState.collect { discardStaleReplies() } }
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
        pending.clear()
        activeAutomaticReply = null
        play(out, source?.let { HudQueuedReading(it) }, text, voice, onDone)
    }

    /** One explicit request, without modifying automatic read-aloud or the configured output. */
    @Synchronized
    internal fun readOnceOnGlasses(source: HudReadingSource, text: String): Boolean {
        if (text.isBlank() || talk.isActive) return false
        stop()
        play(TtsOutput.GLASSES, HudQueuedReading(source), text, null) {}
        return true
    }

    /** Cuts the current utterance (new input, Live Talk start, user stop). */
    @Synchronized
    fun stop() {
        pending.clear()
        activeAutomaticReply = null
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
    private fun discardStaleReplies() {
        val selected = client.selectionStamp
        val connected = client.connectionState.value is ConnectionState.Connected
        pending.removeAll { it.selection != selected || (!connected && !it.localInsertion) }
        val active = activeAutomaticReply
        if (active != null && (active.selection != selected || (!connected && !active.localInsertion))) stop()
    }

    @Synchronized
    private fun onMessage(event: ChatEvent.Message) {
        val selection = event.selectionStamp ?: return
        val session = client.currentSessionKey.value ?: OpenClawClient.MAIN_SESSION
        val gateway = if (event.localInsertion) "local" else client.currentGatewayFingerprint ?: return
        val message = event.message
        if (!event.completed || message.voice || event.sessionKey?.let { it != session } == true ||
            selection != client.selectionStamp ||
            (!event.localInsertion && client.connectionState.value !is ConnectionState.Connected)
        ) return
        val prefix = "$gateway/$session/"
        val ids = buildList {
            add(prefix + "local:" + message.id)
            event.replyRunId?.let { add(prefix + "run:" + it) }
            message.gatewayMessageId?.let { add(prefix + "message:" + it) }
        }
        val seen = ids.any { it in spokenIdentities }
        spokenIdentities.addAll(ids)
        while (spokenIdentities.size > RECENT_IDENTITIES) spokenIdentities.remove(spokenIdentities.first())
        if (seen || !_enabled.value || (event.observed && !userEnabled) || talk.isActive || output() == TtsOutput.OFF) return
        val direct = !event.observed || client.directReply(session, event.replyRunId)
        if (quiet() && !direct) return
        val text = MarkdownLite.plainText(message.presentedText())
        if (text.isBlank()) return
        val source = HudReadingSource.Chat(session)
        pending.addLast(
            AutomaticReply(selection, HudQueuedReading(source, message.id), text, event.observed, event.localInsertion, direct),
        )
        if (!_speaking.value) playNextAutomatic()
    }

    @Synchronized
    internal fun quietChanged() {
        if (!quiet()) return
        pending.removeAll { !it.direct }
        if (activeAutomaticReply?.direct != false) return
        val keep = pending.toList()
        stop()
        pending.addAll(keep)
        playNextAutomatic()
    }

    private fun playNextAutomatic(): Boolean {
        val out = output()
        if (!_enabled.value || talk.isActive || out == TtsOutput.OFF) {
            pending.clear()
            return false
        }
        val selected = client.selectionStamp
        val connected = client.connectionState.value is ConnectionState.Connected
        pending.removeAll { it.selection != selected || (!connected && !it.localInsertion) || (it.observed && !userEnabled) }
        if (quiet()) pending.removeAll { !it.direct }
        val next = pending.removeFirstOrNull() ?: return false
        activeAutomaticReply = next
        log("tts speaking ${next.text.length} chars on ${out.name.lowercase()}")
        play(out, next.reading, next.text)
        return true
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
        val chunks = speechParts(text)
        fun speakPart(index: Int) {
            val finished = java.util.concurrent.atomic.AtomicBoolean()
            fun complete(interrupted: Boolean): Unit = synchronized(this@TtsPlayback) {
                if (!finished.compareAndSet(false, true)) return@synchronized
                if (!interrupted && turn == playbackGeneration && index + 1 < chunks.size) {
                    speakPart(index + 1)
                } else {
                    val read = !interrupted && turn == playbackGeneration
                    finishReading(turn)
                    onDone(read)
                }
            }
            try {
                if (index == 0) route(out)
                engine.speakTracked(chunks[index], voice, { frame ->
                    if (reading != null) synchronized(visualLock) {
                        if (turn == visualTurn && (_readingSource.value != null || (!frame.reset && frame.level > 0.025f))) {
                            onReadingMotion(frame.copy(generation = turn))
                            _readingSource.value = reading.source
                        }
                    }
                }) { complete(it) }
            } catch (failure: Exception) {
                if (finished.get()) throw failure
                log("tts could not start: " + failure.javaClass.simpleName)
                complete(true)
            }
        }
        speakPart(0)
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
        activeAutomaticReply = null
        if (playNextAutomatic()) return
        resetVisual(++playbackGeneration)
        route(null)
        _speaking.value = false
    }

    private companion object {
        const val RECENT_IDENTITIES = 512
    }
}

/** Keep all text, including whitespace, and never split a UTF-16 surrogate pair. */
internal fun speechParts(text: String, limit: Int = 3_900): List<String> {
    require(limit >= 2)
    if (text.length <= limit) return listOf(text)
    val chunks = mutableListOf<String>()
    var offset = 0
    while (text.length - offset > limit) {
        val window = text.substring(offset, offset + limit)
        val half = limit / 2
        val sentence = window.indexOfLast { it in ".!?。！？\n" }
        val word = window.indexOfLast { it.isWhitespace() }
        var end = offset + when {
            sentence >= half -> sentence + 1
            word >= half -> word + 1
            else -> limit
        }
        if (text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
        chunks += text.substring(offset, end)
        offset = end
    }
    chunks += text.substring(offset)
    return chunks
}
