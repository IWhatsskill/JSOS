package com.jsos.watch

import android.app.Application
import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.util.Log
import com.jsos.core.hud.document.HudDocumentJson
import com.jsos.core.hud.document.HudNode
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.Panel
import com.jsos.core.protocol.*
import com.jsos.design.watch.screens.CompanionState
import com.jsos.transport.wear.PlayWearMessaging
import com.jsos.transport.wear.WearCarrier
import com.jsos.transport.wear.WearLink
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Keeps the current phone projection and pending action across wrist/Activity lifecycle changes. */
class WatchApplication : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val log: (String) -> Unit = { Log.i("JsosWatch", it) }
    private val link by lazy {
        WearLink("watch", BuildConfig.VERSION_NAME, scope, { WearCarrier(PlayWearMessaging(this, log), scope, log) }, log)
    }
    internal val pulse by lazy { WatchPulseReader(this, scope, link) }
    private val model = MutableStateFlow(CompanionState(linkLabel = "Core suchen", current = false))
    val state = model.asStateFlow()
    private var sourcePeer: String? = null
    private var request: WatchAction? = null
    private val receipt by lazy {
        val prefs = getSharedPreferences("watch-delivery", MODE_PRIVATE)
        WatchSendReceipt(prefs.getBoolean("unconfirmed", false)) { value ->
            persistMarker(prefs, value)
        }
    }
    // KTX edit returns Unit; a failed synchronous marker write must prevent dispatch.
    @SuppressLint("UseKtx")
    private fun persistMarker(prefs: SharedPreferences, value: Boolean): Boolean =
        prefs.edit().putBoolean("unconfirmed", value).commit()

    private var waiting: Job? = null
    private val recognizer = WatchDictationTicket()
    private var draftOwner: Pair<String, String>? = null

    override fun onCreate() {
        super.onCreate()
        scope.launch { link.state.collect(::connection) }
        scope.launch { link.incoming.collect(::receive) }
        link.start()
    }

    private fun connection(status: LinkState) {
        val peer = (status as? LinkState.Ready)?.peer
        pulse.connection(status)
        val old = model.value
        if (peer == null || peer.session != sourcePeer) {
            val changedPhone = peer != null && peer.session != sourcePeer
            val note = if (old.pending) "Verbindung gewechselt. Ergebnis im Core prüfen." else ""
            waiting?.cancel()
            request = null
            receipt.interrupt()
            recognizer.clear()
            draftOwner = null
            model.value = if (changedPhone) CompanionState(label(status), current = false, previousSend = receipt.reviewRequired)
                else old.copy(linkLabel = label(status), current = false, pending = false, draft = "", notice = note, previousSend = receipt.reviewRequired)
            if (peer != null) sourcePeer = peer.session
        }
    }

    private fun label(status: LinkState): String = when (status) {
        LinkState.Idle -> "Core offline"
        is LinkState.Connecting -> "Verbinden …"
        is LinkState.Handshaking -> "Core suchen …"
        is LinkState.Ready -> if (status.peer.watchControls) "Warte auf Core …" else "Core verbunden · Lesemodus"
        is LinkState.Down -> "Core getrennt"
        is LinkState.Failed -> "Verbindung fehlgeschlagen"
    }

    private fun receive(frame: Envelope) {
        val ready = link.state.value as? LinkState.Ready ?: return
        if (ready.peer.surface != "core") return
        if (ready.peer.session != sourcePeer) connection(ready)
        val old = model.value
        when (frame.type) {
            WatchPulseRequest.TYPE -> {
                val body = runCatching { ProtocolJson.codec.decodeFromJsonElement(WatchPulseRequest.serializer(), frame.body) }.getOrNull() ?: return
                pulse.accept(frame.seq, body)
            }
            WatchWire.STATE -> {
                if (!ready.peer.watchControls) return
                val snapshot = runCatching { ProtocolJson.codec.decodeFromJsonElement(WatchSnapshot.serializer(), frame.body) }
                    .getOrNull() ?: return
                if (snapshot.context.isBlank()) return
                val changed = snapshot.context != old.snapshot?.context
                if (changed) {
                    recognizer.clear()
                    receipt.interrupt()
                    draftOwner = null
                    if (request?.kind !in setOf(WatchWire.SESSION, WatchWire.CHANNEL_OPEN, WatchWire.CHANNEL_CLOSE)) {
                        request = null
                        waiting?.cancel()
                    }
                }
                model.value = old.copy(snapshot = snapshot, legacyMessages = emptyList(), current = true,
                    linkLabel = when {
                        snapshot.connected -> "Core verbunden"
                        snapshot.currentChannel != "core" -> "Core verbunden · Kanal offline"
                        else -> "Core verbunden · Gateway offline"
                    },
                    draft = if (changed) "" else old.draft, notice = if (changed) "" else old.notice, pending = request != null, previousSend = receipt.reviewRequired)
            }
            WatchWire.RESULT -> {
                val result = runCatching { ProtocolJson.codec.decodeFromJsonElement(WatchResult.serializer(), frame.body) }
                    .getOrNull() ?: return
                val draftAck = receipt.acknowledge(result.id)
                val matchesCurrent = request?.id == result.id
                val active = draftAck ?: request?.takeIf { matchesCurrent } ?: return
                if (matchesCurrent) {
                    waiting?.cancel()
                    request = null
                }
                val sentDraft = result.ok && active.kind == WatchWire.SEND && old.snapshot?.context == active.context && old.draft == active.value
                if (sentDraft) draftOwner = null
                model.value = old.copy(pending = request != null, previousSend = receipt.reviewRequired, draft = if (sentDraft) "" else old.draft,
                    notice = result.message.ifBlank { if (result.ok) "Vom Core bestätigt" else "Vom Core abgelehnt" })
            }
            SurfaceTypes.HUD_DOCUMENT -> if (!ready.peer.watchControls) {
                val document = runCatching { HudDocumentJson.decode(frame.body.toString()) }.getOrNull() ?: return
                model.value = old.copy(legacyMessages = legacyMessages(document.root), linkLabel = label(ready))
            }
        }
    }

    private fun target(): Pair<String, String>? {
        val peer = (link.state.value as? LinkState.Ready)?.peer ?: return null
        val s = model.value
        val context = s.snapshot?.context ?: return null
        return if (peer.watchControls && peer.session == sourcePeer && peer.surface == "core" && s.current) peer.session to context else null
    }

    fun verifyPeer() = link.verifyPeer()

    fun beginDictation(context: String): String? {
        val target = target()
        if (target == null || target.second != context || !model.value.can(WatchWire.SEND)) {
            note("Die Sitzung ist nicht bereit.")
            return null
        }
        val ticket = recognizer.open(target)
        note(if (ticket == null) "Ein Diktat ist bereits geöffnet." else "")
        return ticket
    }

    fun finishDictation(token: String, text: String?, problem: String? = null) {
        val started = recognizer.consume(token, target()) ?: return
        if (!model.value.can(WatchWire.SEND)) {
            note("Diktat verworfen. Die Sitzung ist nicht bereit.")
            return
        }
        val words = text?.trim().orEmpty()
        if (words.isEmpty()) {
            note(problem ?: "Kein Text erkannt.")
            return
        }
        draftOwner = started
        model.value = model.value.copy(draft = words, notice = "")
    }

    fun discard() {
        if (model.value.pending) return
        draftOwner = null
        recognizer.clear()
        receipt.clear()
        model.value = model.value.copy(draft = "", notice = "", previousSend = false)
    }

    fun send(context: String, kind: String, value: String) {
        val target = target()
        val old = model.value
        if (target == null || target.second != context || !old.can(kind)) {
            note("Aktion nicht verfügbar.")
            return
        }
        if (kind == WatchWire.SEND && (draftOwner != target || value.isBlank() || value != old.draft)) {
            note("Diktat bitte in dieser Sitzung neu starten.")
            return
        }
        fun write(action: WatchAction) =
            link.send(WatchWire.ACTION, ProtocolJson.codec.encodeToJsonElement(WatchAction.serializer(), action))
        val action = if (kind == WatchWire.SEND) receipt.dispatch(context, value, ::write)
            else WatchAction(UUID.randomUUID().toString(), context, kind, value).takeIf(::write)
        if (action == null) {
            note("Aktion konnte nicht bestätigt werden. Verbindung und Verlauf prüfen.")
            return
        }
        request = action
        model.value = old.copy(pending = true, notice = "Warte auf Bestätigung …")
        waiting?.cancel()
        waiting = scope.launch {
            delay(15_000)
            if (request?.id == action.id) {
                request = null
                verifyPeer()
                model.value = model.value.copy(pending = false, notice = "Keine Bestätigung. Zustand im Core prüfen.")
            }
        }
    }

    fun reviewedPreviousSend() {
        if (!receipt.reviewRequired) return
        receipt.clear()
        model.value = model.value.copy(previousSend = false, notice = "")
    }

    fun note(message: String) { model.value = model.value.copy(notice = message) }

    private fun legacyMessages(node: HudNode): List<WatchMessage> = when (node) {
        is Message -> listOf(WatchMessage(if (node.own) "user" else "assistant", node.text))
        is Panel -> node.children.flatMap(::legacyMessages)
        else -> emptyList()
    }
}
