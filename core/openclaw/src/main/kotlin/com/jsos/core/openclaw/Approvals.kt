package com.jsos.core.openclaw

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Where an approval comes from; each kind has its own list and its own way to be answered. */
enum class ApprovalKind { EXEC, SYSTEM_AGENT, PLUGIN }

object ApprovalDecisions {
    const val ALLOW_ONCE = "allow-once"
    const val ALLOW_ALWAYS = "allow-always"
    const val DENY = "deny"
}

/** Something an agent wants to do and waits for a person to allow. */
data class PendingApproval(
    val id: String,
    val kind: ApprovalKind,
    /** The command as the gateway shows it (its preview first); null for a plugin's action. */
    val command: String? = null,
    /** A system agent's or a plugin's own words for what it wants. */
    val title: String? = null,
    val description: String? = null,
    /** A plugin's longer detail. */
    val detail: String? = null,
    val cwd: String? = null,
    /** Where the command runs ("gateway", "node", "sandbox"), not a host name. */
    val host: String? = null,
    val agentId: String? = null,
    /** The gateway's warning, or a plugin's severity when it is more than "info". */
    val warning: String? = null,
    /** The decisions the gateway takes for this one; deny is always among them. */
    val decisions: List<String> = listOf(ApprovalDecisions.ALLOW_ONCE, ApprovalDecisions.DENY),
    val expiresAtMs: Long? = null,
    val commandTruncated: Boolean = false,
    val review: ApprovalReview? = null,
    val descriptionTruncated: Boolean = false,
    val detailTruncated: Boolean = false,
    val requiresPhone: Boolean = false,
)

/** Only Core holds the verbatim request. Never serialize it into an HUD document or a log. */
class ApprovalReview(
    val command: String?, val cwd: String?, val host: String?, val agent: String?,
    val title: String?, val description: String?, val detail: String?, val warning: String?,
    val allowOnce: Boolean,
)

data class QuestionOption(
    val label: String,
    val description: String? = null,
)

data class QuestionItem(
    val questionId: String,
    val header: String,
    val question: String,
    val options: List<QuestionOption>,
    val multiSelect: Boolean = false,
    /** An answer in one's own words is allowed (2.x OTHER); always so when there are no options. */
    val isOther: Boolean = false,
    /** The answer is a secret: it is never shown or logged. */
    val isSecret: Boolean = false,
)

/** An agent's question to a person (ask_user): one to three items, all to be answered at once. */
data class PendingQuestion(
    val id: String,
    val questions: List<QuestionItem>,
    val agentId: String? = null,
    val expiresAtMs: Long,
)

/**
 * The approvals and questions the gateway waits on a person for (JSOS 2.x's HUD cards): loaded
 * when the link comes up, kept current from the gateway's events, dropped when they expire or the
 * link goes, and answered with the method each kind takes. The gateway counts a malformed answer
 * as a denial, so nothing here guesses a method or sends a decision the gateway did not offer.
 */
