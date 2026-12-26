package com.jsos.phone.hud

import com.jsos.phone.R
import com.jsos.core.hud.document.HudDocumentLimits
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.ListRow
import com.jsos.core.openclaw.ApprovalDecisions
import com.jsos.core.openclaw.ApprovalKind
import com.jsos.core.openclaw.PendingApproval
import com.jsos.core.openclaw.PendingQuestion
import com.jsos.core.openclaw.QuestionItem
import com.jsos.core.protocol.HudInputKinds
import com.jsos.phone.ui.clockTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * JSOS 2.x's approval and question cards on the glasses. The first approval the gateway waits on
 * comes first, then the first question; a card stands over everything else on the glasses until it
 * is answered, runs out or is answered elsewhere. What the wearer has chosen is kept here - Core is
 * the truth, as everywhere in V2 - and while a card is up the gestures come here first:
 *
 * - approval: swipes move between ALLOW ONCE and DENY (DENY chosen as it opens), a tap sends the
 *   choice, a double tap denies at once, a hold does nothing;
 * - question: swipes move over the answers and OTHER, a tap marks an answer (only one unless the
 *   question takes several) or, on OTHER, has the phone listen for the wearer's own words, a double
 *   tap takes the chosen answer and goes on to the next question or sends them all, a hold cancels
 *   the question. While the phone listens, a tap, a double tap or a hold stops it.
 *
 * "Allow always" is never offered here: one tap on the glasses is too little for that (2.x).
 */
