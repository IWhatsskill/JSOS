package com.jsos.core.protocol

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.UUID

/**
 * What a carrier must provide: text frames both ways plus up/down signals. Carriers are the
 * Rokid SDK paths (CXR-M direct, CXR-L through Hi Rokid, the CXR-S bridge on the glasses) and
 * in-memory fakes in tests. Callbacks may arrive on any thread.
 */
interface LinkCarrier {
    val name: String

    fun start(listener: Listener)

    fun stop()

    fun sendFrame(text: String): Boolean

    interface Listener {
        fun onUp()

        fun onDown(reason: String?)

        fun onFrame(text: String)

        fun onFailure(message: String)
    }
}

sealed interface LinkState {
    data object Idle : LinkState

    data class Connecting(
        val carrier: String,
    ) : LinkState

    /** The carrier is up; hellos go out until the peer answers. */
    data class Handshaking(
        val carrier: String,
    ) : LinkState

    data class Ready(
        val carrier: String,
        val peer: HelloBody,
    ) : LinkState

    /** The carrier dropped after it was up; the owner decides about reconnecting. */
    data class Down(
        val carrier: String,
        val reason: String?,
    ) : LinkState

    data class Failed(
        val carrier: String,
        val message: String,
    ) : LinkState
}

/**
 * One logical link over one carrier: hello handshake, framing (chunks), acknowledgements for
 * chunked messages and the surface envelope stream. Pure Kotlin, so Core and HUD share it and
 * it is tested with fake carriers. All carrier events are serialised through one coroutine.
 */
