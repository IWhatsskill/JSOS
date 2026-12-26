package com.jsos.phone.hud

import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.SessionNames
import com.jsos.core.protocol.Envelope
import com.jsos.core.protocol.HudInputBody
import com.jsos.core.protocol.HudInputKinds
import com.jsos.core.protocol.HudInputSources
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.SurfaceTypes

/**
 * What the wearer's gestures mean, by JSOS 2.x's rules for its focus areas. The glasses report
 * an intent (older, newer, newest = tap, menu = double tap or the back key, back = the ring's
 * double tap, voice = hold); Core reads it by the projection's [HudFocus]:
 *
 * - conversation: swipes scroll, past the newest entry on into the input row or the menu, a tap
 *   jumps to the newest entry, a double tap goes to the input row or the menu, the ring's double
 *   tap starts talking;
 * - input row (waiting photos, SEND, CLEAR for dictated text): swipes move, a tap removes the
 *   photo, sends everything or clears the text, back returns to the conversation;
 * - menu row: swipes move over both pages and out at the top, a tap runs the box, the ring's
 *   double tap closes, the touchpad's double tap asks whether to close JSOS (2.x exit);
 * - lists: swipes move, a tap runs the row, back goes to where the list came from.
 *
 * A hold starts or ends talking. While an approval or a question card is up ([HudPrompts]), the
 * gestures are the card's. Nothing here trusts the glasses with state.
 */