class HudPrompts(
    private val approvals: StateFlow<List<PendingApproval>>,
    private val questions: StateFlow<List<PendingQuestion>>,
    private val decide: suspend (id: String, decision: String) -> String?,
    private val answer: suspend (id: String, answers: Map<String, List<String>>) -> String?,
    private val cancel: suspend (id: String) -> String?,
    /** Starts listening for an OTHER answer; false when the microphone cannot now. */
    private val onSpeak: (reply: (String?, String?) -> Unit) -> Boolean,
    private val onStopSpeaking: () -> Unit,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
    private val voiceConnection: () -> Pair<String, String>?,
    private val translate: ((Int) -> String)? = null,
    private val decideVisible: (suspend (PendingApproval, String) -> String?)? = null,
) {
    private fun label(id: Int, fallback: String) = translate?.invoke(id) ?: fallback

    /** What the wearer has chosen on the card [id]. */
    private data class Choice(
        val id: String? = null,
        val focused: Int = 0,
        /** The question of a card with several (2.x `1/3`). */
        val page: Int = 0,
        /** The answers marked, by question. */
        val marked: Map<String, List<String>> = emptyMap(),
        /** OTHER answers in the wearer's words, by question. */
        val own: Map<String, String> = emptyMap(),
        /** The question the phone listens for an OTHER answer to. */
        val speaking: String? = null,
        val sending: Boolean = false,
        val problem: String? = null,
    )

    private val choice = MutableStateFlow(Choice())
    private var voiceAttempt = 0L

    /** Something on the card changed; the projection draws it again. */
    val changes: Flow<Unit> = combine(approvals, questions, choice) { _, _, _ -> }

    /** The id of the card up, or null; a new one lights the glasses. */
    val showing: Flow<String?> =
        combine(approvals, questions) { waiting, asked -> waiting.firstOrNull()?.id ?: asked.firstOrNull()?.id }
            .distinctUntilChanged()

    /** True while a card is up: the gestures are its. */
    val active: Boolean get() = approvals.value.isNotEmpty() || questions.value.isNotEmpty()

    fun start() {
        scope.launch { showing.collect { id -> settle(id) } }
    }

    /** The card for the glasses now, or null. */
    fun current(): ListPanel? = currentPage()?.panel

    /** Choice and document are sampled together. These private identifiers never go on the wire. */
    internal sealed interface Subject {
        data class Approval(val value: PendingApproval) : Subject
        data class Item(val value: QuestionItem) : Subject
    }

    internal data class Page(val type: String, val id: String, val step: Int, val panel: ListPanel, val subject: Subject)

    private fun page(approval: PendingApproval, choice: Choice) =
        Page("approval", approval.id, 0, approvalCard(approval, choice), Subject.Approval(approval))

    private fun page(question: PendingQuestion, choice: Choice): Page {
        val step = choice.page.coerceIn(0, question.questions.lastIndex)
        return Page("question", question.id, step, questionCard(question, choice), Subject.Item(question.questions[step]))
    }

    internal fun currentPage(): Page? {
        approvals.value.firstOrNull()?.let { approval ->
            return page(approval, chosen(approval.id))
        }
        val question = questions.value.firstOrNull() ?: return null
        val now = chosen(question.id)
        return page(question, now)
    }

    /** A gesture from the glasses; false when no card is up and it goes on as usual. */
    @Synchronized
    internal fun handle(kind: String, matches: (Page, String?) -> Boolean): Boolean {
        val approval = approvals.value.firstOrNull()
        val question = if (approval == null) questions.value.firstOrNull() else null
        val id = approval?.id ?: question?.id ?: return false
        val shown = chosen(id)
        val page = if (approval != null) page(approval, shown) else page(checkNotNull(question), shown)
        if (!matches(page, voiceConnection()?.first)) return true
        settle(id)
        val now = choice.value
        if (now.sending) return true
        if (approval != null) onApproval(kind, approval, now) else question?.let { onQuestion(kind, it, now) }
        return true
    }

    /** Only the capture started for this card and item can supply its answer. */
    @Synchronized
    private fun heard(
        attempt: Long,
        id: String,
        item: QuestionItem,
        connection: Pair<String, String>,
        text: String?,
        problem: String?,
    ) {
        val now = choice.value
        if (!scope.isActive || attempt != voiceAttempt || now.id != id || now.speaking != item.questionId) return
        val active = questions.value.firstOrNull()
        if (approvals.value.isNotEmpty() || active?.id != id || active.questions.getOrNull(now.page) != item) {
            choice.value = now.copy(speaking = null)
            return
        }
        if (active.expiresAtMs <= System.currentTimeMillis() || voiceConnection() != connection) {
            choice.value = now.copy(speaking = null, problem = label(R.string.hud_prompt_discard, "Diktat verworfen"))
            return
        }
        val questionId = item.questionId
        val words = text?.trim().orEmpty()
        choice.value =
            when {
                words.isEmpty() -> now.copy(speaking = null, problem = problem ?: label(R.string.hud_prompt_unheard, "Nichts verstanden"))
                else ->
                    now.copy(
                        speaking = null,
                        problem = null,
                        marked = if (item.multiSelect) now.marked else now.marked - questionId,
                        own = now.own + (questionId to words),
                    )
            }
        log("hud card answer ${if (words.isEmpty()) "not heard" else "heard"}")
    }

    // ---- approvals ----

    private fun onApproval(
        kind: String,
        approval: PendingApproval,
        now: Choice,
    ) {
        val offered = offered(approval)
        val focused = now.focused.coerceIn(0, offered.lastIndex)
        when (kind) {
            HudInputKinds.OLDER -> choice.value = now.copy(focused = (focused - 1).coerceAtLeast(0), problem = null)
            HudInputKinds.NEWER ->
                choice.value = now.copy(focused = (focused + 1).coerceAtMost(offered.lastIndex), problem = null)
            HudInputKinds.NEWEST -> sendDecision(approval, offered[focused])
            // 2.x: the double tap denies at once.
            HudInputKinds.MENU, HudInputKinds.BACK -> sendDecision(approval, ApprovalDecisions.DENY)
            else -> log("hud input ignored on the approval card: $kind")
        }
    }

    private fun sendDecision(
        approval: PendingApproval,
        decision: String,
    ) {
        choice.value =
            choice.value.copy(focused = offered(approval).indexOf(decision), sending = true, problem = null)
        log("hud card approval: $decision")
        scope.launch {
            val problem = if (decideVisible != null) decideVisible.invoke(approval, decision) else decide(approval.id, decision)
            settleAfter(approval.id, problem)
        }
    }

    /** The decisions the glasses offer, in 2.x's order: ALLOW ONCE when the gateway takes it, DENY always. */
    private fun offered(approval: PendingApproval): List<String> =
        listOf(ApprovalDecisions.ALLOW_ONCE, ApprovalDecisions.DENY).filter {
            it in approval.decisions || it == ApprovalDecisions.DENY
        }

    private fun approvalCard(
        approval: PendingApproval,
        now: Choice,
    ): ListPanel {
        val offered = offered(approval)
        val focused = now.focused.coerceIn(0, offered.lastIndex)
        val where =
            listOfNotNull(approval.agentId?.let { label(R.string.hint_from_agent, "AGENT") + " " + it },
                approval.host?.let { label(R.string.hint_from_host, "HOST") + " " + it })
                .joinToString("  ")
                .ifEmpty { null }
        val command =
            approval.command?.let { "$ $it" }
                ?: label(R.string.hud_prompt_unavailable, UNREADABLE_COMMAND).takeIf { approval.kind == ApprovalKind.EXEC }
        val lines =
            listOfNotNull(
                where,
                approval.title,
                approval.description?.let { if (approval.descriptionTruncated) "$it…" else it },
                if (approval.requiresPhone) label(R.string.hud_full_phone, "Shortened: review on phone")
                else approval.warning?.let { "! " + if (approval.commandTruncated) label(R.string.hud_prompt_cut, it) else it },
                command,
                approval.cwd?.let { label(R.string.hint_from_dir, "CWD") + " " + it },
                now.problem?.let { label(R.string.hint_reply_error, "ERROR " + it.take(MAX_PROBLEM_CHARS)) },
                approval.detail?.let { if (approval.detailTruncated) "$it…" else it },
                approval.expiresAtMs?.let { label(R.string.hud_prompt_until, "UNTIL") + " " + clockTime(it) },
            ).take(HudDocumentLimits.MAX_CARD_LINES)
        return ListPanel(
            title =
                when (approval.kind) {
                    ApprovalKind.EXEC -> label(R.string.hud_prompt_exec, "EXEC APPROVAL")
                    ApprovalKind.SYSTEM_AGENT -> label(R.string.hud_prompt_agent, "AGENT APPROVAL")
                    ApprovalKind.PLUGIN -> label(R.string.hud_prompt_plugin, "PLUGIN APPROVAL")
                },
            rows =
                offered.mapIndexed { index, decision ->
                    ListRow(
                        primary = if (decision == ApprovalDecisions.DENY) label(R.string.hud_prompt_deny, "DENY") else label(R.string.hud_prompt_once, "ALLOW ONCE"),
                        selected = index == focused,
                        muted = now.sending,
                    )
                },
            hint = when {
                now.sending -> label(R.string.hud_prompt_sending, "SENDING DECISION...")
                approval.requiresPhone -> label(R.string.hint_review_wait, "Review on phone")
                else -> label(R.string.hud_prompt_hint, "SWIPE select  TAP confirm  2xTAP deny")
            },
            lines = lines,
            alert = true,
        )
    }

    // ---- questions ----

    private fun onQuestion(
        kind: String,
        question: PendingQuestion,
        now: Choice,
    ) {
        val page = now.page.coerceIn(0, question.questions.lastIndex)
        val item = question.questions[page]
        if (now.speaking != null) {
            // 2.x: a tap, a double tap or a hold stops the listening; swipes wait.
            if (kind in STOPS_LISTENING) {
                choice.value = now.copy(speaking = null, problem = label(R.string.hud_prompt_discard, "Diktat abgebrochen"))
                onStopSpeaking()
            }
            return
        }
        val last = choices(item) - 1
        val focused = now.focused.coerceIn(0, last)
        when (kind) {
            HudInputKinds.OLDER -> choice.value = now.copy(focused = (focused - 1).coerceAtLeast(0), problem = null)
            HudInputKinds.NEWER -> choice.value = now.copy(focused = (focused + 1).coerceAtMost(last), problem = null)
            HudInputKinds.NEWEST -> if (focused < item.options.size) mark(item, focused, now) else speak(item, now)
            HudInputKinds.MENU, HudInputKinds.BACK -> next(question, page, focused, now)
            HudInputKinds.VOICE -> {
                choice.value = now.copy(sending = true, problem = null)
                log("hud card question cancelled")
                scope.launch { settleAfter(question.id, cancel(question.id)) }
            }
            else -> log("hud input ignored on the question card: $kind")
        }
    }

    private fun choices(item: QuestionItem) = item.options.size + if (item.isOther) 1 else 0

    private fun mark(
        item: QuestionItem,
        focused: Int,
        now: Choice,
    ) {
        val label = item.options[focused].label
        val marked = now.marked[item.questionId].orEmpty()
        val next =
            when {
                !item.multiSelect -> listOf(label)
                label in marked -> marked - label
                else -> marked + label
            }
        choice.value =
            now.copy(
                marked = now.marked + (item.questionId to next),
                // One answer only: a marked one replaces the own words.
                own = if (item.multiSelect) now.own else now.own - item.questionId,
                problem = null,
            )
    }

    private fun speak(
        item: QuestionItem,
        now: Choice,
    ) {
        val id = now.id ?: return
        val connection = voiceConnection()
        if (connection == null) {
            choice.value = now.copy(problem = label(R.string.hud_prompt_offline, "Brille nicht verbunden"))
            return
        }
        val attempt = ++voiceAttempt
        choice.value = now.copy(speaking = item.questionId, problem = null)
        if (!onSpeak { text, problem -> heard(attempt, id, item, connection, text, problem) }) {
            choice.value = now.copy(speaking = null, problem = label(R.string.hud_prompt_mic, "Mikrofon nicht verfügbar"))
        }
    }

    /** The double tap: the chosen answer is taken, then the next question or all go out. */
    private fun next(
        question: PendingQuestion,
        page: Int,
        focused: Int,
        now: Choice,
    ) {
        val item = question.questions[page]
        val onOther = focused >= item.options.size
        if (LocalHudChoices.owns(question.id) &&
            answersOf(item, now).singleOrNull() != item.options.getOrNull(focused)?.label
        ) {
            choice.value = now.copy(problem = label(R.string.hud_prompt_pick, "Wähle eine Antwort"))
            return
        }
        if (onOther && answersOf(item, now).isEmpty()) {
            speak(item, now)
            return
        }
        // Focus is a shortcut only until the wearer explicitly chooses or dictates an answer.
        val taken =
            if (!item.multiSelect && !onOther && answersOf(item, now).isEmpty()) {
                now.copy(
                    marked = now.marked + (item.questionId to listOf(item.options[focused].label)),
                    own = now.own - item.questionId,
                )
            } else {
                now
            }
        when {
            answersOf(item, taken).isEmpty() -> choice.value = now.copy(problem = label(R.string.hud_prompt_pick, "Wähle eine Antwort"))
            page < question.questions.lastIndex ->
                choice.value = taken.copy(page = page + 1, focused = 0, problem = null)
            else -> {
                val answers = question.questions.associate { it.questionId to answersOf(it, taken) }
                if (answers.values.any { it.isEmpty() }) {
                    choice.value = taken.copy(problem = label(R.string.hud_prompt_all, "Beantworte jede Frage"))
                    return
                }
                choice.value = taken.copy(sending = true, problem = null)
                log("hud card question answered")
                scope.launch { settleAfter(question.id, answer(question.id, answers)) }
            }
        }
    }

    private fun answersOf(
        item: QuestionItem,
        now: Choice,
    ): List<String> =
        (now.marked[item.questionId].orEmpty() + listOfNotNull(now.own[item.questionId]?.takeIf { it.isNotBlank() }))
            .distinct()

    private fun questionCard(
        question: PendingQuestion,
        now: Choice,
    ): ListPanel {
        val page = now.page.coerceIn(0, question.questions.lastIndex)
        val item = question.questions[page]
        val focused = now.focused.coerceIn(0, choices(item) - 1)
        val marked = now.marked[item.questionId].orEmpty()
        val own = now.own[item.questionId]
        val options =
            item.options.mapIndexed { index, option ->
                ListRow(
                    primary = option.label,
                    secondary = option.description.orEmpty(),
                    selected = index == focused,
                    muted = now.sending,
                    mark = if (option.label in marked) "*" else "",
                )
            }
        val other =
            if (item.isOther) {
                listOf(
                    ListRow(
                        primary = label(R.string.hud_prompt_custom, "Eigene Antwort"),
                        secondary =
                            when {
                                now.speaking == item.questionId -> label(R.string.hud_prompt_listening, "Ich höre zu …")
                                own == null -> label(R.string.hud_prompt_dictate, "Antwort diktieren")
                                // A secret is never shown.
                                item.isSecret -> "****"
                                else -> own
                            },
                        selected = focused == item.options.size,
                        muted = now.sending,
                        mark = if (own != null) "*" else "",
                    ),
                )
            } else {
                emptyList()
            }
        val lastPage = page == question.questions.lastIndex
        return ListPanel(
            title =
                item.header.uppercase() +
                    if (question.questions.size > 1) " ${page + 1}/${question.questions.size}" else "",
            rows = options + other,
            hint =
                when {
                    now.sending -> label(R.string.hud_prompt_sending, "Antwort wird gesendet …")
                    now.speaking != null -> label(R.string.hud_prompt_end, "Tippen beendet das Diktat")
                    else -> if (translate == null) "Wischen · Tippen wählt · 2× ${if (lastPage) "senden" else "weiter"} · Halten bricht ab"
                    else listOf(translate(R.string.hud_prompt_swipe),
                        "2× " + translate(if (lastPage) R.string.hud_prompt_send else R.string.hud_prompt_next),
                        translate(R.string.hud_prompt_cancel)).joinToString(" · ")
                },
            lines =
                listOfNotNull(
                    item.question,
                    now.problem?.let {
                        if (translate == null) it.take(MAX_PROBLEM_CHARS)
                        else label(R.string.hud_prompt_error, "Error") + " · " + it.take(MAX_PROBLEM_CHARS)
                    },
                    label(R.string.hud_prompt_until, "Bis") + " " + clockTime(question.expiresAtMs),
                ),
            alert = true,
            question = true,
        )
    }

    // ---- which card ----

    /** The wearer's choice on card [id]: kept while it stays up, fresh for a new one. */
    private fun chosen(id: String): Choice = choice.value.takeIf { it.id == id } ?: fresh(id)

    private fun fresh(id: String?): Choice {
        val approval = approvals.value.firstOrNull { it.id == id } ?: return Choice(id)
        // 2.x: a card opens on DENY, the safe side.
        return Choice(id, focused = offered(approval).indexOf(ApprovalDecisions.DENY))
    }

    /** A new card (or none): what was chosen on the one before goes, listening for it stops. */
    @Synchronized
    private fun settle(id: String?) {
        val now = choice.value
        if (now.id == id) return
        choice.value = fresh(id)
        if (now.speaking != null) onStopSpeaking()
    }

    /** The gateway's answer to a decision or an answer: the card goes with the event, or says why not. */
    @Synchronized
    private fun settleAfter(
        id: String,
        problem: String?,
    ) {
        val now = choice.value
        if (now.id != id) return
        choice.value = now.copy(sending = false, problem = problem)
        if (problem != null) log("hud card not accepted")
    }

    private companion object {
        const val UNREADABLE_COMMAND = "Command details unavailable"
        const val MAX_PROBLEM_CHARS = 160
        val STOPS_LISTENING =
            setOf(HudInputKinds.NEWEST, HudInputKinds.MENU, HudInputKinds.BACK, HudInputKinds.VOICE)
    }
}