class LinkSession(
    private val self: HelloBody,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
    private val helloIntervalMs: Long = HELLO_INTERVAL_MS,
    private val helloAttempts: Int = HELLO_ATTEMPTS,
    private val directBytes: Int = 0,
    private val helloSlowIntervalMs: Long = HELLO_SLOW_INTERVAL_MS,
    private val ackTimeoutMs: Long = ACK_TIMEOUT_MS,
    private val newSessionId: () -> String = { UUID.randomUUID().toString().take(LinkLimits.FRAMER_ID_CHARS) },
) {
    private sealed interface Event {
        val carrier: LinkCarrier

        data class Up(
            override val carrier: LinkCarrier,
        ) : Event

        data class Down(
            override val carrier: LinkCarrier,
            val reason: String?,
        ) : Event

        data class Frame(
            override val carrier: LinkCarrier,
            val text: String,
        ) : Event

        data class Failure(
            override val carrier: LinkCarrier,
            val message: String,
        ) : Event
    }

    private val events = Channel<Event>(Channel.UNLIMITED)
    private val _state = MutableStateFlow<LinkState>(LinkState.Idle)
    val state: StateFlow<LinkState> = _state.asStateFlow()
    private val _incoming = MutableSharedFlow<Envelope>(extraBufferCapacity = INCOMING_BUFFER)

    /** Surface envelopes from the peer; link-level types never appear here. */
    val incoming: SharedFlow<Envelope> = _incoming.asSharedFlow()
    private val _unacknowledged = MutableStateFlow(0)

    /** Chunked messages still waiting for the peer's acknowledgement. */
    val unacknowledged: StateFlow<Int> = _unacknowledged.asStateFlow()

    private val lock = Any()
    private val sequencer = Sequencer()
    private val framer = LinkFramer(sequencer)
    private val assembler = LinkAssembler(clock)
    private val acks = AckTracker(clock)
    private var carrier: LinkCarrier? = null
    @Volatile private var hello = self
    val localSession: String get() = hello.session
    private var peerSession: String? = null
    private var helloJob: Job? = null
    private var sweepJob: Job? = null

    init {
        scope.launch { for (event in events) handle(event) }
    }

    /** Starts the carrier; a previous one is stopped first. */
    fun attach(carrier: LinkCarrier) {
        detach()
        synchronized(lock) { this.carrier = carrier }
        _state.value = LinkState.Connecting(carrier.name)
        carrier.start(
            object : LinkCarrier.Listener {
                override fun onUp() {
                    events.trySend(Event.Up(carrier))
                }

                override fun onDown(reason: String?) {
                    events.trySend(Event.Down(carrier, reason))
                }

                override fun onFrame(text: String) {
                    events.trySend(Event.Frame(carrier, text))
                }

                override fun onFailure(message: String) {
                    events.trySend(Event.Failure(carrier, message))
                }
            },
        )
        sweepJob =
            scope.launch {
                while (isActive) {
                    delay(ackTimeoutMs)
                    val overdue = synchronized(lock) { acks.overdue(ackTimeoutMs) }
                    if (overdue.isNotEmpty()) {
                        log("link ${carrier.name}: ${overdue.size} chunked message(s) never acknowledged")
                        synchronized(lock) { overdue.forEach(acks::forget) }
                    }
                    publishUnacknowledged()
                }
            }
    }

    fun detach() {
        val old = synchronized(lock) { carrier.also { carrier = null } } ?: return
        helloJob?.cancel()
        sweepJob?.cancel()
        peerSession = null
        synchronized(lock) { acks.clear() }
        publishUnacknowledged()
        runCatching { old.stop() }
        _state.value = LinkState.Idle
    }

    /** Sends a surface envelope; false when the link is not ready or the carrier refused it. */
    fun send(
        type: String,
        body: JsonElement,
    ): Boolean {
        val active = synchronized(lock) { carrier } ?: return false
        if (_state.value !is LinkState.Ready) return false
        return sendEnvelope(framer.envelope(type, body), active)
    }

    /** A [LinkTypes.PING] to keep the carrier awake; false when the link is not ready. */
    fun ping(): Boolean = send(LinkTypes.PING, JsonObject(emptyMap()))

    private fun sendEnvelope(
        envelope: Envelope,
        active: LinkCarrier,
    ): Boolean {
        val frames =
            when (val framed = framer.frame(envelope, directBytes)) {
                is LinkFramer.Framed.Frames -> framed.frames
                is LinkFramer.Framed.Oversized -> {
                    log("link ${active.name}: dropped ${envelope.type}, ${framed.bytes} bytes")
                    return false
                }
            }
        val sent = frames.all { runCatching { active.sendFrame(it) }.getOrDefault(false) }
        if (sent && frames.size > 1) {
            synchronized(lock) { acks.expect(envelope.seq) }
            publishUnacknowledged()
        }
        return sent
    }

    private fun sendHello(active: LinkCarrier): Boolean {
        val body = ProtocolJson.codec.encodeToJsonElement(HelloBody.serializer(), hello)
        return sendEnvelope(framer.envelope(LinkTypes.HELLO, body), active)
    }

    private fun sendAck(
        seq: Long,
        active: LinkCarrier,
    ) {
        val body = ProtocolJson.codec.encodeToJsonElement(AckBody.serializer(), AckBody(seq))
        sendEnvelope(framer.envelope(LinkTypes.ACK, body), active)
    }

    private fun handle(event: Event) {
        val active = synchronized(lock) { carrier }
        if (active !== event.carrier) return
        when (event) {
            is Event.Up -> onUp(active)
            is Event.Down -> {
                helloJob?.cancel()
                peerSession = null
                _state.value = LinkState.Down(active.name, event.reason)
            }
            is Event.Failure -> {
                helloJob?.cancel()
                peerSession = null
                _state.value = LinkState.Failed(active.name, event.message)
            }
            is Event.Frame -> onFrame(event.text, active)
        }
    }

    private fun onUp(active: LinkCarrier) {
        // A carrier may report up twice (CXR-S: its own optimistic up, then the service's); keep
        // the running handshake instead of greeting the peer with a second session.
        if (_state.value is LinkState.Handshaking || _state.value is LinkState.Ready) return
        hello = self.copy(session = newSessionId())
        peerSession = null
        _state.value = LinkState.Handshaking(active.name)
        helloJob?.cancel()
        helloJob =
            scope.launch {
                repeat(helloAttempts) {
                    if (_state.value is LinkState.Ready) return@launch
                    sendHello(active)
                    delay(helloIntervalMs)
                }
                if (_state.value is LinkState.Ready) return@launch
                log("link ${active.name}: no hello from the peer yet, greeting slowly")
                // The peer app may be started late (Hi Rokid launches the HUD when its session
                // opens), so keep greeting slowly for as long as the carrier is up.
                while (isActive && _state.value is LinkState.Handshaking) {
                    delay(helloSlowIntervalMs)
                    if (_state.value is LinkState.Handshaking) sendHello(active)
                }
            }
    }

    private fun onFrame(
        text: String,
        active: LinkCarrier,
    ) {
        val envelope =
            when (val result = assembler.accept(text)) {
                is LinkAssembler.Result.Complete -> {
                    if (result.chunked) sendAck(result.envelope.seq, active)
                    result.envelope
                }
                LinkAssembler.Result.Partial -> return
                is LinkAssembler.Result.Rejected -> {
                    log("link ${active.name}: frame rejected (${result.reason})")
                    return
                }
            }
        if (envelope.v.major != ProtocolVersion.CURRENT.major && envelope.type != LinkTypes.HELLO) {
            log("link ${active.name}: dropped ${envelope.type} from protocol ${envelope.v.major}.${envelope.v.minor}")
            return
        }
        when (envelope.type) {
            LinkTypes.HELLO -> onPeerHello(envelope, active)
            LinkTypes.PING -> Unit
            LinkTypes.ACK -> {
                val ack = runCatching { ProtocolJson.codec.decodeFromJsonElement(AckBody.serializer(), envelope.body) }
                ack.getOrNull()?.let { synchronized(lock) { acks.acknowledge(it.seq) } }
                publishUnacknowledged()
            }
            else -> _incoming.tryEmit(envelope)
        }
    }

    private fun onPeerHello(
        envelope: Envelope,
        active: LinkCarrier,
    ) {
        // Receiving may work before the local SDK is up; our Up event starts the writable session.
        val state = _state.value
        if (state !is LinkState.Handshaking && state !is LinkState.Ready) return
        val peer =
            runCatching { ProtocolJson.codec.decodeFromJsonElement(HelloBody.serializer(), envelope.body) }
                .getOrElse {
                    log("link ${active.name}: malformed hello")
                    return
                }
        if (!hello.accepts(peer) || envelope.v.major != ProtocolVersion.CURRENT.major) {
            helloJob?.cancel()
            _state.value = LinkState.Failed(active.name, "peer speaks protocol ${envelope.v.major}.${envelope.v.minor}")
            return
        }
        val known = peer.session == peerSession
        // Answer each peer session once, so two sides greeting each other come to rest.
        // A refused send is not an answer: keep greeting and answer this same peer again.
        if (!known && !sendHello(active)) return
        peerSession = peer.session
        if (_state.value !is LinkState.Ready || !known) {
            helloJob?.cancel()
            _state.value = LinkState.Ready(active.name, peer)
            log("link ${active.name}: ready, peer ${peer.surface} ${peer.app}")
        }
    }

    private fun publishUnacknowledged() {
        _unacknowledged.value = synchronized(lock) { acks.outstandingCount }
    }

    companion object {
        /** The 2.x HUD probed the phone ten times, three seconds apart; kept. */
        const val HELLO_INTERVAL_MS = 3_000L
        const val HELLO_ATTEMPTS = 10
        const val HELLO_SLOW_INTERVAL_MS = 10_000L
        const val ACK_TIMEOUT_MS = 10_000L
        private const val INCOMING_BUFFER = 64
    }
}
