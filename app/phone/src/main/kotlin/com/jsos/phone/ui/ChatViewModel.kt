package com.jsos.phone.ui

import com.jsos.core.openclaw.presentedText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jsos.core.openclaw.AgentActivity
import com.jsos.core.openclaw.ChatQueueMode
import com.jsos.core.openclaw.answerIndex
import com.jsos.core.openclaw.AgentCatalog
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.Role
import com.jsos.core.openclaw.SessionAccess
import com.jsos.core.openclaw.SessionInfo
import com.jsos.core.openclaw.SessionNames
import com.jsos.design.phone.screens.Author
import com.jsos.design.phone.screens.ChatAccessState
import com.jsos.design.phone.screens.ChatAgentChoice
import com.jsos.design.phone.screens.ChatContextState
import com.jsos.design.phone.screens.formatTokenCount
import com.jsos.design.phone.screens.ChatUiState
import com.jsos.design.phone.screens.MessageKind
import com.jsos.design.phone.screens.ModelChoice
import com.jsos.design.phone.screens.SessionChoice
import com.jsos.phone.core.AttachmentOwner
import com.jsos.phone.core.StagedPhoto
import com.jsos.phone.core.photoMessageText
import com.jsos.phone.core.CoreRuntime
import com.jsos.phone.hud.HudMenus
import com.jsos.phone.hud.HudPhoneDictationPreview
import com.jsos.phone.core.currentChatOwner
import com.jsos.phone.voice.UtteranceRecognition
import com.jsos.phone.voice.SpeechResult
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.jsos.design.phone.screens.ChatMessage as ChatBubble