class Approvals(
    private val client: OpenClawClient,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
) {
    private val _approvals = MutableStateFlow<List<PendingApproval>>(emptyList())

    /** Waiting approvals, oldest first; the first is the one a surface shows. */
    val approvals: StateFlow<List<PendingApproval>> = _approvals.asStateFlow()

    private val _questions = MutableStateFlow<List<PendingQuestion>>(emptyList())

    /** Waiting questions, oldest first. */
    val questions: StateFlow<List<PendingQuestion>> = _questions.asStateFlow()

    private var expiry: Job? = null

    fun start() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { client.rawEvents.collect(::onEvent) }
        scope.launch {
            client.connectionState
                .map { it is ConnectionState.Connected }
                .distinctUntilChanged()
                .collect { up -> if (up) reload() else clear() }
        }
    }

    private val deciding = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val retired = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    suspend fun decide(id: String, decision: String): String? {
        val shown = _approvals.value.firstOrNull { it.id == id } ?: return "No longer waiting"
        return decideShown(shown, decision, false)
    }

    suspend fun decideShown(approval: PendingApproval, decision: String, fullyDisplayed: Boolean): String? {
        val id = approval.id
        val allowed = if (decision == ApprovalDecisions.ALLOW_ONCE && approval.requiresPhone) {
            fullyDisplayed && approval.review?.allowOnce == true
        } else decision in approval.decisions
        if (!allowed) return "Not offered for this one"
        if (!deciding.add(id)) return "Decision pending"
        return try {
            resolveApproval(approval, decision)
        } finally {
            deciding.remove(id)
        }
    }

    private fun current(approval: PendingApproval): Boolean =
        approval.id !in retired && _approvals.value.any { it === approval } &&
            (approval.expiresAtMs?.let { it > clock() } ?: true)

    private suspend fun resolveApproval(approval: PendingApproval, decision: String): String? {
        val id = approval.id
        if (approval.expiresAtMs?.let { it <= clock() } == true) {
            prune()
            return "Expired"
        }
        if (!current(approval)) return "No longer waiting"
        val params =
            buildJsonObject {
                put("id", id)
                // `approval.resolve` is closed: exactly id, kind and decision, or it counts as a denial.
                if (approval.kind == ApprovalKind.SYSTEM_AGENT) put("kind", SYSTEM_AGENT_KIND)
                put("decision", decision)
            }
        val method =
            when (approval.kind) {
                ApprovalKind.EXEC -> Methods.EXEC_APPROVAL_RESOLVE
                ApprovalKind.SYSTEM_AGENT -> Methods.APPROVAL_RESOLVE
                ApprovalKind.PLUGIN -> Methods.PLUGIN_APPROVAL_RESOLVE
            }
        val response = runCatching { client.requestDecision(method, params) { current(approval) } }.getOrNull()
            ?: return "Gateway did not answer"
        if (!response.ok) return response.errorMessage ?: "Gateway refused"
        log("approval ${approval.kind} answered: $decision")
        if (_approvals.value.any { it === approval }) remove(approvalId = id)
        return null
    }

    /**
     * Answers question [id]: for every item its chosen labels, or its own words where allowed.
     * Null when the gateway took it, otherwise why not.
     */
    suspend fun answer(
        id: String,
        answers: Map<String, List<String>>,
    ): String? {
        val question = _questions.value.firstOrNull { it.id == id } ?: return "No longer waiting"
        if (question.expiresAtMs <= clock()) {
            prune()
            return "Expired"
        }
        val normalized = linkedMapOf<String, List<String>>()
        for (item in question.questions) {
            val values =
                answers[item.questionId]
                    .orEmpty()
                    .mapNotNull { clean(it, MAX_ANSWER_CHARS) }
                    .distinct()
            val labels = item.options.map { it.label }
            val valid =
                values.isNotEmpty() &&
                    (item.multiSelect || values.size == 1) &&
                    values.all { it in labels || item.isOther }
            if (!valid) return "Answer every question"
            normalized[item.questionId] = values
        }
        val params =
            buildJsonObject {
                put("id", id)
                putJsonObject("answers") {
                    putJsonObject("answers") {
                        normalized.forEach { (key, values) -> putJsonArray(key) { values.forEach { add(it) } } }
                    }
                }
                put("resolvedBy", RESOLVED_BY)
            }
        return resolveQuestion(id, params, "answered")
    }

    /** Declines to answer question [id]; the agent learns it was cancelled. */
    suspend fun cancel(id: String): String? {
        if (_questions.value.none { it.id == id }) return "No longer waiting"
        val params =
            buildJsonObject {
                put("id", id)
                put("cancel", true)
                put("resolvedBy", RESOLVED_BY)
            }
        return resolveQuestion(id, params, "cancelled")
    }

    private suspend fun resolveQuestion(
        id: String,
        params: JsonObject,
        what: String,
    ): String? {
        val response =
            runCatching { client.request(Methods.QUESTION_RESOLVE, params) }.getOrNull()
                ?: return "Gateway did not answer"
        if (!response.ok) return response.errorMessage ?: "Gateway refused"
        log("question $what")
        remove(questionId = id)
        return null
    }

    // ---- the gateway's side ----

    private fun onEvent(event: GatewayFrame.Event) {
        val payload = event.payload ?: return
        when (event.name) {
            Events.EXEC_APPROVAL_REQUESTED -> parseApproval(payload, ApprovalKind.EXEC)?.let(::add)
            Events.SYSTEM_AGENT_APPROVAL_REQUESTED -> parseApproval(payload, ApprovalKind.SYSTEM_AGENT)?.let(::add)
            Events.PLUGIN_APPROVAL_REQUESTED -> parseApproval(payload, ApprovalKind.PLUGIN)?.let(::add)
            Events.EXEC_APPROVAL_RESOLVED,
            Events.SYSTEM_AGENT_APPROVAL_RESOLVED,
            Events.PLUGIN_APPROVAL_RESOLVED,
            -> payload.string("id")?.let { remove(approvalId = it) }
            Events.QUESTION_REQUESTED -> parseQuestion(payload)?.let(::add)
            Events.QUESTION_RESOLVED -> payload.string("id")?.let { remove(questionId = it) }
            else -> Unit
        }
    }

    /** After (re)connecting: what waits already. Events that came meanwhile stay. */
    private suspend fun reload() {
        val gateway = client.gatewaySelection.value
        val listed =
            LISTS.flatMap { (kind, method) ->
                val response = runCatching { client.request(method, JsonObject(emptyMap())) }.getOrNull()
                if (response == null || !response.ok) {
                    log("approval list $kind not loaded")
                    emptyList()
                } else {
                    response.items
                        .orEmpty()
                        .mapNotNull { (it as? JsonObject)?.let { item -> parseApproval(item, kind) } }
                }
            }
        val response = runCatching { client.request(Methods.QUESTION_LIST, JsonObject(emptyMap())) }.getOrNull()
        val asked =
            if (response == null || !response.ok) {
                log("question list not loaded")
                emptyList()
            } else {
                response.payload
                    .arrayOrNull("questions")
                    .orEmpty()
                    .mapNotNull { (it as? JsonObject)?.let(::parseQuestion) }
            }
        if (gateway != client.gatewaySelection.value || client.connectionState.value !is ConnectionState.Connected) return
        val now = clock()
        _approvals.update { current ->
            (current + listed).distinctBy { it.id }.filter { it.id !in retired && (it.expiresAtMs?.let { at -> at > now } ?: true) }
        }
        _questions.update { current -> (asked + current).distinctBy { it.id }.filter { it.expiresAtMs > now } }
        log("waiting: ${_approvals.value.size} approval(s), ${_questions.value.size} question(s)")
        armExpiry()
    }

    private fun clear() {
        retired.clear()
        _approvals.value = emptyList()
        _questions.value = emptyList()
        armExpiry()
    }

    private fun add(approval: PendingApproval) {
        if (approval.id in retired || approval.expiresAtMs?.let { it <= clock() } == true) return
        _approvals.update { current ->
            val index = current.indexOfFirst { it.id == approval.id }
            if (index < 0) current + approval else current.toMutableList().also { it[index] = approval }
        }
        log("approval ${approval.kind} waiting")
        armExpiry()
    }

    private fun add(question: PendingQuestion) {
        if (question.expiresAtMs <= clock()) return
        _questions.update { current ->
            val index = current.indexOfFirst { it.id == question.id }
            if (index < 0) current + question else current.toMutableList().also { it[index] = question }
        }
        log("question waiting")
        armExpiry()
    }

    private fun remove(
        approvalId: String? = null,
        questionId: String? = null,
    ) {
        approvalId?.let { id ->
            retired.add(id)
            _approvals.update { current -> current.filterNot { it.id == id } }
        }
        questionId?.let { id -> _questions.update { current -> current.filterNot { it.id == id } } }
        armExpiry()
    }

    /** The gateway does not always say when one ran out: they go at their time here. */
    private fun prune() {
        val now = clock()
        _approvals.update { current -> current.filter { it.expiresAtMs?.let { at -> at > now } ?: true } }
        _questions.update { current -> current.filter { it.expiresAtMs > now } }
        armExpiry()
    }

    @Synchronized
    private fun armExpiry() {
        expiry?.cancel()
        expiry = null
        val next =
            (_approvals.value.mapNotNull { it.expiresAtMs } + _questions.value.map { it.expiresAtMs }).minOrNull()
                ?: return
        expiry =
            scope.launch {
                delay((next - clock()).coerceAtLeast(0L) + EXPIRY_SLACK_MS)
                prune()
            }
    }

    internal companion object {
        const val SYSTEM_AGENT_KIND = "system-agent"
        const val RESOLVED_BY = "jsos-hud"

        /** 2.x's limits for what a card carries. */
        const val MAX_COMMAND_CHARS = 1_600
        const val MAX_DETAIL_CHARS = 320
        const val MAX_QUESTION_CHARS = 480
        const val MAX_OPTION_CHARS = 96
        const val MAX_OPTION_DESCRIPTION_CHARS = 180
        const val MAX_ANSWER_CHARS = 2_000
        const val MAX_QUESTIONS = 3
        const val MAX_OPTIONS = 4
        const val MAX_HEADER_CHARS = 12
        private const val EXPIRY_SLACK_MS = 50L

        private val LISTS =
            listOf(
                ApprovalKind.EXEC to Methods.EXEC_APPROVAL_LIST,
                ApprovalKind.SYSTEM_AGENT to Methods.SYSTEM_AGENT_APPROVAL_LIST,
                ApprovalKind.PLUGIN to Methods.PLUGIN_APPROVAL_LIST,
            )

        /** An approval record as the events and the lists carry it: `{id, request, expiresAtMs}`. */
        fun parseApproval(
            record: JsonObject,
            kind: ApprovalKind,
        ): PendingApproval? {
            val id = record.string("id") ?: return null
            val request = record.objectOrNull("request") ?: return null
            val plan = request.objectOrNull("systemRunPlan")
            val candidates = listOfNotNull(
                request.string("commandPreview"), plan.string("commandPreview"),
                request.string("command"), plan.string("commandText"),
            )
            val full = request.string("command")?.takeIf { it.isNotBlank() } ?: plan.string("commandText")?.takeIf { it.isNotBlank() }
            val command = clean(full ?: candidates.firstOrNull(), MAX_COMMAND_CHARS)
            val cwd = request.string("cwd") ?: plan.string("cwd")
            val agent = request.string("agentId") ?: plan.string("agentId")
            val description = request.string("description")
            val detail = request.string("detail")
            val shortened = candidates.any { it.length > MAX_COMMAND_CHARS } || request.boolean("commandTruncated") ||
                (kind == ApprovalKind.EXEC && full == null)
            val descriptionCut = (description?.length ?: 0) > MAX_DETAIL_CHARS || request.boolean("descriptionTruncated")
            val detailCut = (detail?.length ?: 0) > MAX_DETAIL_CHARS || request.boolean("detailTruncated")
            val phone = shortened || descriptionCut || detailCut || record.boolean("truncated") || request.boolean("truncated") ||
                (full != null && full != command && full.isNotBlank()) ||
                listOf(cwd, request.string("title"), request.string("warningText")).any { (it?.length ?: 0) > MAX_DETAIL_CHARS } ||
                (agent?.length ?: 0) > 128 || (request.string("host")?.length ?: 0) > 64
            val offered =
                request
                    .arrayOrNull("allowedDecisions")
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase() }
                    ?.distinct()
            val decisions =
                when {
                    phone -> emptyList()
                    // 2.x: a command nobody can read is only ever denied.
                    kind == ApprovalKind.EXEC && command == null -> emptyList()
                    offered != null -> offered
                    // The gateway's own defaults when a plugin names none.
                    kind == ApprovalKind.PLUGIN ->
                        listOf(ApprovalDecisions.ALLOW_ONCE, ApprovalDecisions.ALLOW_ALWAYS)
                    else -> listOf(ApprovalDecisions.ALLOW_ONCE)
                }.filter { it != ApprovalDecisions.DENY } + ApprovalDecisions.DENY
            val severity =
                request
                    .string("severity")
                    ?.lowercase()
                    ?.takeIf { it != "info" }
                    ?.uppercase()
            val sourceComplete = !record.boolean("truncated") && !request.boolean("truncated") &&
                !request.boolean("commandTruncated") && !request.boolean("detailTruncated") &&
                !request.boolean("descriptionTruncated") && (kind != ApprovalKind.EXEC || full != null) &&
                listOf(full, cwd, agent, request.string("host"), description, detail, request.string("warningText")).none { field ->
                    field?.any { (it.isISOControl() && it !in "\n\t") || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' } == true
                }
            return PendingApproval(
                id = id,
                kind = kind,
                command = command,
                title = clean(request.string("title"), MAX_DETAIL_CHARS),
                description = clean(request.string("description"), MAX_DETAIL_CHARS),
                detail = clean(request.string("detail"), MAX_DETAIL_CHARS),
                cwd = clean(request.string("cwd") ?: plan.string("cwd"), MAX_DETAIL_CHARS),
                host = clean(request.string("host"), 64),
                agentId = clean(request.string("agentId") ?: plan.string("agentId"), 128),
                warning = if (shortened) "Command truncated. Approval disabled." else clean(request.string("warningText") ?: severity, MAX_DETAIL_CHARS),
                commandTruncated = shortened,
                requiresPhone = phone,
                detailTruncated = detailCut,
                descriptionTruncated = descriptionCut,
                review = ApprovalReview(
                    full, cwd, request.string("host"), agent, request.string("title"), description, detail,
                    request.string("warningText") ?: severity,
                    sourceComplete && (offered == null || ApprovalDecisions.ALLOW_ONCE in offered),
                ),
                decisions = decisions,
                expiresAtMs = record.long("expiresAtMs") ?: request.long("expiresAtMs"),
            )
        }

        /** A question record: `{id, status, expiresAtMs, questions: [...]}`; null unless it still waits. */
        fun parseQuestion(record: JsonObject): PendingQuestion? {
            if (record.string("status")?.lowercase().let { it != null && it != "pending" }) return null
            val id = record.string("id") ?: return null
            val expiresAtMs = record.long("expiresAtMs") ?: return null
            val items =
                record
                    .arrayOrNull("questions")
                    .orEmpty()
                    .take(MAX_QUESTIONS)
                    .mapNotNull { element ->
                        val source = element as? JsonObject ?: return@mapNotNull null
                        val questionId = clean(source.string("questionId"), 64) ?: return@mapNotNull null
                        val text = clean(source.string("question"), MAX_QUESTION_CHARS) ?: return@mapNotNull null
                        val options =
                            source
                                .arrayOrNull("options")
                                .orEmpty()
                                .take(MAX_OPTIONS)
                                .mapNotNull { option ->
                                    val obj = option as? JsonObject ?: return@mapNotNull null
                                    QuestionOption(
                                        label = clean(obj.string("label"), MAX_OPTION_CHARS) ?: return@mapNotNull null,
                                        description = clean(obj.string("description"), MAX_OPTION_DESCRIPTION_CHARS),
                                    )
                                }
                        QuestionItem(
                            questionId = questionId,
                            header = clean(source.string("header"), MAX_HEADER_CHARS) ?: "QUESTION",
                            question = text,
                            options = options,
                            multiSelect = source.boolean("multiSelect"),
                            // Without options the only answer is one's own words.
                            isOther = source.boolean("isOther") || options.isEmpty(),
                            isSecret = source.boolean("isSecret"),
                        )
                    }
            if (items.isEmpty()) return null
            return PendingQuestion(
                id = id,
                questions = items,
                agentId = clean(record.string("agentId"), 128),
                expiresAtMs = expiresAtMs,
            )
        }

        /** Printable text only (line breaks and tabs stay), trimmed and cut to [max]; null when empty. */
        fun clean(
            value: String?,
            max: Int,
        ): String? =
            value
                ?.map { if (it == '\n' || it == '\t' || !it.isISOControl()) it else ' ' }
                ?.joinToString("")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.take(max)
    }
}
