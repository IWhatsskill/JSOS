package com.jsos.phone.hud

import com.jsos.core.openclaw.presentedText
import com.jsos.phone.R
import com.jsos.core.hud.document.Emphasis
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudDocumentJson
import com.jsos.core.hud.document.HudDocumentLimits
import com.jsos.core.hud.document.HudWork
import com.jsos.core.hud.document.HudWorkMode
import com.jsos.phone.ui.label
import com.jsos.core.openclaw.WorkKind
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudNode
import com.jsos.core.hud.document.HudPatch
import com.jsos.core.hud.document.HudPatchJson
import com.jsos.core.hud.document.HudValidation
import com.jsos.core.hud.document.HudNavigation
import com.jsos.core.hud.document.HudWeather
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.ListRow
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.MenuItem
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.MessageKind
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.hud.document.TextBlock
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.hud.document.ViewPosition
import com.jsos.core.hud.document.ViewSize
import com.jsos.core.hud.document.validate
import com.jsos.core.openclaw.AgentActivity
import com.jsos.core.openclaw.ChatMessage
import com.jsos.core.openclaw.answerIndex
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.phone.core.AttachmentOwner
import com.jsos.core.openclaw.Role
import com.jsos.core.openclaw.SessionInfo
import com.jsos.core.openclaw.SessionNames
import com.jsos.design.phone.components.MarkdownLite
import com.jsos.core.hud.document.isVoicePinnableChat
import com.jsos.core.hud.document.offersDirectChatPhoto
import com.jsos.core.hud.document.handoffPanel
import com.jsos.core.protocol.HudInputKinds
import com.jsos.core.protocol.HudPromptTarget
import com.jsos.extension.phone.ChatHandoff
import com.jsos.extension.phone.HandoffPage
import com.jsos.core.hud.document.HudChatHeader
import com.jsos.core.hud.document.HudCompanionPhase
import com.jsos.extension.phone.ExtensionHudApp
import com.jsos.extension.phone.ExtensionHudView
import com.jsos.phone.ui.FeedSnapshot
import com.jsos.phone.ui.LinkSnapshot
import com.jsos.phone.ui.clockTime
import com.jsos.phone.ui.feedSnapshots
import com.jsos.phone.ui.linkSnapshots
import com.jsos.phone.ui.sessionDisplayName
import com.jsos.phone.ui.withoutHidden
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import com.jsos.phone.tts.HudQueuedReading
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** The visible conversation that owns a reply currently playing through TTS. */
sealed interface HudReadingSource {
    data class Chat(val sessionKey: String) : HudReadingSource
    data class Extension(val id: String) : HudReadingSource
}

/**
 * Core's projection of the conversation for the glasses, laid out as JSOS 2.x lays out its HUD:
 * the top strip, the conversation, the input row with waiting photos, the menu row while the
 * wearer is in it, and the lists (sessions, options, commands, ...) over everything. Whenever the
 * feed, the gateway link, the glasses link or the focus changes (debounced, so streaming deltas do
 * not flood the Bluetooth link), the state becomes one revisioned `HudDocument` and goes out while
 * the glasses are linked. The HUD only renders it; [focus] is Core's, the router moves it.
 */