/** Chat on the live conversation: composer, send, streamed replies, older history. */
class ChatViewModel(
    private val runtime: CoreRuntime,
) : ViewModel() {
    private val client = runtime.client
    private data class Conversation(val gateway: String?, val session: String?)
    private data class Roster(val gateway: String, val catalog: AgentCatalog)
    private data class AccessRead(
        val owner: Conversation,
        val value: SessionAccess? = null,
        val busy: Boolean = false,
        val problem: String? = null,
    ) {
        fun toUi() = ChatAccessState(
            sessionId = value?.sessionId,
            selected = value?.selected, agentDefault = value?.agentDefault,
            canChange = value?.canChange == true, canSelectFull = value?.canSelectFull == true,
            pending = value?.pending == true, busy = busy, problem = problem,
        )
    }

    private data class Pickers(
        val link: LinkSnapshot, val hiddenSessions: Set<String>, val hiddenModels: Set<String>,
        val roster: Roster?, val access: AccessRead?,
    )
    private val access = MutableStateFlow<AccessRead?>(null)

    // A pending send may only clear its original draft, even if a newer edit repeats the same words.
    private class Draft(val text: String) {
        val part = java.util.UUID.randomUUID().toString()
    }

    private data class Attempt(val parts: List<String>, val id: String = java.util.UUID.randomUUID().toString())
    private val attempts = java.util.concurrent.ConcurrentHashMap<Conversation, Attempt>()

    private val drafts = MutableStateFlow<Map<Conversation, Draft>>(emptyMap())
    private val pendingSends = MutableStateFlow<Set<Conversation>>(emptySet())
    private val sendProblems = MutableStateFlow<Map<Conversation, String>>(emptyMap())
    private data class ComposerState(val drafts: Map<Conversation, Draft>, val pending: Set<Conversation>, val problems: Map<Conversation, String>)
    private var capture: HudPhoneDictationPreview.Turn? = null
    private var recognizing: HudPhoneDictationPreview.Turn? = null
    private val roster = MutableStateFlow<Roster?>(null)
    private val previousSession = mutableMapOf<Pair<String, String>, String>()
    private fun currentConversation() = Conversation(client.currentGatewayFingerprint, client.currentSessionKey.value)
    private data class PhotoState(val speak: Boolean, val glasses: List<StagedPhoto>, val phone: Map<AttachmentOwner, List<StagedPhoto>>)
    internal fun attachmentOwner(): AttachmentOwner? {
        val route = client.currentGatewayFingerprint ?: return null
        val key = client.currentSessionKey.value ?: return null
        return AttachmentOwner(route, key)
    }

    internal fun stagePhonePhoto(owner: AttachmentOwner, photo: StagedPhoto): Boolean =
        owner == attachmentOwner() && runtime.phonePhotoDrafts.offer(owner, photo)

    internal fun insertAttachmentText(owner: AttachmentOwner, text: String): Boolean {
        if (owner != attachmentOwner() || text.isBlank()) return false
        val key = Conversation(owner.gateway, owner.session)
        endCapture()
        updateDraft(key, listOf(drafts.value[key]?.text.orEmpty(), text).filter(String::isNotEmpty).joinToString("\n"))
        return true
    }

    private val exhausted = MutableStateFlow(false)
    private val modePattern = Regex("[a-z0-9_-]{1,32}")

    /** What the last photo attempt did; shown once the design has a place for it. */
    val lastPhoto = MutableStateFlow<String?>(null)

    val state: StateFlow<ChatUiState> =
        combine(
            combine(client.linkSnapshots(runtime.displayedSessions), runtime.hiddenSessions, runtime.hiddenModels, roster, access, ::Pickers),
            client.feedSnapshots(),
            combine(drafts, pendingSends, sendProblems, ::ComposerState),
            exhausted,
            combine(runtime.tts.enabled, runtime.stagedPhotos, runtime.phonePhotoDrafts.photos) { speak, photos, phone ->
                PhotoState(speak, photos, phone)
            },
            ::chatState,
        ).stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            chatState(
                Pickers(client.linkNow(runtime.displayedSessions), runtime.hiddenSessions.value, runtime.hiddenModels.value, roster.value, access.value),
                client.feedNow(),
                ComposerState(drafts.value, pendingSends.value, sendProblems.value),
                exhausted.value,
                PhotoState(runtime.tts.enabled.value, runtime.stagedPhotos.value, runtime.phonePhotoDrafts.photos.value),
            ),
        )

    init {
        viewModelScope.launch {
            combine(drafts, client.currentSessionKey, pendingSends) { text, _, sending ->
                val key = currentConversation()
                text[key]?.text?.isNotBlank() == true || key in sending
            }.collect { runtime.phonePhotoDrafts.hasTextDraft = it }
        }
        viewModelScope.launch {
            client.currentSessionKey.collect { key ->
                if (capture?.owner != client.currentChatOwner()) endCapture()
                if (access.value?.owner != currentConversation()) access.value = null
                exhausted.value = false
                val gateway = client.currentGatewayFingerprint
                if (key != null && gateway != null) {
                    val catalog = roster.value?.takeIf { it.gateway == gateway }?.catalog
                    val info = client.sessions.value.firstOrNull { it.key == key }
                    agentFor(info, key, catalog)?.let { previousSession[gateway to it] = key }
                }
            }
        }
        viewModelScope.launch {
            client.connectionState.collectLatest { connection ->
                if (capture?.owner != client.currentChatOwner() || connection !is ConnectionState.Connected) endCapture()
                if (connection is ConnectionState.Connected) readAgents() else {
                    roster.value = null
                    access.value = null
                }
            }
        }
    }

    internal fun composerText(gateway: String?, session: String?): String =
        drafts.value[Conversation(gateway, session)]?.text.orEmpty()

    fun setComposer(
        text: String,
        gateway: String? = client.currentGatewayFingerprint,
        session: String? = client.currentSessionKey.value,
    ) {
        val owner = Conversation(gateway, session)
        if (owner != currentConversation()) return
        if (drafts.value[owner]?.text.orEmpty() != text) {
            endCapture()
            updateDraft(owner, text)
        }
    }

    private fun updateDraft(owner: Conversation, text: String) {
        sendProblems.update { it - owner }
        drafts.update { current -> if (text.isEmpty()) current - owner else current + (owner to Draft(text)) }
    }

    private fun endCapture() {
        val turn = capture ?: return
        runtime.phoneDictationPreview.end(turn)
        capture = null
        recognizing = null
    }

    override fun onCleared() {
        runtime.phonePhotoDrafts.hasTextDraft = false
        endCapture()
    }

    /** The composer's mic (2.x): what the phone hears is added to the text, to check and send. */
    fun dictate() {
        runtime.tts.stop()
        val owner = currentConversation()
        val preview = runtime.phoneDictationPreview
        val old = preview.lineFor(capture)?.takeIf { it.owner == client.currentChatOwner() }
        val before = if (old?.localMessageId == null) drafts.value[owner]?.text.orEmpty().trim() else ""
        val previousWords = old?.takeIf { it.localMessageId == null }?.text.orEmpty()
        val turn = preview.begin(client.currentChatOwner(), microphone = true)
        capture = turn
        recognizing = turn

        fun current() = recognizing === turn && preview.owns(turn) && turn.owner == client.currentChatOwner()
        fun join(prefix: String, heard: String) = listOf(prefix, heard.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        fun visible(heard: String) = if (before.startsWith('/') || heard.trimStart().startsWith('/')) "" else join(previousWords, heard)
        runtime.speech.dictate(runtime.speechLanguage, onLevel = preview.levelListener(turn), onPartial = { heard ->
            viewModelScope.launch {
                if (current() && heard != UtteranceRecognition.HEARING) {
                    updateDraft(owner, join(before, heard))
                    preview.update(turn, visible(heard), listening = true)
                }
            }
        }) { result ->
            viewModelScope.launch {
                if (!current()) return@launch
                recognizing = null
                val heard = (result as? SpeechResult.Text)?.text?.takeUnless { it.trim() == UtteranceRecognition.HEARING }.orEmpty()
                updateDraft(owner, join(before, heard))
                preview.update(turn, visible(heard), listening = false)
            }
        }
    }

    /**
     * Sends the composer text; slash commands go through the command path. The waiting photos go
     * with a message (never with a command) and come back if the send fails. Clears on success.
     */
    fun send(
        gateway: String? = client.currentGatewayFingerprint,
        session: String? = client.currentSessionKey.value,
        steer: Boolean = false,
    ) {
        val owner = Conversation(gateway, session)
        if (owner != currentConversation() || client.connectionState.value !is ConnectionState.Connected) return
        val originalDraft = drafts.value[owner]
        val text = originalDraft?.text.orEmpty().trim()
        val attachedTo = owner.gateway?.let { gateway -> owner.session?.let { key -> AttachmentOwner(gateway, key) } }
        val stop = text.equals("/stop", ignoreCase = true)
        val stopRun = if (stop) client.stoppableRunId else null
        val queueMode = when {
            stop -> null
            steer -> ChatQueueMode.Steer
            else -> client.composerQueueMode()
        }
        val command = text.startsWith("/")
        val selection = client.selectionStamp
        val preview = runtime.phoneDictationPreview
        val turn = capture?.takeIf { it.owner == client.currentChatOwner() }
        val pendingWords = preview.lineFor(turn)
        if (pendingWords?.localMessageId != null || owner in pendingSends.getAndUpdate { it + owner }) return
        val photoBatch = if (!command && attachedTo != null) {
            runtime.phonePhotoDrafts.begin(attachedTo, runtime::takeStagedPhotos) ?: run {
                pendingSends.update { it - owner }
                return
            }
        } else null
        val photos = photoBatch?.images.orEmpty()
        if (text.isEmpty() && photos.isEmpty()) {
            pendingSends.update { it - owner }
            return
        }
        val parts = listOfNotNull(originalDraft?.part) + photos.map { it.draftPart }
        val attempt = attempts[owner]?.takeIf { it.parts == parts } ?: Attempt(parts).also { attempts[owner] = it }
        sendProblems.update { it - owner }
        var delivered = false
        val messageText = photos.photoMessageText(text)
        recognizing = null
        val localId = if (!command && turn != null && pendingWords != null) preview.sending(turn, pendingWords.text) else null
        if (localId == null) endCapture()
        if (!stop && queueMode != ChatQueueMode.FollowUp) runtime.tts.stop()
        viewModelScope.launch {
            val sent =
                owner == currentConversation() &&
                    runCatching {
                        if (command) client.sendSlashCommand(
                            text, expectedGateway = owner.gateway, expectedSession = owner.session,
                            expectedSelection = selection, queueMode = queueMode, requestId = attempt.id,
                            expectedStopRun = stopRun,
                        ) else client.sendMessage(
                            messageText, photos.map { it.image }, expectedGateway = owner.gateway,
                            expectedSession = owner.session ?: OpenClawClient.MAIN_SESSION, localMessageId = localId,
                            expectedSelection = selection, queueMode = queueMode, requestId = attempt.id,
                        )
                    }.getOrDefault(false)
            if (stop && sent && owner == currentConversation() && selection == client.selectionStamp &&
                (client.stoppableRunId == null || client.stoppableRunId == stopRun)
            ) runtime.tts.stop()
            delivered = sent
            if (!sent && turn != null && pendingWords != null && preview.owns(turn) &&
                drafts.value[owner] === originalDraft && owner == currentConversation()
            ) {
                preview.update(turn, pendingWords.text, listening = false)
            } else {
                preview.end(turn)
                if (capture === turn) capture = null
            }
            if (sent) {
                attempts.remove(owner, attempt)
                drafts.update { if (it[owner] === originalDraft) it - owner else it }
                if (photos.isNotEmpty() && owner == currentConversation()) runtime.notePhotos(messageText, photos.map { it.preview })
            }
        }.invokeOnCompletion {
            photoBatch?.let { runtime.phonePhotoDrafts.finish(it, delivered, runtime::restoreStagedPhotos) }
            if (!delivered) {
                val reason = when {
                    stop -> runtime.displayText(com.jsos.phone.R.string.hint_stop_unknown, "Stopp nicht bestätigt.")
                    photos.isEmpty() -> runtime.displayText(com.jsos.phone.R.string.hint_send_failure, "Versand nicht bestätigt. Bitte Verlauf prüfen, bevor du erneut sendest.")
                    else -> runtime.displayText(com.jsos.phone.R.string.hint_photo_unsure, "Fotoversand nicht bestätigt. Die Bilder sind in diesem Chat wieder verfügbar.")
                }
                sendProblems.update { it + (owner to reason) }
            }
            pendingSends.update { it - owner }
        }
    }

    private val pendingStops = mutableSetOf<Conversation>()

    fun stopReply(gateway: String?, session: String?) {
        val owner = Conversation(gateway, session)
        if (owner != currentConversation() || !pendingStops.add(owner)) return
        val selection = client.selectionStamp
        val target = client.stoppableRunId
        viewModelScope.launch {
            try {
                val stopped = client.stopCurrentRun(gateway, session, selection, target)
                if (owner == currentConversation() && selection == client.selectionStamp) {
                    if (stopped) {
                        if (client.stoppableRunId == null || client.stoppableRunId == target) runtime.tts.stop()
                    } else sendProblems.update { it + (owner to runtime.displayText(com.jsos.phone.R.string.hint_stop_unknown, "Stopp nicht bestätigt.")) }
                }
            } finally {
                pendingStops.remove(owner)
            }
        }
    }

    /** Drops the photos waiting for the next message. */
    fun dropPhoto() {
        attachmentOwner()?.let(runtime.phonePhotoDrafts::take)
        runtime.dropStagedPhotos()
    }

    /** Composer camera button: a picture from the glasses goes into this session. */
    fun takePhoto() {
        val owner = attachmentOwner()
        runtime.captureChatGlassesPhoto(
            stage = { photo -> owner != null && stagePhonePhoto(owner, photo) },
            result = { _, message -> if (owner == attachmentOwner()) lastPhoto.value = message },
        )
    }

    /** Header speaker switch: reply mode TEXT <-> SPEAK (persisted by the runtime). */
    fun toggleSpeak() = runtime.tts.toggle()

    fun refreshConversation() {
        val owner = currentConversation()
        viewModelScope.launch {
            if (owner == currentConversation() && owner.session != null) client.loadHistory(owner.session)
        }
    }

    fun refreshContext() {
        viewModelScope.launch { runCatching { client.refreshSessions() } }
        refreshModels()
    }

    fun openAccess(gateway: String?, session: String?) {
        val owner = Conversation(gateway, session)
        if (gateway == null || session == null || owner != currentConversation()) return
        val old = access.value?.takeIf { it.owner == owner }
        if (old?.busy == true) return
        val request = AccessRead(owner, old?.value, busy = true)
        access.value = request
        viewModelScope.launch { readAccess(request, gateway, session) }
    }

    private suspend fun readAccess(request: AccessRead, gateway: String, session: String, problem: String? = null) {
        val value = try {
            client.readSessionAccess(gateway, session)
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            null
        }
        finishAccess(request, value, problem ?: if (value == null) "Kein bestätigter Zugriff vom Gateway." else null)
    }

    fun selectAccess(gateway: String?, session: String?, shown: ChatAccessState, mode: String?) {
        val old = access.value ?: return
        val expected = old.value ?: return
        if (gateway == null || session == null || old.owner != Conversation(gateway, session) ||
            old.owner != currentConversation() || old.toUi() != shown ||
            old.busy || expected.pending || !expected.canChange || expected.selected == mode ||
            (mode == "full" && !expected.canSelectFull)
        ) return
        val request = old.copy(busy = true, problem = null)
        access.value = request
        viewModelScope.launch {
            try {
                finishAccess(request, client.setSessionAccess(expected, mode))
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                if (access.value === request && request.owner == currentConversation()) {
                    readAccess(request, gateway, session, "Änderung nicht bestätigt.")
                }
            }
        }
    }

    private fun finishAccess(request: AccessRead, value: SessionAccess?, problem: String? = null) {
        if (access.value === request && request.owner == currentConversation()) {
            access.value = AccessRead(request.owner, value, problem = problem)
        }
    }

    fun refreshAgents() {
        viewModelScope.launch { readAgents() }
    }

    private suspend fun readAgents() {
        val gateway = client.currentGatewayFingerprint ?: return
        val result = client.listAgents() ?: return
        if (client.currentGatewayFingerprint == gateway) roster.value = Roster(gateway, result)
    }

    private fun agentFor(info: SessionInfo?, key: String?, catalog: AgentCatalog?): String? {
        val scoped = key?.split(':', limit = 3)?.takeIf { it.size == 3 && it[0] == "agent" }?.get(1)
        return (info?.agentId ?: scoped ?: catalog?.defaultId)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    }

    private fun agentsFor(
        sessions: List<SessionInfo>,
        selected: String?,
        catalog: AgentCatalog?,
    ): List<ChatAgentChoice> {
        val labels = linkedMapOf<String, String>()
        catalog?.agents?.forEach { agent -> labels[agent.id.lowercase()] = agent.name?.takeIf { it.isNotBlank() } ?: agent.id }
        val agentsWithSessions = sessions.asSequence()
            .filter(SessionNames::shouldShowInPicker)
            .mapNotNull { agentFor(it, it.key, catalog) }
            .toSet()
        agentsWithSessions.forEach { labels.putIfAbsent(it, it) }
        selected?.let { labels.putIfAbsent(it, it) }
        return labels.map { (id, name) ->
            ChatAgentChoice(
                id, name, selected = id == selected,
                enabled = id == selected || id in agentsWithSessions || mainForAgent(id, catalog) != null,
            )
        }
    }

    /** Only the gateway's advertised, per-agent main session is safe to open without a roster row. */
    private fun mainForAgent(id: String, catalog: AgentCatalog?): String? {
        if (catalog == null || catalog.agents.none { it.id.equals(id, ignoreCase = true) }) return null
        if (catalog.scope != "per-sender" || !AGENT_TOKEN.matches(id) || !AGENT_TOKEN.matches(catalog.mainKey)) return null
        return "agent:$id:${catalog.mainKey}"
    }

    fun selectAgent(id: String) {
        val gateway = client.currentGatewayFingerprint ?: return
        val catalog = roster.value?.takeIf { it.gateway == gateway }?.catalog
        val sessions = client.sessions.value
        val hidden = runtime.hiddenSessions.value
        val open = client.currentSessionKey.value
        val currentAgent = agentFor(sessions.firstOrNull { it.key == open }, open, catalog)
        if (id == currentAgent) return
        if (currentAgent != null && open != null) previousSession[gateway to currentAgent] = open
        val candidates = sessions.filter { SessionNames.shouldShowInPicker(it) && agentFor(it, it.key, catalog) == id }
        val visible = candidates.filter { it.key !in hidden }
        val last = previousSession[gateway to id]
        // An explicit agent choice can open its only chat without changing its visibility in any list.
        val target = visible.firstOrNull { it.key == last }?.key
            ?: visible.maxByOrNull { it.updatedAt ?: 0L }?.key
            ?: mainForAgent(id, catalog)
            ?: candidates.firstOrNull { it.key == last }?.key
            ?: candidates.maxByOrNull { it.updatedAt ?: 0L }?.key
            ?: return
        openSession(target)
    }

    /** SESSION row: open another visible session. */
    fun selectSession(key: String) {
        if (key !in runtime.hiddenSessions.value) openSession(key)
    }

    private fun openSession(key: String) {
        if (client.currentSessionKey.value != key) endCapture()
        client.switchSession(key)
    }

    /** Keep the active session visible in the header while changing picker visibility. */
    fun hideSession(key: String) {
        if (key != client.currentSessionKey.value) runtime.setSessionHidden(key, hidden = true)
    }

    fun showSession(key: String) = runtime.setSessionHidden(key, hidden = false)

    /** MODEL row: the chosen model goes to the session as `/model <ref>`, as in JSOS 2.x. */
    fun selectModel(ref: String) {
        val key = modelKey(ref)
        if (key in runtime.hiddenModels.value) return
        val option =
            client.modelOptions.value.options
                .firstOrNull { modelKey(it.ref) == key && it.selectable } ?: return
        viewModelScope.launch { runCatching { client.sendSlashCommand(option.command) } }
    }

    fun hideModel(ref: String) {
        val key = modelKey(ref)
        if (key != client.modelOptions.value.currentRef?.let(::modelKey)) {
            runtime.setModelHidden(key, hidden = true)
        }
    }

    fun showModel(ref: String) = runtime.setModelHidden(modelKey(ref), hidden = false)

    private fun modelKey(ref: String): String = ref.trim().lowercase()

    fun refreshModels() {
        viewModelScope.launch { runCatching { client.refreshModels() } }
    }

    fun selectThinking(level: String) {
        val value = modeToken(level) ?: return
        if (value !in thinkingChoices(client.modelOptions.value.thinkingLevels)) return
        viewModelScope.launch { runCatching { client.sendSlashCommand("/think $value") } }
    }

    fun selectFastMode(mode: String) {
        val value = modeToken(mode) ?: return
        if (value !in ChatUiState.FAST_MODES) return
        val current = client.modelOptions.value
        val active = current.currentRef?.let(::modelKey)
        if (current.options.firstOrNull { modelKey(it.ref) == active }?.supportsFastMode == false) return
        viewModelScope.launch { runCatching { client.sendSlashCommand("/fast $value") } }
    }

    fun loadOlder() {
        viewModelScope.launch {
            val more = runCatching { client.loadMoreHistory() }.getOrNull() ?: return@launch
            if (!more.hasMore) exhausted.value = true
        }
    }

    private fun chatState(
        pickers: Pickers,
        feed: FeedSnapshot,
        composer: ComposerState,
        noMore: Boolean,
        speakAndPhotos: PhotoState,
    ): ChatUiState {
        val (speak, glasses, phoneDrafts) = speakAndPhotos
        val (link, hiddenSessions, hiddenModels, fetched, accessRead) = pickers
        val catalog = fetched?.takeIf { it.gateway == link.gatewayFingerprint }?.catalog
        val activeModel = feed.models.currentRef?.let(::modelKey)
        val activeUsage = link.sessions.firstOrNull { it.key == link.sessionKey }?.usage
        val activeOption = feed.models.options.firstOrNull { modelKey(it.ref) == activeModel }
        val connected = link.connection is ConnectionState.Connected
        val sessionName = sessionDisplayName(link.sessionKey, link.sessions)
        val selectedAgent = agentFor(link.sessions.firstOrNull { it.key == link.sessionKey }, link.sessionKey, catalog)
        val agentChoices = agentsFor(link.sessions, selectedAgent, catalog)
        val agentName = agentChoices.firstOrNull { it.selected }?.name ?: sessionName
        val assistantLabel = agentName.uppercase()
        val answer = feed.messages.answerIndex()
        val missingImage = runtime.displayText(com.jsos.phone.R.string.reply_picture_unavailable, "Image unavailable")
        val bubbles =
            feed.messages.mapIndexed { index, message ->
                val fromUser = message.role == Role.User
                val writing = !fromUser && index == answer && feed.activity == AgentActivity.Writing
                ChatBubble(
                    author = if (fromUser) Author.You else Author.Assistant,
                    label = (if (fromUser) "YOU" else assistantLabel) + if (message.voice) " · VOICE" else "",
                    text = message.presentedText(missingImage, writing),
                    delivery = message.followUp?.name,
                hasReplyImages = message.images.isNotEmpty(),
                    id = message.id,
                    sentAtMillis = message.timestamp.takeIf { message.timestampKnown && it > 0L },
                    kind = if (fromUser && message.content.startsWith("/")) MessageKind.Command else MessageKind.Text,
                    streaming = writing,
                )
            }
        val thinking =
            if (feed.activity == AgentActivity.Thinking) {
                val text = feed.task?.let { "Working · $it" } ?: "…"
                listOf(ChatBubble(Author.Assistant, assistantLabel, text, streaming = true))
            } else {
                emptyList()
            }
        return ChatUiState(
            sessionName = sessionName,
            access = accessRead?.takeIf { connected && it.owner == Conversation(link.gatewayFingerprint, link.sessionKey) }
                ?.toUi() ?: ChatAccessState(),
            agents = agentChoices,
            agentName = agentName,
            sessionKey = link.sessionKey,
            gatewayFingerprint = link.gatewayFingerprint,
            sessionReady = connected && feed.activity == AgentActivity.Ready,
            model = feed.models.currentLabel,
            supportsFastMode = activeOption?.supportsFastMode,
            effectiveFastMode = feed.models.effectiveFastMode ?: activeOption?.effectiveFastMode,
            context = ChatContextState(activeOption?.contextWindow, activeUsage?.contextTokens, activeUsage?.totalTokens, activeUsage?.totalTokensFresh),
            sessions = sessionChoices(link, hiddenSessions, catalog),
            pendingPhotos = if (link.gatewayFingerprint != null && link.sessionKey != null) {
                val owner = AttachmentOwner(link.gatewayFingerprint, link.sessionKey)
                glasses.count { it.owner == owner } + phoneDrafts[owner].orEmpty().size
            } else 0,
            models =
                feed.models.options.map {
                    ModelChoice(
                        label = it.label,
                        detail = listOfNotNull(
                            it.description.takeIf { detail -> detail.isNotBlank() && !detail.equals(it.provider, ignoreCase = true) },
                            it.contextWindow?.let { window -> "Kontext · ${formatTokenCount(window)} Token" }
                                ?: "Kontext · Nicht vom Gateway gemeldet",
                        ).joinToString(" · "),
                        ref = it.ref,
                        selected = modelKey(it.ref) == activeModel,
                        provider = it.provider,
                        hidden = modelKey(it.ref) in hiddenModels,
                        selectable = it.selectable,
                    )
                },
            messages = bubbles + thinking,
            olderCount = 0,
            composerText = composer.drafts[Conversation(link.gatewayFingerprint, link.sessionKey)]?.text.orEmpty(),
            sendPending = Conversation(link.gatewayFingerprint, link.sessionKey) in composer.pending,
            sendProblem = composer.problems[Conversation(link.gatewayFingerprint, link.sessionKey)],
            offline = !connected,
            speakReplies = speak,
            hasOlder = connected && !noMore && feed.messages.size >= OpenClawClient.HISTORY_PAGE,
            thinkingLevel = modeToken(feed.models.thinkingLevel),
            fastMode = modeToken(feed.models.fastMode),
            thinkingLevels = thinkingChoices(feed.models.thinkingLevels),
        )
    }

    private fun thinkingChoices(advertised: List<String>): List<String> {
        val levels = advertised.mapNotNull(::modeToken)
        val supported =
            levels.ifEmpty {
                HudMenus.THINK.map { it.second.removePrefix("/think ") }.filterNot { it == "on" }
            }
        return (listOf("default") + supported).distinct()
    }

    private fun modeToken(value: String?): String? =
        value?.trim()?.lowercase()?.takeIf(modePattern::matches)

    /** The picker's sessions (the Home chips' rule), the open one first if the rule leaves it out. */
    private fun sessionChoices(
        link: LinkSnapshot,
        hidden: Set<String>,
        catalog: AgentCatalog?,
    ): List<SessionChoice> {
        val listed = link.sessions.filter { SessionNames.shouldShowInPicker(it) }
        val open =
            link.sessionKey
                ?.takeIf { key -> listed.none { it.key == key } }
                ?.let { key -> listOf(link.sessions.firstOrNull { it.key == key } ?: SessionInfo(key)) }
                .orEmpty()
        val choices = open + listed
        val duplicateNames = choices.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys
        val now = System.currentTimeMillis()
        return choices.map { info ->
            val selected = info.key == link.sessionKey
            val unread = link.unread[info.key] ?: 0
            SessionChoice(
                name = info.name,
                key = info.key,
                agentId = agentFor(info, info.key, catalog),
                detail =
                    when {
                        selected -> "open"
                        unread > 0 -> "$unread new"
                        else ->
                            info.updatedAt
                                ?.takeIf { info.name in duplicateNames }
                                ?.let { HudMenus.relativeTime(it, now) }
                                .orEmpty()
                    },
                selected = selected,
                hidden = info.key in hidden,
            )
        }
    }
}

private val AGENT_TOKEN = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,127}")
