package com.jsos.watch

import androidx.core.content.edit
import com.jsos.design.localization.UiLanguages
import com.jsos.design.localization.UiResources
import com.jsos.design.watch.R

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
    private val languagePrefs by lazy { getSharedPreferences("watch-ui", MODE_PRIVATE) }
    private val language by lazy { MutableStateFlow(UiLanguages.normalizedTag(languagePrefs.getString("tag", "").orEmpty()).orEmpty()) }
    val uiLanguage by lazy { language.asStateFlow() }
    private val renderingLanguage by lazy { MutableStateFlow(language.value) }
    val displayLanguage by lazy { renderingLanguage.asStateFlow() }
    fun uiText(id: Int) = UiResources(this, renderingLanguage.value).text(id)
    private var lastLanguageAttempt: Pair<String, String>? = null
    private val model by lazy { MutableStateFlow(CompanionState(linkLabel = uiText(R.string.watch_find_core), current = false)) }
    val state by lazy { model.asStateFlow() }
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
            lastLanguageAttempt = null
            renderingLanguage.value = language.value
            val note = if (old.pending) uiText(R.string.watch_link_changed) else ""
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
        LinkState.Idle -> uiText(R.string.watch_core_offline)
        is LinkState.Connecting -> uiText(R.string.watch_connecting)
        is LinkState.Handshaking -> uiText(R.string.watch_find_core)
        is LinkState.Ready -> if (status.peer.watchControls) uiText(R.string.watch_waiting_core) else uiText(R.string.watch_readonly)
        is LinkState.Down -> uiText(R.string.watch_disconnected)
        is LinkState.Failed -> uiText(R.string.watch_connection_failed)
    }

    private fun label(snapshot: WatchSnapshot): String = when {
        snapshot.connected -> uiText(R.string.watch_core_connected)
        snapshot.currentChannel != "core" -> uiText(R.string.watch_channel_offline)
        else -> uiText(R.string.watch_gateway_offline)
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
                val confirmed = snapshot.uiLanguage?.let(UiLanguages::normalizedTag)
                if (confirmed != null) acceptLanguage(confirmed, snapshot.resolvedUiLanguage)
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
                    linkLabel = label(snapshot),
                    draft = if (changed) "" else old.draft, notice = if (changed) "" else model.value.notice, pending = request != null, previousSend = receipt.reviewRequired)
                flushLanguage()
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
                    notice = resultText(result))
                if (active.kind == WatchWire.UI_LANGUAGE && !result.ok && language.value == active.value) {
                    languagePrefs.edit { remove("pending") }
                    old.snapshot?.let { snapshot ->
                        snapshot.uiLanguage?.let(UiLanguages::normalizedTag)?.let { applyLanguage(it, snapshot.resolvedUiLanguage) }
                    }
                }
                flushLanguage()
            }
            SurfaceTypes.HUD_DOCUMENT -> if (!ready.peer.watchControls) {
                val document = runCatching { HudDocumentJson.decode(frame.body.toString()) }.getOrNull() ?: return
                model.value = old.copy(legacyMessages = legacyMessages(document.root), linkLabel = label(ready))
            }
        }
    }

    fun chooseLanguage(tag: String) {
        val choice = UiLanguages.normalizedTag(tag) ?: return
        languagePrefs.edit { putString("tag", choice); putBoolean("pending", true) }
        applyLanguage(choice)
        lastLanguageAttempt = null
        flushLanguage()
    }

    private fun applyLanguage(tag: String, resolved: String? = null) {
        val rendering = if (tag.isEmpty()) resolved?.let(UiLanguages::normalizedTag).orEmpty() else tag
        if (language.value == tag && renderingLanguage.value == rendering) return
        language.value = tag
        renderingLanguage.value = rendering
        val s = model.value
        val snapshot = s.snapshot
        val currentLabel = if (!s.current || snapshot == null) label(link.state.value) else label(snapshot)
        model.value = s.copy(linkLabel = currentLabel, notice = "")
    }

    private fun acceptLanguage(confirmed: String, resolved: String?) {
        val pending = languagePrefs.getBoolean("pending", false)
        if (pending && language.value != confirmed) return
        if (pending || language.value != confirmed) {
            languagePrefs.edit { putString("tag", confirmed); remove("pending") }
        }
        lastLanguageAttempt = null
        applyLanguage(confirmed, resolved)
    }

    private fun flushLanguage() {
        if (!languagePrefs.getBoolean("pending", false)) return
        val current = model.value
        val snapshot = current.snapshot ?: return
        if (!current.can(WatchWire.UI_LANGUAGE) || snapshot.uiLanguage == null) return
        val attempt = snapshot.context to language.value
        if (lastLanguageAttempt == attempt) return
        lastLanguageAttempt = attempt
        send(snapshot.context, WatchWire.UI_LANGUAGE, language.value)
    }

    private fun resultText(result: WatchResult): String {
        val id = when (result.messageCode) {
            "core_failed" -> R.string.watch_core_failed
            "context_changed" -> R.string.watch_context_changed
            "live_running" -> R.string.watch_live_running
            "live_ended" -> R.string.watch_live_ended
            "action_now_unavailable" -> R.string.watch_action_now_unavailable
            "channel_unavailable" -> R.string.watch_channel_unavailable
            "unknown_output" -> R.string.watch_unknown_output
            "model_requested" -> R.string.watch_model_requested
            "live_starting" -> R.string.watch_live_starting
            "stop_requested" -> R.string.watch_stop_requested
            "sent_bridge" -> R.string.watch_sent_bridge
            "sent" -> R.string.watch_sent
            "applied" -> R.string.watch_applied
            else -> return result.message.ifBlank { uiText(if (result.ok) R.string.watch_confirmed else R.string.watch_refused) }
        }
        return uiText(id)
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
            note(uiText(R.string.watch_session_not_ready))
            return null
        }
        val ticket = recognizer.open(target)
        note(if (ticket == null) uiText(R.string.watch_dictation_open) else "")
        return ticket
    }

    fun finishDictation(token: String, text: String?, problem: String? = null) {
        val started = recognizer.consume(token, target()) ?: return
        if (!model.value.can(WatchWire.SEND)) {
            note(uiText(R.string.watch_dictation_discarded))
            return
        }
        val words = text?.trim().orEmpty()
        if (words.isEmpty()) {
            note(problem ?: uiText(R.string.watch_no_text))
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
            note(uiText(R.string.watch_action_unavailable))
            return
        }
        if (kind == WatchWire.SEND && (draftOwner != target || value.isBlank() || value != old.draft)) {
            note(uiText(R.string.watch_restart_dictation))
            return
        }
        fun write(action: WatchAction) =
            link.send(WatchWire.ACTION, ProtocolJson.codec.encodeToJsonElement(WatchAction.serializer(), action))
        val action = if (kind == WatchWire.SEND) receipt.dispatch(context, value, ::write)
            else WatchAction(UUID.randomUUID().toString(), context, kind, value).takeIf(::write)
        if (action == null) {
            if (kind == WatchWire.UI_LANGUAGE) lastLanguageAttempt = null
            note(uiText(R.string.watch_check_history))
            return
        }
        request = action
        model.value = old.copy(pending = true, notice = uiText(R.string.watch_pending))
        waiting?.cancel()
        waiting = scope.launch {
            delay(15_000)
            if (request?.id == action.id) {
                request = null
                if (action.kind == WatchWire.UI_LANGUAGE) lastLanguageAttempt = null
                verifyPeer()
                model.value = model.value.copy(pending = false, notice = uiText(R.string.watch_unconfirmed))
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