class HudInputRouter(
    private val client: OpenClawClient,
    private val projection: HudProjection,
    /** The approval and question cards; they take the gestures while one is up. */
    private val prompts: HudPrompts? = null,
    private val onVoice: () -> Unit,
    private val onContinuousListen: () -> Unit = {},
    private val onHudHidden: () -> Unit = {},
    private val onPhoto: () -> Unit = {},
    private val onPhotoAnalysis: () -> Unit = {},
    private val onTts: () -> Unit = {},
    /** The reading voice's provider, one step on (2.x SRC). */
    private val onTtsSource: () -> Unit = {},
    /** A slash command from CMD and its nested MODEL, THINK and FAST lists (`/model <ref>`). */
    private val onCommand: (String) -> Unit = {},
    /** SIZE and the DISPLAY rows. */
    private val onDisplay: (HudAction) -> Unit = {},
    /** The AR TOOLS rows; the list closes first so the capture shows the conversation. */
    private val onAr: (HudAction) -> Unit = {},
    /** The RING TOOLS rows. */
    private val onRing: (HudAction) -> Unit = {},
    /** SEND in the input row: the dictated text and every waiting photo go out together. */
    private val onSendPhotos: () -> Unit = {},
    /** A tap on a waiting photo removes it. */
    private val onRemovePhoto: (Int) -> Unit = {},
    /** CLEAR in the input row: the dictated text goes. */
    private val onClearText: () -> Unit = {},
    /** The OPTIONS row SEND ASK / SEND AUTO. */
    private val onSendMode: () -> Unit = {},
    /** The OPTIONS row TTS OUT: glasses, phone, off. */
    private val onTtsOut: () -> Unit = {},
    private val onDarkHudVoice: () -> Unit = {},
    /** "+ NEW" in the session list. */
    private val onNewSession: () -> Unit = {},
    /** The wearer selected an exit action that Core must send to the glasses. */
    private val onExit: () -> Unit = {},
    /** The HUD already closed locally; clean up without echoing another EXIT command. */
    private val onHudClosed: () -> Unit = {},
    /** Sessions hidden on the phone; "next session" skips them. */
    private val hidden: () -> Set<String> = { emptySet() },
    private val log: (String) -> Unit = {},
    private val onShowSession: (String) -> Unit = {},
    private val onShowModel: (String) -> Unit = {},
    private val onRingExtension: () -> Unit = {},
    private val onManualDarkChanged: (Boolean) -> Unit = {},
    private val onDarkVoice: () -> Unit = {},
    private val onTalkVisualEnabled: (Boolean) -> Unit = {},
    private val onQuiet: (Int) -> Unit = {},
    private val onAppNoticesEnabled: (Boolean) -> Unit = {},
    private val onMeasurement: (String?) -> Unit = {},
    private val onUiLanguage: (String) -> Unit = {},
    private val onAppNoticeAction: (id: String, open: Boolean) -> Unit = { _, _ -> },
    private val onReplyVisibility: (String, Boolean) -> Unit = { _, _ -> },
    private val readyHudPeer: () -> String? = { null },
    private val localHudSession: () -> String? = { null },
    private val onDarkChoice: (com.jsos.core.protocol.DarkChoice) -> Unit = {},
) {
    fun handle(envelope: Envelope) {
        if (envelope.type != SurfaceTypes.HUD_INPUT) return
        val input =
            runCatching { ProtocolJson.codec.decodeFromJsonElement(HudInputBody.serializer(), envelope.body) }
                .getOrElse {
                    log("hud input malformed")
                    return
                }
        if (input.kind == HudInputKinds.DARK_CHOICE || input.darkChoice != null) {
            if (input.kind == HudInputKinds.DARK_CHOICE && input.source == HudInputSources.HUD &&
                input.prompt == null && input.noticeId == null && input.photoTarget == null && input.n == 0L
            ) input.darkChoice?.let(onDarkChoice)
            return
        }
        log("hud input ${input.kind} from ${input.source}")
        if (input.kind == HudInputKinds.REPLY_OPEN || input.kind == HudInputKinds.REPLY_STAY) {
            val id = input.noticeId
            if (input.source == HudInputSources.HUD && input.prompt == null && input.photoTarget == null &&
                id != null && id.length == 36 && input.n == 0L
            ) onReplyVisibility(id, input.kind == HudInputKinds.REPLY_OPEN)
            return
        }
        if (input.kind == HudInputKinds.APP_NOTICE_OPEN || input.kind == HudInputKinds.APP_NOTICE_DISMISS) {
            val id = input.noticeId
            if (input.source == HudInputSources.RING && id != null &&
                id.length in 1..64 && id.all { it.isLetterOrDigit() || it == '-' }
            ) {
                onAppNoticeAction(id, input.kind == HudInputKinds.APP_NOTICE_OPEN)
            }
            return
        }
        // A gesture tied to a card must never reach an unrelated input route.
        if (input.noticeId != null) return
        if (input.kind == HudInputKinds.PHOTO_ANALYSIS) {
            val target = input.photoTarget ?: return
            val peer = readyHudPeer() ?: return
            if ((input.source == HudInputSources.RING || input.source == HudInputSources.KEY) && input.prompt == null &&
                target.coreSession == localHudSession() && projection.acceptsDirectPhoto(peer, target.windowId, input.n)
            ) {
                projection.received(input.n)
                onPhotoAnalysis()
                projection.answered()
            }
            return
        }
        if (input.photoTarget != null) return
        when (input.kind) {
            HudInputKinds.HUD_HIDDEN -> {
                if (input.source == HudInputSources.HUD && input.prompt == null) onHudHidden()
                return
            }
            HudInputKinds.OPEN_CHAT -> {
                if (input.source == HudInputSources.HUD && input.prompt == null && input.n > 0) {
                    readyHudPeer()?.let { projection.openStartupChat(it, input.n) }
                }
                return
            }
            HudInputKinds.RING_EXTENSION -> {
                if (input.source == HudInputSources.RING) onRingExtension()
                return
            }
            HudInputKinds.MANUAL_DARK_ON, HudInputKinds.MANUAL_DARK_OFF -> {
                if (input.source == HudInputSources.HUD) {
                    onManualDarkChanged(input.kind == HudInputKinds.MANUAL_DARK_ON)
                }
                return
            }
            HudInputKinds.DARK_VOICE -> {
                if (input.source == HudInputSources.RING || input.source == HudInputSources.KEY ||
                    input.source == HudInputSources.TOUCHPAD
                ) {
                    onDarkVoice()
                }
                return
            }
        }
        projection.received(input.n)
        val noticeBack = input.kind == HudInputKinds.BACK ||
            (input.kind == HudInputKinds.MENU && input.source == HudInputSources.KEY)
        if (!noticeBack || input.prompt != null || projection.showingPrompt() || !projection.returnToNoticeChat()) {
            route(input.kind, input.prompt)
        }
        projection.answered()
    }

    private fun route(kind: String, prompt: com.jsos.core.protocol.HudPromptTarget?) {
        // A local HUD exit is a lifecycle notification, never a choice on a pending card.
        if (kind == HudInputKinds.EXIT) {
            if (projection.rokidMenu) projection.showHome() else projection.toContent()
            onHudClosed()
            return
        }
        if (kind == HudInputKinds.SYNC) {
            projection.resync()
            return
        }
        if (kind == HudInputKinds.PHOTO) {
            onPhoto()
            return
        }
        if (prompts?.handle(kind) { page, owner -> projection.matchesPrompt(prompt, page, owner) } == true) return
        if (projection.handleChatHandoff(kind, prompt, localHudSession())) return
        if (prompt != null) return // The card went away in flight; this gesture cannot become a menu or voice action.
        if (kind == HudInputKinds.VOICE) {
            projection.toContent()
            onVoice()
            return
        }
        when (val focus = projection.focus) {
            HudFocus.Home -> if (kind == HudInputKinds.NEWER) projection.showApps()
            is HudFocus.Apps -> when (kind) {
                HudInputKinds.OLDER -> projection.move(-1)
                HudInputKinds.NEWER -> projection.move(1)
                HudInputKinds.NEWEST -> projection.launcherAction()?.let(::runBox)
                HudInputKinds.BACK, HudInputKinds.MENU -> projection.showHome()
            }
            HudFocus.Content -> inConversation(kind)
            is HudFocus.Input -> inInputRow(kind, focus.index)
            is HudFocus.Menu -> inMenu(kind, focus.index)
            is HudFocus.List -> inList(kind)
            is HudFocus.Exit -> inExit(kind, focus.menuIndex)
        }
    }

    private fun inConversation(kind: String) {
        if (projection.rokidMenu && kind == HudInputKinds.MENU) {
            projection.showApps()
            return
        }
        when (kind) {
            HudInputKinds.OLDER -> if (!projection.voiceOnly) projection.older() else Unit
            HudInputKinds.NEWER -> if (projection.voiceOnly || !projection.newer()) projection.enterBelowContent()
            HudInputKinds.NEWEST -> projection.newest()
            HudInputKinds.SESSION_NEXT -> nextSession()
            // 2.x: the double tap goes to the input row or the menu; the watch has neither.
            HudInputKinds.MENU -> if (!projection.enterBelowContent()) nextSession()
            // 2.x: the ring's double tap in the conversation starts talking.
            HudInputKinds.BACK -> onVoice()
            else -> log("hud input ignored: $kind")
        }
    }

    private fun inInputRow(
        kind: String,
        index: Int,
    ) {
        val row = projection.stagedInput
        when (kind) {
            HudInputKinds.OLDER -> if (index == 0) projection.toContent() else projection.move(-1)
            HudInputKinds.NEWER -> if (index >= row.lastIndex) projection.openBelowMenu() else projection.move(1)
            HudInputKinds.NEWEST ->
                when {
                    index in 0 until row.photos -> onRemovePhoto(index)
                    row.canSend && index == row.photos -> {
                        projection.toContent()
                        onSendPhotos()
                    }
                    row.canClear && index == row.lastIndex -> onClearText()
                }
            HudInputKinds.MENU, HudInputKinds.BACK -> projection.toContent()
            else -> log("hud input ignored in the input row: $kind")
        }
    }

    /** Forward (towards the eyes) is the box to the left; forward from the first box leaves the menu upwards. */
    private fun inMenu(
        kind: String,
        index: Int,
    ) {
        when (kind) {
            HudInputKinds.OLDER -> if (index == 0) projection.leaveMenuUpwards() else projection.move(-1)
            HudInputKinds.NEWER -> if (!projection.move(1) && projection.chatToolsFocused) {
                if (projection.openApp != null) projection.openMenu() else projection.showApps()
            }
            HudInputKinds.NEWEST -> projection.menuAction()?.let(::runBox)
            // 2.x: the touchpad's double tap (and the back key) in the menu asks to close JSOS.
            HudInputKinds.MENU -> if (projection.chatToolsFocused) projection.showApps() else projection.confirmExit()
            HudInputKinds.BACK -> projection.toContent()
            HudInputKinds.SESSION_NEXT -> nextSession()
            else -> log("hud input ignored in the menu: $kind")
        }
    }

    private fun runBox(box: HudMenuEntry) {
        val action = box.action
        log("hud menu $action")
        when (action) {
            // 2.x: the camera box leaves the menu open, the photo appears in the input row.
            HudAction.CHAT -> projection.showChat()
            HudAction.OPEN_APPS -> projection.showApps()
            HudAction.CHAT_HANDOFF -> projection.openChatHandoff()
            HudAction.CHAT_PIN -> projection.toContent()
            HudAction.CAMERA -> {
                if (projection.focus is HudFocus.Apps || projection.chatToolsFocused) projection.toContent()
                onPhoto()
            }
            HudAction.PHOTO_ANALYSIS -> {
                projection.toContent()
                onPhotoAnalysis()
            }
            HudAction.MIC -> {
                projection.toContent()
                onVoice()
            }
            HudAction.CONTINUOUS_LISTEN -> {
                projection.toContent()
                onContinuousListen()
            }
            HudAction.VOICE_VIEW -> projection.toggleVoiceView()
            HudAction.WORK_HISTORY -> projection.openList(HudList.WORK_HISTORY)
            HudAction.AR_TOOLS -> projection.openList(HudList.AR)
            HudAction.SIZE -> onDisplay(HudAction.SIZE)
            HudAction.QUIET -> projection.openList(HudList.QUIET)
            HudAction.MEASUREMENTS -> projection.openList(HudList.MEASUREMENTS)
            HudAction.MORE -> projection.openList(HudList.OPTIONS)
            HudAction.COMMANDS -> projection.openList(HudList.COMMANDS)
            HudAction.SESSIONS -> projection.openList(HudList.SESSIONS)
            HudAction.EXIT -> {
                if (projection.rokidMenu) projection.showHome() else projection.toContent()
                onExit()
            }
            HudAction.APP -> projection.openApp(box.value)
            HudAction.APP_BACK -> projection.closeApp()
            // A box of the view: its list, or the view does it (the menu stays, as for CAM).
            HudAction.APP_ACTION -> if (!projection.openAppList(box.value)) projection.openApp?.onAction(box.value)
            else -> Unit
        }
    }

    /** A second double tap closes JSOS on the glasses; anything else goes back to the menu (2.x). */
    private fun inExit(
        kind: String,
        menuIndex: Int,
    ) {
        if (kind == HudInputKinds.MENU || kind == HudInputKinds.BACK) {
            log("hud exit confirmed")
            projection.toContent()
            onExit()
        } else {
            projection.openMenu(menuIndex)
        }
    }

    private fun inList(kind: String) {
        when (kind) {
            HudInputKinds.OLDER -> projection.move(-1)
            HudInputKinds.NEWER -> projection.move(1)
            HudInputKinds.NEWEST -> projection.selectedRow()?.let(::runRow)
            HudInputKinds.MENU, HudInputKinds.BACK -> projection.backFromList()
            else -> log("hud input ignored in a list: $kind")
        }
    }

    private fun runRow(row: HudRow) {
        val list = (projection.focus as? HudFocus.List)?.list
        projection.opens(row)?.let { sub ->
            projection.openList(sub, parent = list)
            return
        }
        log("hud list ${row.action}")
        when (row.action) {
            // Settings that stay in their list, so the change shows at once.
            HudAction.WORK_ITEM -> projection.backFromList()
            HudAction.TTS -> onTts()
            HudAction.TTS_SOURCE -> onTtsSource()
            HudAction.SEND_MODE -> onSendMode()
            HudAction.TTS_OUT -> onTtsOut()
            HudAction.DARK_HUD_VOICE -> onDarkHudVoice()
            HudAction.SELECT_LANGUAGE -> onUiLanguage(row.value)
            HudAction.SELECT_MEASUREMENT -> onMeasurement(row.value.takeIf { it.isNotBlank() })
            HudAction.QUIET_SET -> row.value.toIntOrNull()?.let { minutes ->
                onQuiet(minutes)
                projection.backFromList()
            }
            HudAction.APP_NOTICES_ON -> onAppNoticesEnabled(true)
            HudAction.APP_NOTICES_OFF -> onAppNoticesEnabled(false)
            HudAction.TALK_VISUAL_ON -> onTalkVisualEnabled(true)
            HudAction.TALK_VISUAL_OFF -> onTalkVisualEnabled(false)
            in DISPLAY_ROWS -> onDisplay(row.action)
            HudAction.RING_TRIPLE, HudAction.RING_QUADRUPLE -> onRing(row.action)
            // Everything else does its thing and returns to the conversation.
            HudAction.RING_PAIR, HudAction.RING_FORGET, HudAction.RING_SETUP -> {
                projection.toContent()
                onRing(row.action)
            }
            // The glasses capture or release their own orientation at the tap, before this round trip.
            HudAction.CHAT_PIN -> projection.toContent()
            HudAction.AR_PICTURE, HudAction.AR_RECORD_START, HudAction.AR_RECORD_STOP -> {
                projection.toContent()
                onAr(row.action)
            }
            HudAction.COMMAND, HudAction.THINK -> {
                projection.toContent()
                onCommand(row.value)
            }
            HudAction.MODEL -> {
                projection.toContent()
                if (row.mark != "*") onCommand(row.value)
            }
            HudAction.NEW_SESSION -> {
                projection.toContent()
                projection.newest()
                onNewSession()
            }
            HudAction.SESSION -> {
                projection.toContent()
                if (row.value != client.currentSessionKey.value) {
                    projection.newest()
                    client.switchSession(row.value)
                }
            }
            HudAction.RESTORE_SESSION -> {
                onShowSession(row.value)
                projection.backFromList()
            }
            HudAction.RESTORE_MODEL -> {
                onShowModel(row.value)
                projection.backFromList()
            }
            HudAction.APP_ROW -> {
                val sublist = row.appSublist
                if (sublist != null) {
                    projection.openAppList(sublist)
                } else {
                    if (!row.stays) projection.toContent()
                    projection.openApp?.onAction(row.app, row.value)
                }
            }
            else -> Unit
        }
    }

    /**
     * Walks the same sessions as the picker, wrapping at the end and respecting hidden sessions.
     */
    private fun nextSession() {
        // An extension's view has no sessions of the gateway.
        if (projection.openApp != null) return
        val skip = hidden()
        val sessions = client.sessions.value.filter { SessionNames.shouldShowInPicker(it) && it.key !in skip }
        if (sessions.isEmpty()) return
        val current = client.currentSessionKey.value
        val index = sessions.indexOfFirst { it.key == current }
        val next = sessions[(index + 1).mod(sessions.size)]
        if (next.key == current) return
        projection.newest()
        client.switchSession(next.key)
    }

    private companion object {
        val DISPLAY_ROWS =
            setOf(
                HudAction.SIZE,
                HudAction.TEXT_EXTRA_SMALL,
                HudAction.TEXT_SMALL,
                HudAction.TEXT_COMPACT,
                HudAction.TEXT_NORMAL,
                HudAction.TEXT_COMFORTABLE,
                HudAction.TEXT_LARGE,
                HudAction.OWN_MESSAGES,
            HudAction.WORK_OFF,
            HudAction.WORK_ICON,
            HudAction.WORK_BRIEF,
            HudAction.WORK_DETAIL,
            )
    }
}