class HudProjection(
    private val client: OpenClawClient,
    private val peer: Flow<String?>,
    /** True while a voice call runs; the surfaces keep their screen on for it. */
    private val talking: Flow<Boolean> = flowOf(false),
    /** The latest spoken line while a call runs, as "you" or the agent said it. */
    private val spoken: Flow<Pair<String, String>?> = flowOf(null),
    /** A short word from Core itself ("Live Talk failed: ..."); shown below the conversation. */
    private val notice: Flow<String?> = flowOf(null),
    /** Previews of the photos waiting to be sent (base64 JPEG, may be empty strings). */
    private val staged: Flow<List<String>> = flowOf(emptyList()),
    /** Text dictated from the glasses for the next message, and whether the phone is listening. */
    private val dictation: Flow<HudDictation> = flowOf(HudDictation()),
    /** Previews of photos sent with a message, by message id (2.x shows them on the message). */
    private val photoNotes: Flow<Map<String, List<String>>> = flowOf(emptyMap()),
    /** How the wearer wants it drawn; the watch keeps the default. */
    private val display: Flow<HudDisplay> = flowOf(HudDisplay()),
    /** Sessions hidden on the phone; the lists on the surface leave them out too. */
    private val hidden: Flow<Set<String>> = flowOf(emptySet()),
    /** What the menu shows; null for a surface without a menu (the watch). */
    private val menu: Flow<HudMenuState>? = null,
    /** Extensions' views, each a box on the menu (private overlay builds); none in the public build. */
    private val apps: Flow<List<ExtensionHudApp>> = flowOf(emptyList()),
    /** The approval and question cards (2.x); they stand over everything on a surface with a menu. */
    private val prompts: HudPrompts? = null,
    private val menuIdleMs: Long = MENU_IDLE_MS,
    private val send: (HudDocument) -> Boolean,
    /** Sends a document as the change from the last one; null for a surface that only takes whole ones. */
    private val sendPatch: ((HudPatch) -> Boolean)? = null,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val debounceMs: Long = DEBOUNCE_MS,
    private val maxMessages: Int = MAX_MESSAGES,
    private val maxCharsOlder: Int = MAX_CHARS_OLDER,
    private val maxCharsLatest: Int = MAX_CHARS_LATEST,
    private val name: String = "hud",
    private val log: (String) -> Unit = {},
    /** Full lowercase model references hidden on the phone. */
    private val hiddenModels: Flow<Set<String>> = flowOf(emptySet()),
    private val displayedSessions: StateFlow<List<SessionInfo>> = client.sessions,
    private val reading: Flow<HudReadingSource?> = flowOf(null),
    private val queuedReading: Flow<HudQueuedReading?> = flowOf(null),
    /** Phone-owned spoken words only. They never add glass-side SEND / CLEAR actions. */
    private val phoneDictation: StateFlow<HudPhoneDictationLine?>? = null,
    private val weather: Flow<HudWeather?> = flowOf(null),
    private val weatherEnabled: Flow<Boolean> = flowOf(false),
    private val navigation: Flow<MapsRoute> = flowOf(MapsRoute()),
    private val onPhotoViewChanged: (String?) -> Unit = {},
    private val onLeaveConversation: () -> Unit = {},
    private val failedInputs: Flow<Map<AttachmentOwner, StagedInput>> = flowOf(emptyMap()),
    private val microphoneTurns: Flow<MeterTurn?> = flowOf(null),
    private val companionLive: Flow<HudLiveVoice?> = flowOf(null),
    private val liveInputLevel: (() -> Float)? = null,
    private val playout: Flow<HudPlayoutTurns> = flowOf(HudPlayoutTurns()),
    private val outputLevel: ((AttachmentOwner, HudReadingSource?, Long) -> Float)? = null,
    private val workSupported: () -> Boolean = { false },
) {
    private data class FeedEdge(val activity: AgentActivity, val listening: Boolean)

    private var microphoneTurn: MeterTurn? = null
    private var liveVoice: HudLiveVoice? = null
    private val liveInputMeter = HudVoiceMeter(scope)
    private val outputMeter = HudVoiceMeter(scope)
    private var playing = HudPlayoutTurns()

    internal fun liveAudioSample(turn: Long, now: Long) =
        liveInputMeter.sample(turn, now) ?: outputMeter.sample(turn, now)
    private var revision = 0L
    private var lastRoot: Panel? = null
    private var lastView: HudView? = null
    private var view = HudDisplay()
    private var currentWeather: HudWeather? = null
    private var showWeather = false
    private var currentNavigation = MapsRoute()

    /** How many entries the wearer scrolled back; 0 means the newest are on screen. */
    private var offset = 0
    private data class PickerVisibility(
        val sessionKeys: Set<String> = emptySet(),
        val modelRefs: Set<String> = emptySet(),
        val hiddenSessions: List<SessionInfo> = emptyList(),
    )

    private var latest: Pair<LinkSnapshot, FeedSnapshot>? = null
    private var pickerVisibility = PickerVisibility()
    private var lastPeer: String? = null
    private data class StartupChat(val peer: String, val input: Long, var handled: Boolean = false)
    private var startupChat: StartupChat? = null
    private var liveCall = false
    private var readingSource: HudReadingSource? = null
    private var queuedReply: HudQueuedReading? = null
    private var spokenLine: Pair<String, String>? = null
    private var noticeLine: String? = null
    private var previews: List<String> = emptyList()
    private var menuState: HudMenuState? = null
    private var menuIdle: Job? = null

    /** Where the wearer's gestures go right now; see [HudFocus]. */
    var focus: HudFocus = HudFocus.Content
        private set

    private var typed = HudDictation()
    private var photosOnMessages: Map<String, List<String>> = emptyMap()

    /** 2.x: the input row stands while photos or dictated text wait, or the phone listens. */
    private var failedByOwner: Map<AttachmentOwner, StagedInput> = emptyMap()
    private val hasLiveInput: Boolean get() = previews.isNotEmpty() || typed.text.isNotBlank() || typed.listening
    private val failedInput: StagedInput? get() {
        if (openApp != null || hasLiveInput || failedByOwner.isEmpty()) return null
        val link = latest?.first ?: return null
        val gateway = link.gatewayFingerprint ?: return null
        val session = link.sessionKey ?: OpenClawClient.MAIN_SESSION
        if (client.currentGatewayFingerprint != gateway || (client.currentSessionKey.value ?: OpenClawClient.MAIN_SESSION) != session) return null
        return failedByOwner[AttachmentOwner(gateway, session)]
    }

    private val hasInputRow: Boolean get() = hasLiveInput || failedInput != null
    val stagedInput: StagedInput get() = failedInput ?: StagedInput(
        previews.size, trim(typed.text, HudDocumentLimits.MAX_TEXT_CHARS - 1, keepTail = true), listening = typed.listening,
        thumbnails = previews.takeIf { photos -> photos.all { it.isNotEmpty() } }.orEmpty(),
    )

    /** ASK selects the finalized draft now, even if its flow is still delivering the last partial. */
    fun focusSend(draft: HudDictation = typed) {
        typed = draft
        val row = stagedInput
        if (hasMenu && row.canSend) focusOn(HudFocus.Input(row.entryIndex))
    }

    @OptIn(FlowPreview::class)
    fun start() {
        scope.launch {
            var previousEdge: FeedEdge? = null
            val links =
                combine(client.linkSnapshots(displayedSessions), hidden, hiddenModels) { link, sessionKeys, modelRefs ->
                    val visibility =
                        if (hasMenu) {
                            PickerVisibility(
                                sessionKeys,
                                modelRefs,
                                link.sessions.filter {
                                    it.key in sessionKeys &&
                                        (it.key == link.sessionKey || SessionNames.shouldShowInPicker(it))
                                },
                            )
                        } else {
                            PickerVisibility()
                        }
                    link.withoutHidden(sessionKeys) to visibility
                }
            val streamCadence = HudStreamCadence(debounceMs)
            combine(
                combine(links, client.feedSnapshots(), peer, ::Triple),
                combine(talking, spoken, dictation, ::Triple),
                combine(combine(notice, photoNotes, ::Pair), staged, display, phoneDictation ?: flowOf(null)) { notices, photos, drawn, _ ->
                    Triple(notices, photos, drawn)
                },
                menu ?: flowOf(null),
            ) { (linkAndVisibility, feed, peerSession), (live, line, dictated), (noteAndPhotos, photos, drawn), state ->
                val (note, sentPhotos) = noteAndPhotos
                photosOnMessages = sentPhotos
                // Before the debounce, so a short run still ends in DONE.
                noteActivity(feed.activity)
                if (hasMenu && drawn.menuStyle != view.menuStyle) {
                    menuIdle?.cancel()
                    if (HudMenuStyles.hasCarousel(drawn.menuStyle)) {
                        detachApp()
                        lastLauncher = HudFocus.Apps()
                        focus = HudFocus.Home
                    } else if (focus == HudFocus.Home || focus is HudFocus.Apps) {
                        focus = HudFocus.Content
                    }
                }
                view = drawn
                typed = dictated
                liveCall = live
                spokenLine = line.takeIf { live }
                noticeLine = note?.takeIf { it.isNotBlank() }
                previews = photos
                menuState = state
                settleFocus()
                Triple(linkAndVisibility, feed, peerSession)
            }.debounce { (linkAndVisibility, feed, peerSession) ->
                val link = linkAndVisibility.first
                val displayed = latest?.first
                // Coalesce initial/changed ownership snapshots so the session picker is hydrated.
                // Only a voice/activity transition in the already displayed chat may skip this wait.
                val sameChat = peerSession != null && peerSession == lastPeer && displayed != null &&
                    displayed.gatewayFingerprint == link.gatewayFingerprint && displayed.sessionKey == link.sessionKey &&
                    displayed.connection == link.connection
                val edge = FeedEdge(feed.activity, typed.listening)
                val flush = sameChat && previousEdge != null && previousEdge != edge
                previousEdge = edge
                streamCadence.delayFor(streaming = sameChat && feed.activity == AgentActivity.Writing, flush = flush)
            }
                .collect { (linkAndVisibility, feed, peerSession) ->
                    streamCadence.published()
                    val (link, visibility) = linkAndVisibility
                    latest = link to feed
                    pickerVisibility = visibility
                    val origin = noticeReturn
                    if (origin != null && (peerSession != origin.peer || origin.selection != client.selectionStamp)) {
                        detachApp()
                        offset = 0
                        lastLauncher = HudFocus.Apps()
                        focus = HudFocus.Content
                    }
                    if (link.sessionKey != backlogSession || link.gatewayFingerprint != replyGateway || peerSession != lastPeer) {
                        replyGateway = link.gatewayFingerprint
                        resetHistoryWindow()
                        backlogSession = link.sessionKey
                    } else if (historyTail != null && feed.messages.none { it.id == historyTail }) {
                        resetHistoryWindow()
                    }
                    if (peerSession == null) {
                        liveInputMeter.bind(null)
                        outputMeter.bind(null)
                        lastRoot = null
                        lastView = null
                        lastPeer = null
                        return@collect
                    }
                    // A surface that restarted has an empty screen and does not know it: send again.
                    if (peerSession != lastPeer) {
                        liveInputMeter.bind(null)
                        outputMeter.bind(null)
                        lastPeer = peerSession
                        lastRoot = null
                        lastView = null
                        // A restarted surface counts its inputs from one again and has no document.
                        input = 0
                        lastInput = 0
                        lastDocument = null
                    }
                    applyStartupChat(peerSession)
                    publish(link, feed)
                }
        }
        if (hasMenu) scope.launch {
            client.agentCatalog.collect {
                // Only a delivered gateway chat card can gain a new agent label.
                val shown = lastDocument?.view
                if (openApp == null && lastPeer != null && shown?.companion != null &&
                    HudLayouts.isRokidConversation(shown.layout)) republish()
            }
        }
        if (hasMenu) scope.launch {
            companionLive.collect { voice ->
                if (voice != liveVoice) {
                    liveVoice = voice
                    if (lastPeer != null) republish()
                }
            }
        }
        if (hasMenu) scope.launch {
            microphoneTurns.collect { turn ->
                if (turn != microphoneTurn) {
                    microphoneTurn = turn
                    if (lastPeer != null) republish()
                }
            }
        }
        if (hasMenu) scope.launch {
            failedInputs.collect { drafts ->
                if (drafts != failedByOwner) {
                    failedByOwner = drafts
                    settleFocus()
                    if (lastPeer != null) republish()
                }
            }
        }
        if (hasMenu) scope.launch {
            combine(weather, navigation, weatherEnabled, ::Triple).collect { (forecast, guidance, enabled) ->
                showWeather = enabled
                currentWeather = forecast.takeIf { enabled }
                currentNavigation = guidance
                if (lastPeer != null) republish()
            }
        }
        // Playout edges must not wait behind the debounce for streamed chat text.
        if (hasMenu) scope.launch {
            combine(reading, queuedReading, playout, ::Triple).collect { (source, queued, turns) ->
                if (readingSource != source || queuedReply != queued || playing != turns) {
                    playing = turns
                    readingSource = source
                    queuedReply = queued
                    if (lastPeer != null) republish()
                }
            }
        }
        scope.launch {
            apps.collect { registered ->
                if (hudApps != registered) {
                    hudApps = registered
                    if (rokidMenu && (focus == HudFocus.Home || focus is HudFocus.Apps) && lastPeer != null) republish()
                }
            }
        }
        if (hasMenu) prompts?.let { cards -> scope.launch { cards.changes.collect { republish() } } }
    }

    // ---- an installed extension's HUD view ----

    private var hudApps: List<ExtensionHudApp> = emptyList()
    private var appWatch: Job? = null
    private var deliveredAppView: ExtensionHudView? = null
    private var deliveredChatOwner: AttachmentOwner? = null

    /** The extension view open on the glasses, or null for the conversation. */
    var openApp: ExtensionHudApp? = null
        private set

    /** The list of the open view on screen, by the box that opened it. */
    private data class NoticeReturn(
        val id: String,
        val peer: String,
        val selection: String,
        val offset: Int,
        val launcher: HudFocus.Apps,
    )

    private var noticeReturn: NoticeReturn? = null
    private var appList: String? = null
    private val appListParents = ArrayDeque<Pair<String, Int>>()
    private val currentAppList get() = openApp?.view?.value?.lists?.get(appList)

    /** Null leaves an unknown name to the native launcher. Matching never invokes a menu action. */
    fun openNamedView(name: String): Boolean? {
        data class Target(val names: List<String>, val unique: Boolean = true, val open: () -> Unit)
        val choices = buildList {
            add(Target(listOf("Chat", "JSOS Chat"), open = ::showChat))
            add(Target(listOf("Home", "Startseite")) { if (rokidMenu) showHome() else toContent() })
            add(Target(listOf("Apps", "Karussell", "Menü", "Menue")) { if (rokidMenu) showApps() else openMenu() })
            fun list(which: HudList, vararg labels: String) {
                add(Target(labels.toList()) { openList(which) })
            }
            list(HudList.OPTIONS, "Einstellungen", "Optionen")
            list(HudList.SESSIONS, "Sitzungen", "Sessions")
            list(HudList.COMMANDS, "Befehle")
            list(HudList.MODELS, "Modelle")
            list(HudList.DISPLAY, "Anzeige", "Display")
            list(HudList.RING, "Ring Tools", "Ring Werkzeuge")
            list(HudList.AR, "AR Tools", "AR Werkzeuge")
            if (menuState?.measurementsAvailable == true) list(HudList.MEASUREMENTS, "Messwerte")
            val registrations = hudApps.groupingBy { it.id }.eachCount()
            hudApps.forEach { app -> add(Target(app.voiceNames(), registrations[app.id] == 1) { openApp(app.id) }) }
        }
        val matches = matchingVoiceTargets(name, choices, compact = true) { it.names }
        val choice = matches.singleOrNull() ?: return if (matches.isEmpty()) null else false
        if (!choice.unique) return false
        choice.open()
        return true
    }

    internal fun selectVoiceSlot(appName: String, slotName: String): Pair<Boolean, String> {
        val matches = matchingVoiceTargets(appName, hudApps, compact = true, names = ExtensionHudApp::voiceNames)
        val app = matches.singleOrNull() ?: return false to if (matches.isEmpty()) ui(R.string.hint_unavailable, "Diese JSOS-App ist nicht verfügbar.")
            else ui(R.string.hint_name_conflict, "Dieser App-Name ist nicht eindeutig.")
        if (hudApps.count { it.id == app.id } != 1) return false to ui(R.string.hint_name_conflict, "Dieser App-Name ist nicht eindeutig.")
        val result = app.selectVoiceSlot(slotName) ?: return false to ui(R.string.hint_no_slot, "Diese App bietet keine Slotwahl an.")
        if (result.first) openApp(app.id)
        return result
    }

    internal fun openVoiceSession(name: String, hidden: Set<String>, displayedName: (SessionInfo) -> String): Pair<Boolean, String> {
        if (client.connectionState.value !is ConnectionState.Connected) return false to ui(R.string.hint_gateway_off, "Gateway nicht verbunden.")
        val stamp = client.selectionStamp
        val gateway = client.currentGatewayFingerprint ?: return false to ui(R.string.hint_gateway_off, "Gateway nicht verbunden.")
        val matches = matchingVoiceSessions(name, client.sessions.value, client.currentSessionKey.value, hidden, displayedName)
        val target = matches.singleOrNull() ?: return false to if (matches.isEmpty()) ui(R.string.hint_name_session, "Keine sichtbare Sitzung mit diesem Namen.")
            else ui(R.string.hint_session_conflict, "Dieser Sitzungsname ist nicht eindeutig.")
        if (client.selectionStamp != stamp) return false to ui(R.string.hint_changed, "Die Sitzung hat inzwischen gewechselt.")
        if (client.currentSessionKey.value != target.key)
            client.switchSession(target.key, expectedSelection = stamp)
        if (client.currentGatewayFingerprint != gateway || client.currentSessionKey.value != target.key ||
            client.connectionState.value !is ConnectionState.Connected) return false to ui(R.string.hint_changed, "Die Sitzung hat inzwischen gewechselt.")
        showChat()
        return true to ui(R.string.hint_opened, "Sitzung geöffnet") + " · " + displayedName(target)
    }

    internal fun showingPrompt(): Boolean = prompts?.currentPage() != null

    internal fun acceptsDirectPhoto(peer: String, requestedWindow: Long, number: Long): Boolean =
        number > input && noticeWindow(peer) == requestedWindow &&
            lastDocument?.offersDirectChatPhoto() == true && deliveredPhotoSelection == client.selectionStamp

    internal fun visiblePinWindow(peer: String): Long? {
        val doc = lastDocument ?: return null
        val active = AttachmentOwner(client.currentGatewayFingerprint.orEmpty(),
            client.currentSessionKey.value ?: OpenClawClient.MAIN_SESSION, openApp?.id)
        val chatFocus = focus == HudFocus.Content || focus is HudFocus.Input
        return doc.view.windowId.takeIf {
            it > 0 && lastPeer == peer && chatFocus && !showingPrompt() && stagedInput.photos == 0 &&
                deliveredChatOwner == active && it == windowId && doc.isVoicePinnableChat()
        }
    }

    /** The visible extension window that owns a new glasses dictation. */
    internal fun extensionDictationWindow(appId: String, peer: String): Long? {
        val document = lastDocument ?: return null
        return document.view.windowId.takeIf {
            it > 0 && it == windowId && peer == lastPeer && !showingPrompt() &&
                openApp?.id == appId && lastWindow?.let { it.type == "app" && it.owner == appId } == true
        }
    }

    /** The currently delivered chat is the only window that may own an interactive notice. */
    internal fun noticeWindow(peer: String): Long? {
        val doc = lastDocument ?: return null
        val owner = AttachmentOwner(
            client.currentGatewayFingerprint.orEmpty(),
            client.currentSessionKey.value ?: OpenClawClient.MAIN_SESSION,
        )
        return doc.view.windowId.takeIf {
            it > 0 && it == windowId && peer == lastPeer && deliveredChatOwner == owner &&
                focus == HudFocus.Content && openApp == null && !showingPrompt() && !hasLiveInput &&
                doc.view.companion != HudCompanionPhase.LISTENING && doc.view.companion != HudCompanionPhase.SPEAKING
        }
    }

    internal fun openNoticeApp(
        appId: String,
        noticeId: String,
        peer: String,
        expectedWindow: Long,
        prepare: () -> Boolean,
    ): Boolean {
        if (noticeWindow(peer) != expectedWindow) return false
        val app = hudApps.singleOrNull { it.id == appId } ?: return false
        val origin = NoticeReturn(noticeId, peer, client.selectionStamp, offset, lastLauncher)
        if (!prepare() || noticeWindow(peer) != expectedWindow || client.selectionStamp != origin.selection) return false
        enterApp(app, origin)
        return true
    }

    /** Opens the view [id] in place of the conversation. */
    fun openApp(id: String) {
        val app = hudApps.firstOrNull { it.id == id } ?: return
        enterApp(app)
    }

    @OptIn(FlowPreview::class)
    private fun enterApp(app: ExtensionHudApp, origin: NoticeReturn? = null) {
        onLeaveConversation()
        noticeReturn = origin
        openApp = app
        onPhotoViewChanged(app.id)
        if (rokidMenu && origin == null) lastLauncher = HudFocus.Apps(HudAction.APP, app.id)
        appWatch?.cancel()
        deliveredAppView = null
        focusOn(HudFocus.Content)
        val firstSent = deliveredAppView
        appWatch =
            scope.launch {
                var old: HudCompanionPhase? = null
                var wasStreaming = false
                val streamCadence = HudStreamCadence(debounceMs)
                // Publish the first changed snapshot and the end of the stream immediately.
                app.view.dropWhile { it === firstSent }.debounce { next ->
                    val phase = next.displayedVoicePhase()
                    val streaming = next.busy || next.entries.any { it.streaming }
                    val flush = phase != old || streaming != wasStreaming
                    old = phase
                    wasStreaming = streaming
                    streamCadence.delayFor(streaming, flush)
                }.collect {
                    streamCadence.published()
                    if (openApp === app) republish()
                }
            }
        log("$name view ${app.id} open")
    }

    /** Back to the conversation (the view's JSOS box), onto the view's box in the menu. */
    fun closeApp() {
        val app = openApp ?: return
        if (returnToNoticeChat()) return
        detachApp()
        log("$name view ${app.id} closed")
        if (rokidMenu) showApps() else openMenu(boxes().indexOfFirst { it.action == HudAction.APP && it.value == app.id }.coerceAtLeast(0))
    }

    internal fun returnToNoticeChat(): Boolean {
        val origin = noticeReturn ?: return false
        val sameChat = origin.peer == lastPeer && origin.selection == client.selectionStamp
        detachApp()
        offset = if (sameChat) origin.offset else 0
        lastLauncher = if (sameChat) origin.launcher else HudFocus.Apps()
        focusOn(HudFocus.Content)
        return true
    }

    private fun detachApp() {
        if (openApp != null) onLeaveConversation()
        clearChatHandoff()
        noticeReturn = null
        appWatch?.cancel()
        appWatch = null
        openApp = null
        onPhotoViewChanged(null)
        appList = null
        appListParents.clear()
    }

    /** Opens the open view's list for its box [action]; false when the view has none for it. */
    fun openAppList(action: String): Boolean {
        val list = openApp?.view?.value?.lists?.get(action) ?: return false
        val current = focus as? HudFocus.List
        val parent = appList
        if (current?.list == HudList.APP && parent != null && parent != action) {
            appListParents.addLast(parent to current.index)
        } else if (current?.list != HudList.APP) {
            appListParents.clear()
        }
        appList = action
        focusOn(HudFocus.List(HudList.APP, list.rows.indexOfFirst { it.mark == "*" }.coerceAtLeast(0)))
        return true
    }

    // ---- the conversation ----

    /**
     * One entry back in time; false when the oldest entry is already on screen. The glasses scroll
     * their conversation themselves and only ask when they are at its top: then they get more of
     * it, loaded from the gateway when the phone has no more.
     */
    fun older(): Boolean =
        when {
            openApp != null -> false
            hasMenu -> moreConversation()
            else -> moveTo(offset + 1)
        }

    /** Entries the glasses asked for beyond [CONVERSATION_ENTRIES]; back to none with a new session. */
    private var replyPage = 0
    private var olderReplyPage = false
    private var replyGateway: String? = null
    private var backlog = 0
    private var backlogSession: String? = null

    // Freeze the visible tail while browsing. Only IDs for earlier wire windows survive a page turn.
    private data class HistoryBlock(val tail: String, val extra: Int, val part: Int, val depth: Int)
    private val returnBlocks = ArrayDeque<HistoryBlock>()
    private var historyTail: String? = null
    private var blockDepth = 0
    private var olderJob: Job? = null

    private fun resetHistoryWindow() {
        olderJob?.cancel()
        olderJob = null
        loading = false
        historyStart = false
        historyTail = null
        returnBlocks.clear()
        blockDepth = 0
        replyPage = 0
        olderReplyPage = false
        backlog = 0
    }

    private fun expandHistory(all: List<ChatMessage>) {
        val carried = conversation(all)
        val first = carried.firstOrNull() ?: return
        val index = all.indexOfFirst { it.id == first.id }
        if (index <= 0) return
        if (backlog < MAX_BACKLOG) {
            backlog += BACKLOG_STEP
        } else {
            // Keep each HUD document bounded. A previous block ends just before this one.
            returnBlocks.addLast(HistoryBlock(carried.last().id, backlog, replyPage, blockDepth))
            blockDepth += replyPage + 1
            replyPage = 0
            olderReplyPage = false
            backlog = 0
            historyTail = all[index - 1].id
        }
    }

    private fun moreConversation(): Boolean {
        val (link, feed) = latest ?: return false
        if (loading) return true
        val all = shown(feed)
        if (historyTail == null) historyTail = all.lastOrNull()?.id
        if (olderReplyPage) {
            replyPage++
        } else if (conversation(all).firstOrNull()?.id != all.firstOrNull()?.id) {
            expandHistory(all)
        } else if (!client.hasOlderHistory.value) {
            historyStart = true
        } else {
            loading = true
            val selection = client.selectionStamp
            val peer = lastPeer
            val anchor = all.firstOrNull()?.id
            olderJob = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    // Hidden user turns and tool-only pages must not strand the ring at a false start.
                    for (attempt in 1..12) {
                        val more = client.loadMoreHistory()
                        if (selection != client.selectionStamp || peer != lastPeer) return@launch
                        val fresh = latest?.second?.copy(messages = client.messages.value) ?: return@launch
                        val visible = shown(fresh)
                        historyStart = !more.hasMore
                        if (visible.firstOrNull()?.id != anchor) {
                            if (historyTail == null) historyTail = visible.lastOrNull()?.id
                            // A partial block can grow just by loading. Never skip its new prefix.
                            if (conversation(visible).firstOrNull()?.id == anchor) expandHistory(visible)
                            latest = (latest?.first ?: link) to fresh
                            break
                        }
                        if (!more.hasMore || more.prepended == 0) break
                    }
                } finally {
                    if (olderJob === kotlin.coroutines.coroutineContext[Job]) {
                        loading = false
                        olderJob = null
                        republish()
                    }
                }
            }
            publish(link, feed)
            olderJob?.start()
            return true
        }
        publish(link, feed)
        return true
    }

    /** True while older history loads for the glasses (2.x LOAD). */
    private var loading = false

    /** The gateway has no older history for this session: the conversation's start is marked (2.x). */
    private var historyStart = false

    /** 2.x DONE: a reply just finished; the strip says so for a moment. */
    private var done = false
    private var lastActivity: AgentActivity? = null
    private var doneTimer: Job? = null

    private fun noteActivity(activity: AgentActivity) {
        val finished = lastActivity != null && lastActivity != AgentActivity.Ready && activity == AgentActivity.Ready
        lastActivity = activity
        if (!hasMenu) return
        if (finished) {
            done = true
            doneTimer?.cancel()
            doneTimer =
                scope.launch {
                    delay(DONE_MS)
                    done = false
                    republish()
                }
        } else if (activity != AgentActivity.Ready) {
            done = false
        }
    }

    /** Keep the newest entry even if it alone exceeds the budget. Count before trimming Markdown. */
    private fun <T> recentEntries(items: List<T>, count: Int, budget: Int, length: (T) -> Int): List<T> {
        var used = 0
        return items.takeLast(count).asReversed().takeWhile { entry ->
            val first = used == 0
            used += length(entry).coerceAtMost(HudDocumentLimits.MAX_TEXT_CHARS)
            first || used <= budget
        }.asReversed()
    }

    private fun conversation(feed: List<ChatMessage>): List<ChatMessage> {
        val tail = historyTail
        val end = if (tail == null) feed.lastIndex else feed.indexOfLast { it.id == tail }
        val bounded = if (end < 0 || end == feed.lastIndex) feed else feed.subList(0, end + 1)
        return recentEntries(bounded, CONVERSATION_ENTRIES + backlog, CONVERSATION_CHARS + backlog * BACKLOG_CHARS_PER_ENTRY) {
            it.content.length
        }
    }

    /** Return across the exact windows previously shown, then rejoin the live reply. */
    fun newer(): Boolean {
        if (openApp != null || historyTail == null) return moveTo(offset - 1)
        if (replyPage > 0) {
            replyPage--
        } else {
            val block = returnBlocks.removeLastOrNull()
            if (block == null) {
                resetHistoryWindow()
            } else {
                historyTail = block.tail
                backlog = block.extra
                replyPage = block.part
                blockDepth = block.depth
            }
        }
        republish()
        return true
    }

    fun newest(): Boolean {
        if (historyTail == null || openApp != null) return moveTo(0)
        resetHistoryWindow()
        republish()
        return true
    }

    private fun moveTo(target: Int): Boolean {
        val (link, feed) = latest ?: return false
        val hidden = (shown(feed).size - entries()).coerceAtLeast(0)
        val next = target.coerceIn(0, hidden)
        if (next == offset) return false
        offset = next
        publish(link, feed)
        return true
    }

    // ---- focus (2.x focus areas) ----

    val hasMenu: Boolean get() = menu != null
    val rokidMenu: Boolean get() = hasMenu && HudMenuStyles.hasCarousel(view.menuStyle)
    private val chatToolsSelection: HudChatToolsSelection?
        get() {
            if (!rokidMenu || !HudLayouts.isRokidConversation(view.layout) || menuState?.photoAnalysisAvailable != true) return null
            val app = openApp ?: return HudChatToolsSelection(null, client.selectionStamp)
            return app.photoAnalysisContext?.let { HudChatToolsSelection(app.id, it) }
        }
    val chatToolsFocused: Boolean get() = (focus as? HudFocus.Menu)?.chatToolsSelection != null
    private var voiceOnlySelection: HudChatToolsSelection? = null
    val voiceOnly: Boolean get() = voiceOnlySelection?.let { it == chatToolsSelection } == true

    /** Reveal the existing chat in place, including the selected extension and its session. */
    fun revealChatPanel() {
        if (showingPrompt()) return
        voiceOnlySelection = null
        resetHistoryWindow()
        offset = 0
        if (focus == HudFocus.Content) republish() else toContent()
    }

    fun toggleVoiceView() {
        val selection = chatToolsSelection ?: return
        if (!chatToolsFocused || (focus as? HudFocus.Menu)?.chatToolsSelection != selection) return
        voiceOnlySelection = if (voiceOnly) null else selection
        offset = 0
        toContent()
    }

    private var lastLauncher = HudFocus.Apps()

    fun showHome() {
        onLeaveConversation()
        detachApp()
        focusOn(HudFocus.Home)
    }

    fun showApps() {
        onLeaveConversation()
        val cursor = if (focus == HudFocus.Home) HudFocus.Apps(HudAction.CHAT) else lastLauncher
        detachApp()
        focusOn(cursor)
    }

    fun showChat() {
        if (returnToNoticeChat()) return
        selectGatewayChat()
        republish()
    }

    /** Bind an automatic return to one view. A tap, app switch or draft revokes it. */
    internal fun replyWindow(peer: String, targetApp: String?): Pair<Long, Long>? {
        if (!hasMenu || lastPeer != peer || showingPrompt() || liveCall || hasInputRow || voiceOnly || historyTail != null ||
            (focus != HudFocus.Home && focus != HudFocus.Content) ||
            (openApp != null && openApp?.id != targetApp) || openApp?.hasPhoneDraft == true
        ) return null
        return windowId to input
    }

    internal fun openReply(
        peer: String,
        expected: Pair<Long, Long>,
        selection: String,
        key: String?,
        appId: String?,
        conversation: Any?,
    ): Boolean {
        if (client.selectionStamp != selection || replyWindow(peer, appId) != expected) return false
        if (appId != null) {
            val app = hudApps.singleOrNull { it.id == appId } ?: return false
            if (conversation == null || app.replyContext != conversation || app.hasPhoneDraft) return false
            if (openApp !== app) enterApp(app)
        } else {
            if (key == null || key in pickerVisibility.sessionKeys ||
                client.connectionState.value !is ConnectionState.Connected
            ) return false
            val current = client.currentSessionKey.value ?: OpenClawClient.MAIN_SESSION
            if (!client.sameReplySession(key, current)) {
                if (client.agentActivity.value != AgentActivity.Ready || client.localReplyInProgress != null) return false
                val next = client.sessions.value.firstOrNull {
                    client.sameReplySession(key, it.key) && it.key !in pickerVisibility.sessionKeys && SessionNames.shouldShowInPicker(it)
                } ?: return false
                client.switchSession(next.key, expectedSelection = selection)
                if (client.currentSessionKey.value != next.key) return false
                // Do not publish the previous conversation under the new selection.
                selectGatewayChat()
                lastDocument = null
                lastRoot = null
                return true
            }
            selectGatewayChat()
        }
        resetHistoryWindow()
        offset = 0
        lastDocument = null
        lastRoot = null
        republish()
        return true
    }

    /** A launch opens the current gateway chat, even if a temporary app owned the last display. */
    internal fun openStartupChat(peerSession: String, number: Long) {
        if (!hasMenu || number <= 0L) return
        val previous = startupChat
        if (previous?.peer == peerSession && number <= previous.input) {
            // Recover a lost reply without reopening the chat after the wearer has moved on.
            if (previous.handled && number == previous.input && peerSession == lastPeer) resync()
            return
        }
        if (peerSession == lastPeer && number <= input) return
        startupChat = StartupChat(peerSession, number)
        // The hello and input can arrive before projection has processed the first display snapshot.
        // Apply after that snapshot in start(), so the initial menu style cannot take us back Home.
        if (peerSession == lastPeer && applyStartupChat(peerSession)) republish()
    }

    private fun applyStartupChat(peerSession: String): Boolean {
        val request = startupChat?.takeIf { it.peer == peerSession && !it.handled } ?: return false
        request.handled = true
        if (request.input <= input) return false
        received(request.input)
        selectGatewayChat()
        log("hud launch opened gateway chat")
        // The activity may be new even though the same HUD process still owns the link.
        lastDocument = null
        lastRoot = null
        return true
    }

    private fun selectGatewayChat() {
        resetHistoryWindow()
        detachApp()
        lastLauncher = HudFocus.Apps()
        offset = 0
        focus = HudFocus.Content
        menuIdle?.cancel()
        menuIdle = null
    }

    fun launcherAction(): HudMenuEntry? =
        (focus as? HudFocus.Apps)?.let { cursor ->
            val entries = launcherEntries()
            entries[launcherIndex(entries, cursor)]
        }

    private fun launcherIndex(entries: List<HudMenuEntry>, cursor: HudFocus.Apps): Int =
        entries.indexOfFirst { it.action == cursor.action && it.value == cursor.app }.coerceAtLeast(0)

    private fun launcherEntries() = HudMenus.launcherEntries(menuState ?: HudMenuState(), hudApps)

    /**
     * Down from the conversation, as 2.x pushes through: into the input row when photos wait
     * (on SEND), otherwise onto the first menu box. False on a surface without a menu.
     */
    fun enterBelowContent(): Boolean {
        if (!hasMenu) return false
        val index = stagedInput.entryIndex
        if (index >= 0) focusOn(HudFocus.Input(index)) else openBelowMenu()
        return true
    }

    fun openBelowMenu() {
        val selection = chatToolsSelection
        if (selection != null) {
            val tools = chatTools(menuState ?: HudMenuState())
            focusOn(HudFocus.Menu(chatToolsStart(tools), chatToolsSelection = selection))
        }
        else openMenu()
    }

    /** Up from the menu, as 2.x leaves it: into the input row when photos wait, else the conversation. */
    fun leaveMenuUpwards() {
        val index = stagedInput.entryIndex
        if (index >= 0) focusOn(HudFocus.Input(index)) else toContent()
    }

    /** 2.x: a double tap in the menu asks whether to close JSOS on the glasses. */
    fun confirmExit() {
        val menuIndex = (focus as? HudFocus.Menu)?.index ?: 0
        focusOn(HudFocus.Exit(menuIndex))
    }

    fun openMenu(index: Int = 0) {
        if (rokidMenu && openApp == null) showApps()
        else focusOn(HudFocus.Menu(index.coerceIn(0, boxes().lastIndex)))
    }

    /** The menu's pages right now: the conversation's (with the extensions' boxes) or the open view's. */
    private fun pages(): List<List<HudMenuEntry>> {
        val state = menuState ?: HudMenuState()
        val app = openApp
        return when {
            chatToolsFocused -> listOf(chatTools(state))
            app != null -> HudMenus.extensionPages(state, app.view.value.menu, app.supportsChatHandoff)
            else -> HudMenus.pages(state, hudApps.map { HudMenuEntry(HudAction.APP, it.label, it.icon, it.id) })
        }
    }

    private fun boxes(): List<HudMenuEntry> = pages().flatten()

    private fun chatTools(state: HudMenuState) =
        HudMenus.chatTools(state, openApp?.supportsChatHandoff == true,
            regularChat = openApp == null || state.continuousListening, voiceOnly = voiceOnly,
            history = openApp == null && view.workMode != HudWorkMode.OFF)

    private fun chatToolsStart(tools: List<HudMenuEntry>): Int =
        if (menuState?.continuousListening == true) {
            tools.indexOfFirst { it.action == HudAction.CONTINUOUS_LISTEN }.coerceAtLeast(0)
        } else 0

    fun toContent() {
        clearChatHandoff()
        menuIdle?.cancel()
        menuIdle = null
        if (focus == HudFocus.Content) return
        focus = HudFocus.Content
        republish()
    }

    private var chatHandoff: ChatHandoff? = null
    private var handoffWatch: Job? = null
    private var deliveredHandoff: HandoffPage? = null
    private var handoffReturn: HudFocus = HudFocus.Content

    internal fun openChatHandoff() {
        val flow = openApp?.createChatHandoff() ?: return
        clearChatHandoff()
        handoffReturn = focus
        chatHandoff = flow
        focusOn(HudFocus.List(HudList.HANDOFF, 0))
        var previous = flow.page.value
        handoffWatch = scope.launch {
            flow.page.collect { next ->
                if (chatHandoff !== flow || (focus as? HudFocus.List)?.list != HudList.HANDOFF) return@collect
                if (next !== previous) {
                    previous = next
                    focusOn(HudFocus.List(HudList.HANDOFF, 0))
                }
            }
        }
    }

    private fun clearChatHandoff() {
        chatHandoff?.close()
        chatHandoff = null
        handoffWatch?.cancel()
        handoffWatch = null
        deliveredHandoff = null
    }

    internal fun handleChatHandoff(kind: String, target: HudPromptTarget?, coreSession: String?): Boolean {
        val current = (focus as? HudFocus.List)?.takeIf { it.list == HudList.HANDOFF } ?: return false
        val flow = chatHandoff ?: return true
        val page = flow.page.value
        val shown = lastDocument
        if (target == null || coreSession.isNullOrBlank() || target.coreSession != coreSession ||
            shown?.view?.windowId != target.windowId || shown.handoffPanel == null ||
            shown.handoffPanel?.rows?.indexOfFirst { it.selected } != target.row ||
            deliveredHandoff !== page) return true
        when (kind) {
            HudInputKinds.OLDER -> move(-1)
            HudInputKinds.NEWER -> move(1)
            HudInputKinds.NEWEST -> {
                flow.choose(page, current.index)
                if (page !== flow.page.value) focusOn(current.copy(index = 0))
            }
            HudInputKinds.BACK, HudInputKinds.MENU -> {
                if (flow.back()) focusOn(current.copy(index = 0))
                else {
                    val previous = handoffReturn
                    clearChatHandoff()
                    focusOn(previous)
                }
            }
        }
        return true
    }

    /** Opens [list] on its current row (the open session, the model in use), remembering where from. */
    fun openList(
        list: HudList,
        parent: HudList? = null,
    ) {
        val previous = focus
        val historyOrigin = if (list == HudList.WORK_HISTORY) {
            (previous as? HudFocus.Menu)?.takeIf { it.chatToolsSelection != null && ownsChatTools(it) && openApp == null } ?: return
        } else null
        val rows = rows(list)
        val parentFocus = (previous as? HudFocus.List)?.takeIf { it.list == parent }
        val launcherOrigin = if (list.isSettings) (previous as? HudFocus.Apps) ?: parentFocus?.launcherOrigin else null
        val opened = HudFocus.List(
            list, rows.indexOfFirst { it.mark == "*" }.coerceAtLeast(0), parent, parentFocus?.parent, launcherOrigin, historyOrigin,
        )
        focusOn(opened)
        if (list == HudList.MODELS || list == HudList.THINK || list == HudList.FAST) {
            scope.launch {
                if (focus === opened && client.connectionState.value is ConnectionState.Connected) {
                    runCatching { client.refreshModels() }
                }
            }
        }
    }

    /** Back from a list: to the list it came from, or to the menu box that opened it. */
    fun backFromList() {
        val current = focus as? HudFocus.List ?: return
        current.historyOrigin?.let {
            if (ownsChatTools(it) && view.workMode != HudWorkMode.OFF) focusOn(it) else toContent()
            return
        }
        val parent = current.parent
        if (parent != null) {
            val index = rows(parent).indexOfFirst { opens(it) == current.list }.coerceAtLeast(0)
            focusOn(HudFocus.List(parent, index, current.parentOrigin, launcherOrigin = current.launcherOrigin))
            return
        }
        current.launcherOrigin?.let {
            focusOn(it)
            return
        }
        if (current.list == HudList.APP) {
            val lists = openApp?.view?.value?.lists.orEmpty()
            while (appListParents.isNotEmpty()) {
                val (parentAction, parentIndex) = appListParents.removeLast()
                val parentList = lists[parentAction] ?: continue
                appList = parentAction
                focusOn(HudFocus.List(HudList.APP, parentIndex.coerceIn(0, parentList.rows.lastIndex.coerceAtLeast(0))))
                return
            }
            val from = appList
            appList = null
            openMenu(boxes().indexOfFirst { it.action == HudAction.APP_ACTION && it.value == from }.coerceAtLeast(0))
            return
        }
        val box =
            when (current.list) {
                HudList.MEASUREMENTS -> HudAction.MEASUREMENTS
                HudList.SESSIONS -> HudAction.SESSIONS
                HudList.AR -> HudAction.AR_TOOLS
                HudList.COMMANDS -> HudAction.COMMANDS
                else -> HudAction.MORE
            }
        openMenu(boxes().indexOfFirst { it.action == box }.coerceAtLeast(0))
    }

    /** One step on ([step] +1) or back (-1) in the row, menu or list; false at its end. */
    fun move(step: Int): Boolean {
        val next =
            when (val current = focus) {
                HudFocus.Home, HudFocus.Content, is HudFocus.Exit -> return false
                is HudFocus.Apps -> {
                    val entries = launcherEntries()
                    val at = launcherIndex(entries, current)
                    val selected = entries[(at + step).mod(entries.size)]
                    HudFocus.Apps(selected.action, selected.value)
                }
                is HudFocus.Input -> HudFocus.Input((current.index + step).coerceIn(0, stagedInput.lastIndex))
                is HudFocus.Menu -> current.copy(index = (current.index + step).coerceIn(0, boxes().lastIndex))
                is HudFocus.List -> {
                    val last = (rows(current.list).size - 1).coerceAtLeast(0)
                    current.copy(index = (current.index + step).coerceIn(0, last))
                }
            }
        if (next == focus) {
            armIdle()
            return false
        }
        focusOn(next)
        return true
    }

    /** The selected menu box, or null outside the menu. */
    fun menuAction(): HudMenuEntry? {
        val current = focus as? HudFocus.Menu ?: return null
        if (current.chatToolsSelection != null && !ownsChatTools(current)) return null
        return boxes().getOrNull(current.index)
    }

    private fun ownsChatTools(menu: HudFocus.Menu): Boolean =
        menu.chatToolsSelection == chatToolsSelection

    /** The selected list row, or null outside a list. */
    fun selectedRow(): HudRow? = (focus as? HudFocus.List)?.let { rows(it.list).getOrNull(it.index) }

    /** The list a row opens, if it opens one: the OPTIONS rows lead into their sub-lists. */
    fun opens(row: HudRow): HudList? =
        when (row.action) {
            HudAction.AR_TOOLS -> HudList.AR
            HudAction.DISPLAY -> HudList.DISPLAY
            HudAction.CHAT_SETTINGS -> HudList.CHAT_SETTINGS
            HudAction.AUDIO_SETTINGS -> HudList.AUDIO_SETTINGS
            HudAction.LANGUAGE -> HudList.LANGUAGE
            HudAction.RING_TOOLS -> HudList.RING
            HudAction.TALK_VISUAL -> HudList.TALK_VISUAL
            HudAction.QUIET -> HudList.QUIET
            HudAction.APP_NOTICES -> HudList.APP_NOTICES
            HudAction.WORK_MODE -> HudList.WORK_MODE
            HudAction.REVEAL_SESSIONS -> HudList.HIDDEN_SESSIONS
            HudAction.REVEAL_MODELS -> HudList.HIDDEN_MODELS
            HudAction.COMMAND ->
                when (row.value) {
                    "/model" -> HudList.MODELS
                    "/think" -> HudList.THINK
                    "/fast" -> HudList.FAST
                    else -> null
                }
            else -> null
        }

    private fun currentWork(): com.jsos.core.openclaw.ChatToolRun? {
        if (openApp != null || offset != 0 || view.workMode == HudWorkMode.OFF) return null
        val gateway = client.currentGatewayFingerprint ?: return null
        val session = client.currentSessionKey.value ?: return null
        val active = client.toolRun.value
        val run = active ?: client.messages.value.lastOrNull()?.takeIf { it.role == Role.Assistant }?.work
        return run?.takeIf { it.gateway == gateway && it.session == session && it.calls.isNotEmpty() }
    }

    /** Only localized categories, outcomes and times may enter the display document. */
    private fun workRows(): List<HudRow> {
        val run = currentWork()
        fun tool(id: Int, fallback: String) = menuState?.uiResources?.tools?.text(id) ?: fallback
        if (run == null) return listOf(HudRow(HudAction.WORK_ITEM, tool(R.string.tool_none, "No calls for this reply")))
        val live = !run.ended && run === client.toolRun.value
        return run.calls.mapIndexed { index, call ->
            val category = when (call.name.lowercase()) {
                "exec", "shell", "terminal", "bash", "exec_command" -> tool(R.string.tool_command, "Command")
                "read", "read_file", "open_file", "file_read", "cat" -> tool(R.string.tool_read, "Read file")
                "write", "edit", "write_file", "edit_file", "apply_patch", "patch" -> tool(R.string.tool_edit, "Edit file")
                "search", "web_search", "file_search", "memory_search", "grep", "find", "rg" -> tool(R.string.tool_search, "Search")
                "web_fetch", "fetch", "browser" -> tool(R.string.tool_fetch, "Fetch")
                "ask_user", "approval", "request_approval" -> tool(R.string.tool_wait, "Waiting")
                else -> tool(R.string.tool_task, "Task")
            }
            val outcome = call.outcome(live)
            val label = tool(outcome.label(), outcome.name)
            val ms = call.durationMs
            val duration = when {
                ms == null -> ""
                ms < 1000 -> " · $ms ms"
                else -> " · ${ms / 1000}.${(ms % 1000) / 100} s"
            }
            HudRow(
                HudAction.WORK_ITEM,
                "${index + 1}  $category",
                valueLabel = if (label.length + duration.length <= MAX_DETAIL_CHARS) label + duration else label,
            )
        }
    }

    /** The rows of [list] right now. */
    fun rows(list: HudList): List<HudRow> =
        when (list) {
            HudList.HANDOFF -> chatHandoff?.page?.value?.choices.orEmpty().map {
                HudRow(HudAction.CHAT_HANDOFF, it.title, detail = it.detail)
            }
            HudList.WORK_HISTORY -> workRows()
            HudList.SESSIONS -> sessionRows()
            HudList.MODELS -> modelRows()
            HudList.HIDDEN_SESSIONS -> hiddenSessionRows()
            HudList.HIDDEN_MODELS -> modelRows(showHidden = true)
            HudList.APP ->
                currentAppList?.rows.orEmpty().map { row ->
                    HudRow(
                        HudAction.APP_ROW,
                        row.label,
                        row.detail,
                        row.mark,
                        row.value,
                        app = row.action,
                        stays = row.stays,
                        appSublist = row.opensList,
                    )
                }
            else -> HudMenus.rows(list, menuState ?: HudMenuState(), latest?.second?.models)
        }

    private fun ui(id: Int, fallback: String) = menuState?.text(id, fallback) ?: fallback

    private fun sessionRows(): List<HudRow> {
        val (link, _) = latest ?: return emptyList()
        // 2.x's "+ NEW" on top of the list.
        return listOf(HudRow(HudAction.NEW_SESSION, ui(R.string.hint_new, NEW_SESSION_LABEL), ui(R.string.hint_session, "New session"))) +
            pickerSessions(link).map { info ->
                HudRow(
                    action = HudAction.SESSION,
                    label = info.name,
                    detail = info.updatedAt?.let { HudMenus.relativeTime(it, clock()) }.orEmpty(),
                    mark =
                        when {
                            info.key == link.sessionKey -> "*"
                            (link.unread[info.key] ?: 0) > 0 -> "!"
                            else -> ""
                        },
                    value = info.key,
                )
            } + showHidden(HudAction.REVEAL_SESSIONS, pickerVisibility.hiddenSessions.size)
    }

    private fun hiddenSessionRows(): List<HudRow> =
        pickerVisibility.hiddenSessions.map { session ->
            HudRow(HudAction.RESTORE_SESSION, session.name, ui(R.string.hint_show, "Show session"), value = session.key)
        }

    private fun modelRows(showHidden: Boolean = false): List<HudRow> {
        val (_, feed) = latest ?: return emptyList()
        val (concealed, visible) =
            feed.models.options
                .sortedBy { it.provider }
                .partition { it.ref.lowercase() in pickerVisibility.modelRefs }
        if (showHidden) {
            return concealed.map { option ->
                HudRow(
                    HudAction.RESTORE_MODEL,
                    option.label,
                    option.provider.ifBlank { ui(R.string.hint_show_model, "Show model") },
                    value = option.ref.lowercase(),
                )
            }
        }
        return visible.map { option ->
            HudRow(
                action = HudAction.MODEL,
                label = option.label,
                detail = option.provider.ifBlank { option.description },
                mark = if (option.ref == feed.models.currentRef) "*" else "",
                value = option.command,
            )
        } + showHidden(HudAction.REVEAL_MODELS, concealed.size)
    }

    private fun showHidden(action: HudAction, count: Int): List<HudRow> =
        if (count == 0) emptyList() else listOf(HudRow(action, ui(R.string.hint_hidden, "SHOW HIDDEN") + " ($count)"))

    /** Keeps the focus valid when pending photos or the connected surface change. */
    private fun settleFocus() {
        val current = focus
        if (current is HudFocus.List && current.historyOrigin != null &&
            (!ownsChatTools(current.historyOrigin) || view.workMode == HudWorkMode.OFF)
        ) {
            focus = HudFocus.Content
        } else if (current is HudFocus.Menu && current.chatToolsSelection != null && !ownsChatTools(current)) {
            focus = HudFocus.Content
        } else if (current is HudFocus.Input) {
            val last = stagedInput.lastIndex
            focus = if (last < 0) HudFocus.Content else HudFocus.Input(current.index.coerceIn(0, last))
        } else if (current is HudFocus.List &&
            ((current.list == HudList.TALK_VISUAL && menuState?.talkVisualLabel == null) ||
                (current.list == HudList.APP_NOTICES && menuState?.appNoticesEnabled == null) ||
                (current.list == HudList.MEASUREMENTS && menuState?.measurementsAvailable != true) ||
                (current.list == HudList.OPTIONS && current.index >= rows(HudList.OPTIONS).size))
        ) {
            focus = HudFocus.Menu(boxes().indexOfFirst { it.action == HudAction.MORE }.coerceAtLeast(0))
        } else if (current is HudFocus.List && current.list.isSettings) {
            val last = (rows(current.list).size - 1).coerceAtLeast(0)
            if (current.index > last) focus = current.copy(index = last)
        }
    }

    private fun focusOn(next: HudFocus) {
        focus = next
        if (next is HudFocus.Apps) lastLauncher = next
        armIdle()
        republish()
    }

    /** A menu or list left open by accident must not keep the gestures: it closes after a quiet while. */
    private fun armIdle() {
        menuIdle?.cancel()
        if (focus == HudFocus.Home || focus is HudFocus.Apps || (focus as? HudFocus.List)?.list == HudList.HANDOFF) {
            menuIdle = null
            return
        }
        menuIdle =
            scope.launch {
                delay(menuIdleMs)
                menuIdle = null
                if (focus != HudFocus.Content) {
                    log("$name menu closed after $menuIdleMs ms without input")
                    focus = HudFocus.Content
                    republish()
                }
            }
    }

    private fun republish() {
        val (link, feed) = latest ?: return
        publish(link, feed)
    }

    /** The session picker offers user chats and the open session, excluding hidden keys. */
    private fun pickerSessions(link: LinkSnapshot): List<SessionInfo> {
        val hidden = pickerVisibility.sessionKeys
        val listed = link.sessions.filter { SessionNames.shouldShowInPicker(it) && it.key !in hidden }
        val open = link.sessionKey?.takeIf { key -> key !in hidden && listed.none { it.key == key } } ?: return listed
        return listOf(link.sessions.firstOrNull { it.key == open } ?: SessionInfo(open)) + listed
    }

    /** The feed as the wearer wants it: without their own messages when they turned them off. */
    private fun shown(feed: FeedSnapshot) =
        if (view.showOwn) feed.messages else feed.messages.filterNot { it.role == Role.User }

    /** Entries that fit the chosen part of the display: all below the band, one less mid, one below. */
    private fun entries(): Int =
        when (view.position) {
            ViewPosition.FULL -> maxMessages
            ViewPosition.MID -> (maxMessages - 1).coerceAtLeast(1)
            ViewPosition.BOTTOM -> 1
        }

    private fun chars(base: Int): Int = (base * view.textFactor).toInt()

    /**
     * The wearer's last input by the glasses' count, echoed in every document so the glasses drop
     * the guesses Core has answered ([com.jsos.core.hud.document.HudPrediction]); 0 from surfaces
     * that do not count.
     */
    private var input = 0L
    private var lastInput = 0L

    /** An input arrived; the documents it leads to carry its number. */
    fun received(n: Long) {
        if (n > 0) input = n
    }

    /** An input was handled; when it changed nothing on screen, a document still says so. */
    fun answered() {
        if (input != lastInput) republish()
    }

    /** The document the surface has, for the next patch; null when it needs a whole one. */
    private var lastDocument: HudDocument? = null

    /** The surface missed a patch's base: the next document goes whole. */
    fun resync() {
        lastDocument = null
        lastRoot = null
        republish()
    }

    /** As a patch when that is shorter, else whole. */
    private fun deliver(document: HudDocument): Boolean {
        val patcher = sendPatch
        val previous = lastDocument
        if (patcher != null && previous != null) {
            val patch = HudPatch.between(previous, document)
            if (patch != null && HudPatchJson.encode(patch).length < HudDocumentJson.encode(document).length) {
                return patcher(patch)
            }
        }
        return send(document)
    }

    private data class WindowOrigin(
        val type: String,
        val owner: String? = null,
        val page: String? = null,
        val subject: HudPrompts.Subject? = null,
        val photoContext: Any? = null,
        val handoff: HandoffPage? = null,
    )

    private var deliveredPrompt: HudPrompts.Page? = null
    private var deliveredPhotoSelection: String? = null

    internal fun matchesPrompt(input: com.jsos.core.protocol.HudPromptTarget?, current: HudPrompts.Page, coreSession: String?): Boolean =
        input != null && !coreSession.isNullOrBlank() && input.coreSession == coreSession &&
            input.windowId > 0 && lastDocument?.view?.windowId == input.windowId &&
            current == deliveredPrompt && current.panel.rows.indexOfFirst { it.selected } == input.row

    private var lastWindow: WindowOrigin? = null
    private var windowId = 0L

    private fun identifyWindow(link: LinkSnapshot, prompt: HudPrompts.Page?): Long {
        if (!hasMenu) return 0L
        val origin = if (prompt != null) {
            WindowOrigin(prompt.type, prompt.id, prompt.step.toString(), prompt.subject)
        } else {
            when (val here = focus) {
                HudFocus.Home, is HudFocus.Apps -> WindowOrigin("launcher")
                is HudFocus.Exit -> WindowOrigin("exit")
                is HudFocus.List -> WindowOrigin(
                    here.list.name, openApp?.id, if (here.list == HudList.APP) appList else null,
                    handoff = if (here.list == HudList.HANDOFF) chatHandoff?.page?.value else null,
                )
                else -> openApp?.let { WindowOrigin("app", it.id, photoContext = it.photoAnalysisContext) }
                    ?: WindowOrigin("chat", link.sessionKey, client.selectionStamp)
            }
        }
        if (origin != lastWindow) {
            lastWindow = origin
            windowId++
        }
        return windowId
    }

    internal fun showsMeter(peer: String, turn: Long): Boolean {
        val view = lastDocument?.view ?: return false
        return turn > 0 && lastPeer == peer && (view.microphoneTurn == turn || view.speakerTurn == turn)
    }

    private fun speakerTurn(owner: AttachmentOwner, app: ExtensionHudApp?, source: HudReadingSource,
                            live: HudLiveVoice?, phase: HudCompanionPhase?): Long {
        if (phase != HudCompanionPhase.SPEAKING) return outputMeter.bind(null)
        val native = when {
            live != null -> playing.live?.let { PlayoutOwner(null, it) }
            readingSource == source -> playing.reading?.let { PlayoutOwner(source, it) }
            else -> null
        }
        if (native != null && outputLevel != null)
            return outputMeter.bind(owner, voice = native) { outputLevel.invoke(owner, native.reading, native.generation) }
        // Never attribute another producer's volume to unmeasured Core speech.
        val remote = app?.speakerLevel?.takeIf { live == null && readingSource != source }
        return if (remote != null) outputMeter.bind(owner, remote) {
            if (app.view.value.displayedVoicePhase() == HudCompanionPhase.SPEAKING) remote.value else 0f
        } else outputMeter.bind(null)
    }

    private fun dictationTurn(link: LinkSnapshot, appId: String?): Long {
        val turn = microphoneTurn ?: return 0L
        val owner = turn.owner
        val session = link.sessionKey ?: OpenClawClient.MAIN_SESSION
        if (appId != null) {
            if (owner?.hudApp != appId || turn.source != "hud" ||
                owner.gateway != link.gatewayFingerprint.orEmpty() ||
                (owner.session != session && !(link.gatewayFingerprint == null && owner.session.isEmpty()))) return 0L
        } else if (owner != null && (owner.hudApp != null || owner.gateway != link.gatewayFingerprint || owner.session != session)) return 0L
        return when (turn.source) {
            "hud" -> if (owner != null || link.gatewayFingerprint == null) turn.id else 0L
            "phone" -> if (owner != null && link.connection is ConnectionState.Connected && !typed.listening && typed.text.isBlank()) turn.id else 0L
            else -> 0L
        }
    }

    private fun publish(link: LinkSnapshot, feed: FeedSnapshot) {
        val prompt = if (hasMenu) prompts?.currentPage() else null
        val app = openApp
        val appView = app?.view?.value
        val root = build(link, feed, prompt?.panel, app, appView)
        // The bottom controls leave the card visible; full lists and prompts replace it.
        val conversation = hasMenu && prompt == null &&
            root.children.firstOrNull() is TopStrip && root.children.none { it is ListPanel }
        val chatCard = conversation && HudLayouts.isRokidConversation(view.layout)
        val owner = AttachmentOwner(link.gatewayFingerprint.orEmpty(), link.sessionKey ?: OpenClawClient.MAIN_SESSION, app?.id)
        val live = liveVoice?.takeIf { it.owner == owner }
        val source = app?.let { HudReadingSource.Extension(it.id) } ?: HudReadingSource.Chat(owner.session)
        val dictation = if (chatCard) dictationTurn(link, app?.id) else 0L
        val phase = if (chatCard) companionPhase(
            dictation > 0L, readingSource == source, live, appView,
            if (offset == 0) feed.activity else AgentActivity.Ready,
        ) else null
        val monitorInput = phase == HudCompanionPhase.LISTENING && dictation == 0L
        val appLevel = app?.microphoneLevel?.takeIf { monitorInput }
        val readLevel = if (monitorInput && live != null) liveInputLevel else appLevel?.let { level -> { level.value } }
        val liveTurn = liveInputMeter.bind(owner, appLevel, read = readLevel)
        val work = if (conversation && historyTail == null && offset == 0 && live == null && workSupported()) {
            when {
                app != null -> if (appView?.awaitingReply == true) HudWork.THINK else null
                feed.activity == AgentActivity.Thinking -> when (feed.work) {
                    WorkKind.SEARCH -> HudWork.SEARCH
                    WorkKind.READ -> HudWork.READ
                    WorkKind.WAIT -> HudWork.WAIT
                    WorkKind.ANALYZE, WorkKind.WORK -> HudWork.WORK
                    WorkKind.WRITE -> HudWork.WRITE
                    WorkKind.THINK -> HudWork.THINK
                }
                feed.activity == AgentActivity.Writing &&
                    root.children.filterIsInstance<Message>().none { !it.own && it.tier == MessageKind.STREAMING && it.text.isNotBlank() } ->
                    HudWork.WRITE
                else -> null
            }
        } else null
        val drawn = HudView(
            view.size, view.position, view.layout,
            if (view.menuStyle == HudMenuStyles.ARC) HudMenuStyles.ROKID else view.menuStyle, identifyWindow(link, prompt),
            segmentedLauncher = view.menuStyle == HudMenuStyles.ARC,
            measurement = menuState?.measurement,
            microphoneTurn = if (dictation != 0L) dictation else liveTurn,
            companion = phase,
            noticeApp = noticeReturn?.id,
            chatHeader = if (!chatCard) null else if (app != null) appView?.chatHeader?.displayable()
                else client.chatSessionMetadata(link.gatewayFingerprint, link.sessionKey)?.let {
                    HudChatHeader(it.agent, it.model, HudMenus.confirmedThinkingLabel(it.thinking)).displayable()
                },
            speakerTurn = speakerTurn(owner, app, source, live, phase),
            chatHeightControl = chatCard && !voiceOnly && (app == null || appView?.conversationControls == true) && offset == 0,
            awaitingReply = if (work != null) true else appView?.awaitingReply.takeIf { conversation },
            work = work,
            workMode = if (conversation && workSupported()) view.workMode else HudWorkMode.BRIEF,
            workCount = if (work != null && view.workMode == HudWorkMode.DETAIL && app == null) {
                val run = client.toolRun.value
                if (run != null && run.gateway == link.gatewayFingerprint && run.session == link.sessionKey) run.calls.size else 0
            } else 0,
            focusLatestReply = chatCard && app == null && historyTail == null,
            historyDepth = if (conversation && app == null && historyTail != null) blockDepth + 1 else 0,
            chatTools = menuState?.takeIf { chatCard && chatToolsSelection != null }?.let {
                val tools = chatTools(it)
                MenuBar(tools.map(::menuItem), selected = chatToolsStart(tools))
            },
            directPhotoOnTap = app == null && !voiceOnly,
            voiceOnly = chatCard && voiceOnly,
            continuousListening = menuState?.continuousListening == true,
            compactTextSize = view.compactTextSize.takeIf { view.size == ViewSize.COMPACT },
            weather = currentWeather, navigation = currentNavigation.step, weatherEnabled = showWeather,
            navigationActive = currentNavigation.active,
        )
        if (root == lastRoot && drawn == lastView && input == lastInput && replyPage == 0 && !olderReplyPage) return
        val raw = HudDocument(revision = revision + 1, root = root, view = drawn, input = input)
        val validation = raw.validate()
        val pageable = chatCard && app == null && !voiceOnly
        val window = if (pageable && validation is HudValidation.Invalid) raw.replyWindow(replyPage, validation) else null
        val document = window?.document ?: raw
        if (document.root == lastRoot && document.view == lastView && input == lastInput) {
            if (pageable) {
                replyPage = window?.page ?: 0
                olderReplyPage = window?.older == true
            }
            return
        }
        revision++
        when (val check = if (document === raw) validation else document.validate()) {
            is HudValidation.Invalid -> log("hud document r$revision dropped: ${check.reason}")
            HudValidation.Valid ->
                if (deliver(document)) {
                    lastDocument = document
                    deliveredAppView = appView
                    deliveredChatOwner = owner.takeIf { chatCard }
                    deliveredPrompt = prompt
                    deliveredHandoff = chatHandoff?.page?.value.takeIf { document.handoffPanel != null }
                    deliveredPhotoSelection = client.selectionStamp.takeIf { lastDocument?.offersDirectChatPhoto() == true }
                    if (pageable) {
                        replyPage = window?.page ?: 0
                        olderReplyPage = window?.older == true
                    }
                    lastRoot = document.root as Panel
                    lastView = document.view
                    lastInput = document.input
                    log("$name document r$revision sent, ${root.children.size} node(s)")
                } else {
                    log("$name document r$revision not sent")
                }
        }
    }

    // ---- the document ----

    /** The document for a snapshot; internal so tests can check the mapping without a link. */
    internal fun build(
        link: LinkSnapshot,
        feed: FeedSnapshot,
        prompt: ListPanel? = if (hasMenu) prompts?.current() else null,
        app: ExtensionHudApp? = openApp,
        appView: ExtensionHudView? = app?.view?.value,
    ): Panel {
        // A card the gateway waits on stands over everything, whatever the wearer was in (2.x).
        if (prompt != null) return Panel(outlined = false, children = listOf(prompt))
        val current = focus
        if (current == HudFocus.Home || current is HudFocus.Apps) {
            val entries = launcherEntries()
            val selected = if (current is HudFocus.Apps) launcherIndex(entries, current) else -1
            val bar = MenuBar(entries.map(::menuItem), selected = selected, launcher = true)
            return Panel(outlined = false, children = listOf(bar))
        }
        if (current is HudFocus.List) return Panel(outlined = false, children = listOf(listPanel(current)))
        if (current is HudFocus.Exit) {
            return Panel(
                outlined = false,
                children = listOf(ListPanel(ui(R.string.hint_exit, EXIT_TITLE),
                    listOf(ListRow(ui(R.string.hint_again, EXIT_ROW))), ui(R.string.hint_cancel, EXIT_HINT))),
            )
        }
        val online = link.connection is ConnectionState.Connected
        val content = hasMenu && current == HudFocus.Content && !hasInputRow
        val avatarEnabled = menuState?.talkVisualEnabled == true && menuState?.talkVisualLabel != null
        val visibleReading = readingSource.takeIf { avatarEnabled && content }
        val queued = queuedReply.takeIf { avatarEnabled && content }
        if (app != null && appView != null) {
            val source = HudReadingSource.Extension(app.id)
            return appPanel(appView, online, current, visibleReading == source, queued?.source == source)
        }
        val chatSource = HudReadingSource.Chat(link.sessionKey ?: OpenClawClient.MAIN_SESSION)
        val readingHere = visibleReading == chatSource
        val session = shortLabel(sessionDisplayName(link.sessionKey, link.sessions))
        val pulse =
            when {
                !online -> Pulse.ERROR
                liveCall -> Pulse.LIVE
                typed.listening && typed.heard -> Pulse.HEAR
                typed.listening -> Pulse.LISTEN
                feed.activity != AgentActivity.Ready -> Pulse.THINK
                loading -> Pulse.LOAD
                done -> Pulse.DONE
                else -> Pulse.READY
            }
        val strip = TopStrip(pulse, meta(online, session, feed))
        val queuedId = queued?.takeIf { it.source == chatSource }?.messageId
        val draftingId = if (avatarEnabled && content && !liveCall &&
            menuState?.speaking == true && menuState?.ttsOut != "OFF") client.localReplyInProgress else null
        // Keep the user's dictation and history visible while this reply is being prepared.
        val feedShown = shown(feed).filterNot { it.id == queuedId || it.id == draftingId }
        // The glasses carry the conversation whole and scroll it themselves (2.x); the watch shows a window.
        val recent =
            if (hasMenu) {
                conversation(feedShown)
            } else {
                feedShown
                    .dropLast(offset.coerceAtMost((feedShown.size - 1).coerceAtLeast(0)))
                    .takeLast(entries())
            }
        // While a call runs the wearer wants to see what was understood, right now, not after
        // the transcript has landed in the feed; once it has landed it must not stand twice.
        val answer = recent.answerIndex()
        val settled = recent.lastOrNull()?.let { MarkdownLite.plainText(it.presentedText()).trim() }
        val live =
            spokenLine
                ?.takeIf { offset == 0 && it.second.trim() != settled }
                ?.takeIf { view.showOwn || !it.first.equals("user", ignoreCase = true) }
                ?.let { (role, text) ->
                    val own = role.equals("user", ignoreCase = true)
                    Message(if (own) "YOU" else session, trim(text, chars(maxCharsLatest), keepTail = true),
                        MessageKind.STREAMING, own = own)
                }
        val phoneLine = phoneDictation?.value?.takeIf {
            fullConversation && hasMenu && online && !liveCall && !typed.listening && typed.text.isBlank() &&
                it.owner.gateway == link.gatewayFingerprint && it.owner.session == chatSource.sessionKey &&
                it.text.isNotBlank() && (it.localMessageId == null || feed.messages.none { row -> row.id == it.localMessageId })
        }?.let {
            Message("YOU", trim(it.text, limit = HudDocumentLimits.MAX_TEXT_CHARS - 1, keepTail = true),
                if (it.listening) MessageKind.STREAMING else MessageKind.RECENT, own = true)
        }
        return Panel(
            outlined = false,
            children = buildList {
                add(strip)
                addAll(start(feedShown, recent))
                val missingImage = ui(R.string.reply_picture_unavailable, "Image unavailable")
                recent.forEachIndexed { index, message ->
                    val own = message.role == Role.User
                    val latest = if (own) index == recent.lastIndex else index == answer
                    val streaming = !own && latest && historyTail == null && feed.activity == AgentActivity.Writing
                    val thumbs = if (hasMenu) photosOnMessages[message.id].orEmpty() else emptyList()
                    val text = message.presentedText(missingImage, streaming)
                    val visibleText = when {
                        message.images.isEmpty() || thumbs.isNotEmpty() -> text
                        hasMenu && photosOnMessages.containsKey(message.id) -> {
                            if (text.isBlank()) missingImage else "$text\n\n$missingImage"
                        }
                        text.isBlank() -> ui(R.string.reply_picture_on_phone, "Image · Core")
                        else -> text
                    }
                    if (hasMenu && fullConversation && !streaming) {
                        val parts = splitLongHudReply(MarkdownLite.render(visibleText).text)
                        parts.forEachIndexed { part, text ->
                            add(Message(if (own) "YOU" else session, text, if (latest) MessageKind.RECENT else MessageKind.OLDER, own = own,
                                thumbnails = if (part == 0) thumbs else emptyList()))
                        }
                        return@forEachIndexed
                    }
                    add(historyMessage(
                        visibleText, session, own, latest, streaming = streaming,
                        watchLimit = if (hasMenu) null else chars(if (latest) maxCharsLatest else maxCharsOlder),
                        thumbnails = thumbs,
                    ))
                }
                live?.let(::add)
                if (offset == 0 && live == null && feed.activity == AgentActivity.Thinking) {
                    add(Message(session, "…", MessageKind.STREAMING))
                }
                if (offset == 0) noticeLine?.let { add(noticeMessage(it)) }
                phoneLine?.let(::add)
                addChatControls(current)
            },
            talkVisual = readingHere || (content && noticeLine == null && online && liveCall),
            readingVisual = readingHere,
        )
    }

    /**
     * An extension's view, drawn like the conversation: its strip, its entries (whole, the newest
     * as far as the budget goes; a running one as its end), the input row for SEND, its menu row.
     */
    private fun appPanel(
        app: ExtensionHudView,
        online: Boolean,
        current: HudFocus,
        readingVisual: Boolean,
        preparingReply: Boolean,
    ): Panel {
        val pulse =
            when {
                typed.listening && typed.heard -> Pulse.HEAR
                typed.listening -> Pulse.LISTEN
                app.busy || app.awaitingReply == true -> Pulse.THINK
                else -> Pulse.READY
            }
        val strip =
            TopStrip(
                pulse,
                listOf(
                    if (online) "[OK]" else "[ERR]",
                    app.title,
                    clockTime(clock()),
                ).filter { it.isNotBlank() }.joinToString(" | "),
            )
        // Preserve the history up to our last input while the extension prepares this reply.
        val entries = if (preparingReply) app.entries.dropLastWhile { !it.own } else app.entries
        val visible = entries.filter { view.showOwn || !it.own }
        val carried = recentEntries(visible, CONVERSATION_ENTRIES, CONVERSATION_CHARS) { it.text.length }
        return Panel(
            outlined = false,
            children = buildList {
                add(strip)
                if (carried.isEmpty() && app.empty.isNotBlank()) add(TextBlock(app.empty, Emphasis.MUTED))
                carried.mapIndexedTo(this) { index, entry ->
                    historyMessage(
                        entry.text,
                        shortLabel(entry.label),
                        entry.own,
                        index == carried.lastIndex,
                        entry.streaming,
                        thumbnails = listOfNotNull(entry.imagePreview?.takeIf {
                            it.isNotEmpty() && it.length <= HudDocumentLimits.MAX_THUMBNAIL_CHARS
                        }),
                        literalText = entry.literalText,
                    )
                }
                noticeLine?.let { add(noticeMessage(it)) }
                addChatControls(current)
            },
            talkVisual = readingVisual,
            readingVisual = readingVisual,
        )
    }

    /** Use the Watch's own text limit when present; both glasses chat paths share the same clipping rules. */
    private fun historyMessage(
        text: String,
        speaker: String,
        own: Boolean,
        latest: Boolean,
        streaming: Boolean,
        watchLimit: Int? = null,
        thumbnails: List<String> = emptyList(),
        literalText: Boolean = false,
    ): Message {
        val tier = when {
            streaming -> MessageKind.STREAMING
            latest -> MessageKind.RECENT
            else -> MessageKind.OLDER
        }
        val limit = watchLimit ?: if (streaming) streamingTextLimit else HudDocumentLimits.MAX_TEXT_CHARS - 1
        val keepTail = streaming || (watchLimit == null && fullConversation && latest && !own)
        return Message(
            label = if (own) "YOU" else speaker,
            text = if (literalText) {
                if (keepTail) text.takeLast(limit) else text.take(limit)
            } else {
                val formatted = if (watchLimit == null && fullConversation) {
                    MarkdownLite.render(text).text
                } else MarkdownLite.plainText(text)
                trim(formatted, limit, keepTail)
            },
            tier = tier, own = own, thumbnails = thumbnails,
        )
    }

    private fun noticeMessage(text: String) =
        Message(NOTICE_LABEL, trim(text, maxCharsLatest, keepTail = false), MessageKind.RECENT)

    private fun MutableList<HudNode>.addChatControls(current: HudFocus) {
        if (hasInputRow) {
            val row = stagedInput
            add(row.copy(
                text = trim(row.text, limit = HudDocumentLimits.MAX_TEXT_CHARS - 1, keepTail = true),
                selected = (current as? HudFocus.Input)?.index ?: -1,
            ))
        }
        if (current is HudFocus.Menu) add(menuBar(current.index))
    }

    private fun meta(
        online: Boolean,
        session: String,
        feed: FeedSnapshot,
    ): String {
        val tts = if (menuState?.speaking == true) "TTS  " else ""
        // The glasses show the model like 2.x; the watch reads the session from the second field.
        val model =
            if (hasMenu) {
                feed.models.currentLabel
                    .uppercase()
                    .take(MAX_MODEL_CHARS)
            } else {
                ""
            }
        val back = if (offset > 0) " | -$offset" else ""
        val parts =
            listOf(
                if (online) "[OK]" else "[ERR]",
                model,
                session,
                clockTime(clock()),
            ).filter { it.isNotBlank() }
        return tts + parts.joinToString(" | ") + back
    }

    private fun menuItem(entry: HudMenuEntry): MenuItem = MenuItem(
        entry.label,
        entry.icon,
        actionId = when (entry.action) {
            HudAction.EXIT -> MenuItem.ACTION_EXIT
            HudAction.PHOTO_ANALYSIS -> MenuItem.ACTION_PHOTO_ANALYSIS
            HudAction.CHAT_PIN -> ListRow.ACTION_CHAT_PIN
            else -> ""
        },
    )

    /** All menu pages, so the glasses can move over them before Core answers. */
    private fun menuBar(index: Int): MenuBar {
        val pages = pages()
        return MenuBar(
            items = pages.flatten().map(::menuItem),
            selected = index,
            pages = pages.map { it.size },
        )
    }

    /**
     * The whole list, so the glasses can move in it before Core answers (they show seven rows around
     * the selection, as 2.x's overlays scroll); a list longer than a document carries is sent as a
     * window around the selection.
     */
    private fun listPanel(focus: HudFocus.List): ListPanel {
        if (focus.list == HudList.HANDOFF) chatHandoff?.page?.value?.let { page ->
            val start = (focus.index - LIST_ROWS / 2).coerceIn(0, (page.choices.size - LIST_ROWS).coerceAtLeast(0))
            return ListPanel(
                title = page.title,
                rows = page.choices.drop(start).take(LIST_ROWS).mapIndexed { index, choice ->
                    ListRow(choice.title.take(MAX_ROW_CHARS), choice.detail.take(MAX_DETAIL_CHARS),
                        selected = focus.index == start + index, opensSubmenu = !page.confirmsSend)
                },
                hint = if (page.confirmsSend) ui(R.string.hint_confirm, "Wischen zum Lesen · Tippen bestätigt")
                    else ui(R.string.hint_list, LIST_HINT),
                lines = listOfNotNull(page.preview.takeIf(String::isNotBlank), page.status.takeIf { page.choices.isEmpty() && it.isNotBlank() }),
                settings = page.preview.isBlank() && page.choices.isNotEmpty(),
                handoff = true,
            )
        }
        val rows = rows(focus.list)
        val start = (focus.index - LIST_ROWS / 2).coerceIn(0, (rows.size - LIST_ROWS).coerceAtLeast(0))
        return ListPanel(
            title =
                if (focus.list == HudList.APP) {
                    currentAppList?.title.orEmpty()
                } else if (focus.list == HudList.TALK_VISUAL) {
                    menuState?.talkVisualLabel.orEmpty().uppercase().take(MAX_ROW_CHARS)
                } else {
                    HudMenus.title(focus.list, menuState ?: HudMenuState())
                },
            rows =
                rows.drop(start).take(LIST_ROWS).mapIndexed { i, row ->
                    ListRow(
                        primary = row.label.take(if (focus.list.isSettings) MAX_ROW_CHARS else MAX_PICKER_ROW_CHARS),
                        secondary = row.detail.take(if (focus.list == HudList.MEASUREMENTS) 96 else MAX_DETAIL_CHARS),
                        selected = start + i == focus.index,
                        mark = row.mark,
                        actionId = if (row.action == HudAction.CHAT_PIN) ListRow.ACTION_CHAT_PIN else "",
                        icon = if (focus.list.isSettings) HudMenus.settingsIcon(row.action) else "",
                        valueLabel = row.valueLabel.take(MAX_DETAIL_CHARS),
                        opensSubmenu = row.appSublist != null || focus.list.isSettings && opens(row) != null,
                    )
                },
            hint = ui(R.string.hint_list, LIST_HINT),
            settings = focus.list.isSettings,
        )
    }

    /** 2.x's "beginning of conversation" above the first entry, once the gateway has no older one. */
    private fun start(
        all: List<ChatMessage>,
        carried: List<ChatMessage>,
    ): List<HudNode> =
        if (hasMenu && historyStart && all.isNotEmpty() && carried.firstOrNull()?.id == all.first().id) {
            listOf(TextBlock(ui(R.string.hint_begin, BEGINNING), Emphasis.MUTED))
        } else {
            emptyList()
        }

    // Keep the growing answer in the same viewport as its finished version. Other layouts
    // retain the short streaming preview; full conversations still obey the wire node limit.
    private val fullConversation: Boolean get() = HudLayouts.isRokidConversation(view.layout)
    private val streamingTextLimit: Int
        get() = if (fullConversation) HudDocumentLimits.MAX_TEXT_CHARS - 1 else STREAMING_TAIL_CHARS

    private fun trim(
        text: String,
        limit: Int,
        keepTail: Boolean,
    ): String {
        val clean = text.trim()
        if (clean.length <= limit) return clean
        return if (keepTail) "…" + clean.takeLast(limit) else clean.take(limit) + "…"
    }

    companion object {
        const val DEBOUNCE_MS = 150L

        /**
         * The glasses (480 x 640) show about fourteen body lines under the strip (E2b proof): three
         * entries, the older ones short, the latest one longer. Older entries stay on the phone.
         */
        const val MAX_MESSAGES = 3

        /**
         * The conversation the glasses carry and scroll themselves (2.x showed whole replies): the
         * newest entries up to this many characters in all; the wearer gets more from the top, a
         * step at a time. A reply being written travels as its last characters.
         */
        const val CONVERSATION_ENTRIES = 10
        const val CONVERSATION_CHARS = 8_000
        const val MAX_BACKLOG = 20
        const val BACKLOG_STEP = 5
        const val BACKLOG_CHARS_PER_ENTRY = 1_000
        const val STREAMING_TAIL_CHARS = 600

        /** 2.x shows DONE this long after a reply finished. */
        const val DONE_MS = 3_000L
        const val BEGINNING = "\u2500\u2500 beginning of conversation \u2500\u2500"
        const val MAX_CHARS_OLDER = 140
        const val MAX_CHARS_LATEST = 320

        /** The round watch face fits far less: one older line and the newest answer. */
        const val WATCH_MESSAGES = 2
        const val WATCH_CHARS_OLDER = 60
        const val WATCH_CHARS_LATEST = 160
        const val MAX_LABEL_CHARS = 9
        const val MAX_MODEL_CHARS = 14

        /** Label of a notice from Core itself, never an agent's name. */
        const val NOTICE_LABEL = "JSOS"

        /** An open menu or list without input closes after this long. */
        const val MENU_IDLE_MS = 20_000L

        /** List rows one document carries, label and detail widths. */
        const val LIST_ROWS = HudDocumentLimits.MAX_LIST_ROWS
        const val MAX_ROW_CHARS = 24
        private const val MAX_PICKER_ROW_CHARS = 96
        const val MAX_DETAIL_CHARS = 20

        /** 2.x's exit question. */
        const val EXIT_TITLE = "EXIT JSOS"
        const val NEW_SESSION_LABEL = "+ NEW"
        const val EXIT_ROW = "2XTAP AGAIN TO EXIT"
        const val EXIT_HINT = "ANY OTHER INPUT CANCELS"

        /** 2.x's overlay footer. */
        const val LIST_HINT = "SWIPE SELECT  TAP OK  2XTAP BACK"

        /**
         * The speaker column on the glasses is one short word wide; "Review · Review" wrapped over
         * two lines and ate the text column (E3a proof). Keep the last part of the name, capped.
         */
        internal fun shortLabel(name: String): String =
            name
                .substringAfterLast('·')
                .trim()
                .takeIf { it.isNotEmpty() }
                ?.take(MAX_LABEL_CHARS)
                ?.uppercase()
                ?: "AGENT"
    }
}
