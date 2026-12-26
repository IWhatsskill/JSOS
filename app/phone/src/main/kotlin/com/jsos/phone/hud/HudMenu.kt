package com.jsos.phone.hud

import com.jsos.core.hud.document.HudDocumentLimits
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudMeasurement
import com.jsos.core.hud.document.HudWorkMode
import com.jsos.core.hud.document.ViewCompactTextSize
import com.jsos.core.hud.document.ViewPosition
import com.jsos.core.hud.document.ViewSize
import com.jsos.core.openclaw.ModelOptions
import com.jsos.core.protocol.RingStatus
import com.jsos.core.protocol.RingTapAction
import com.jsos.design.localization.UiLanguages
import com.jsos.design.localization.UiResources
import com.jsos.extension.phone.ExtensionHudApp
import com.jsos.extension.phone.ExtensionHudBox
import com.jsos.phone.R

/**
 * What a menu box or a list row does. The boxes and rows are JSOS 2.x's (`MenuBarItem`,
 * `MoreMenuItem`, the AR / DISPLAY / RING sub-menus, the slash commands); CODEX belongs to the
 * private overlay; 2.x's WATCH step of TTS OUT waits for the watch.
 */
enum class HudAction {
    CHAT,
    CAMERA,
    PHOTO_ANALYSIS,
    CHAT_HANDOFF,
    WORK_HISTORY,
    WORK_ITEM,
    WORK_MODE,
    WORK_OFF,
    WORK_ICON,
    WORK_BRIEF,
    WORK_DETAIL,
    OPEN_APPS,
    MIC,
    CONTINUOUS_LISTEN,
    VOICE_VIEW,
    AR_TOOLS,
    SIZE,
    MORE,
    COMMANDS,
    SESSIONS,
    EXIT,
    DISPLAY,
    CHAT_SETTINGS,
    AUDIO_SETTINGS,
    LANGUAGE,
    SELECT_LANGUAGE,
    RING_TOOLS,
    TTS,
    TTS_SOURCE,
    SEND_MODE,
    DARK_HUD_VOICE,
    TALK_VISUAL,
    TALK_VISUAL_ON,
    TALK_VISUAL_OFF,
    QUIET,
    QUIET_SET,
    APP_NOTICES,
    APP_NOTICES_ON,
    APP_NOTICES_OFF,
    MEASUREMENTS,
    SELECT_MEASUREMENT,
    TTS_OUT,
    NEW_SESSION,
    RING_STATUS,
    CHAT_PIN,
    AR_PICTURE,
    AR_RECORD_START,
    AR_RECORD_STOP,
    TEXT_EXTRA_SMALL,
    TEXT_SMALL,
    TEXT_COMPACT,
    TEXT_NORMAL,
    TEXT_COMFORTABLE,
    TEXT_LARGE,
    OWN_MESSAGES,
    RING_PAIR,
    RING_TRIPLE,
    RING_QUADRUPLE,
    RING_FORGET,
    RING_SETUP,
    COMMAND,
    MODEL,
    THINK,
    SESSION,
    REVEAL_SESSIONS,
    REVEAL_MODELS,
    RESTORE_SESSION,
    RESTORE_MODEL,

    /** An extension's glasses view: its box on the menu, JSOS back from it, its own boxes and rows. */
    APP,
    APP_BACK,
    APP_ACTION,
    APP_ROW,
}

/** The lists the glasses show over everything else, as 2.x's overlays. */
enum class HudList(
    val title: String,
) {
    SESSIONS("SESSIONS"),
    OPTIONS("OPTIONS"),
    CHAT_SETTINGS("Chat & notifications"),
    WORK_HISTORY("Work history"),
    WORK_MODE("Tool activity"),
    AUDIO_SETTINGS("Voice & audio"),
    TALK_VISUAL("AVATAR"),
    QUIET("Do not disturb"),
    APP_NOTICES("APP-MELDUNGEN"),
    MEASUREMENTS("Messwerte"),
    AR("AR TOOLS"),
    DISPLAY("DISPLAY"),
    LANGUAGE("LANGUAGE"),
    RING("RING TOOLS"),
    COMMANDS("COMMANDS"),
    MODELS("MODELS"),
    THINK("THINK"),
    FAST("FAST"),
    HANDOFF("Chat teilen"),
    HIDDEN_SESSIONS("HIDDEN SESSIONS"),
    HIDDEN_MODELS("HIDDEN MODELS"),

    /** A list of an extension's glasses view; its title comes from the extension. */
    APP("");

    val isSettings: Boolean get() = when (this) {
        OPTIONS, CHAT_SETTINGS, AUDIO_SETTINGS, DISPLAY, LANGUAGE, RING, AR, TALK_VISUAL, QUIET, APP_NOTICES, WORK_MODE, WORK_HISTORY -> true
        else -> false
    }
}

/** One box of the glasses menu; [icon] names a glyph of the shared icon set; [value] an extension's view or action. */
data class HudMenuEntry(
    val action: HudAction,
    val label: String,
    val icon: String,
    val value: String = "",
)

/** One row of a list: what it does, its label and short description, 2.x's mark, and a value (key, command). */
data class HudRow(
    val action: HudAction,
    val label: String,
    val detail: String = "",
    val mark: String = "",
    val value: String = "",
    /** An extension row: its action, and whether its list stays open after the tap. */
    val app: String = "",
    val stays: Boolean = false,
    val valueLabel: String = "",
    val appSublist: String? = null,
)

data class HudChatToolsSelection(val appId: String?, val context: Any)

/**
 * Where the wearer's gestures go, as 2.x's focus areas: the conversation, the input row (photos
 * and SEND), the menu row, or a list over everything (with the list it was opened from, for back).
 * Core owns this; the glasses only ever report the gesture.
 */
sealed interface HudFocus {
    data object Content : HudFocus

    data object Home : HudFocus

    /** Selection by action and extension ID remains stable when apps register or disconnect. */
    data class Apps(val action: HudAction = HudAction.CHAT, val app: String = "") : HudFocus

    data class Input(
        val index: Int,
    ) : HudFocus

    data class Menu(
        val index: Int,
        val chatToolsSelection: HudChatToolsSelection? = null,
    ) : HudFocus

    data class List(
        val list: HudList,
        val index: Int,
        val parent: HudList? = null,
        val parentOrigin: HudList? = null,
        val launcherOrigin: Apps? = null,
        val historyOrigin: Menu? = null,
    ) : HudFocus

    /** 2.x's exit question after a double tap in the menu; [menuIndex] is where a cancel returns. */
    data class Exit(
        val menuIndex: Int,
    ) : HudFocus
}

/**
 * How the wearer wants the glasses drawn (JSOS 2.x: SIZE and DISPLAY): reading size, the part of
 * the display, and whether their own messages show. Kept by Core, sent with every document.
 */
data class HudDisplay(
    val size: ViewSize = ViewSize.NORMAL,
    val position: ViewPosition = ViewPosition.FULL,
    val showOwn: Boolean = true,
    val layout: String = HudLayouts.CLASSIC,
    val menuStyle: String = HudMenuStyles.CLASSIC,
    val compactTextSize: ViewCompactTextSize? = null,
    val workMode: HudWorkMode = HudWorkMode.BRIEF,
) {
    fun withTextSize(size: ViewSize, compactTextSize: ViewCompactTextSize? = null): HudDisplay =
        copy(size = size, compactTextSize = compactTextSize.takeIf { size == ViewSize.COMPACT })

    fun nextSize(): HudDisplay = withTextSize(ViewSize.entries[(size.ordinal + 1) % ViewSize.entries.size])

    /** The 2.x order: full, bottom half, mid, full again. */
    fun nextPosition(): HudDisplay =
        copy(
            position =
                when (position) {
                    ViewPosition.FULL -> ViewPosition.BOTTOM
                    ViewPosition.BOTTOM -> ViewPosition.MID
                    ViewPosition.MID -> ViewPosition.FULL
                },
        )

    fun toggleOwn(): HudDisplay = copy(showOwn = !showOwn)

    /**
     * How much text fits compared with the normal size: the area of a character grows with the
     * square of its size (12 sp is normal).
     */
    val textFactor: Float
        get() =
            when (size) {
                // The smaller compact options increase line capacity while keeping line heights.
                ViewSize.COMPACT -> 1.44f / (compactTextSize?.scale ?: 1f)
                ViewSize.NORMAL -> 1f
                ViewSize.COMFORTABLE -> 0.73f
                ViewSize.LARGE -> 0.56f
            }
}

/** What three and four quick taps on the R08 ring do outside JSOS; kept by Core, sent to the glasses. */
data class RingChoice(
    val triple: RingTapAction = RingTapAction.TRIPLE_DEFAULT,
    val quadruple: RingTapAction = RingTapAction.QUADRUPLE_DEFAULT,
    val extensionLabel: String? = null,
) {
    val tripleLabel: String
        get() = if (triple == RingTapAction.EXTENSION) extensionLabel ?: triple.label else triple.label
}

/** The state the menu shows: labels and `*` marks follow it. */
data class HudMenuState(
    val talking: Boolean = false,
    val speaking: Boolean = false,
    val display: HudDisplay = HudDisplay(),
    val arRecording: Boolean = false,
    val ring: RingChoice = RingChoice(),
    /** The reading voice's provider name ("Android", "ElevenLabs", "OpenAI"). */
    val voice: String = "Android",
    /** 2.x SEND AUTO: dictated text goes out at once instead of waiting for SEND. */
    val sendAuto: Boolean = false,
    /** 2.x TTS OUT: GLASSES, PHONE or OFF. */
    val ttsOut: String = "GLASSES",
    /** The ring as the glasses report it (`RingStatus`); empty until they do. */
    val ringStatus: String = "",
    val darkHudVoice: Boolean = false,
    val talkVisualLabel: String? = null,
    val talkVisualEnabled: Boolean = false,
    val quietUntil: Long? = null,
    val appNoticesEnabled: Boolean? = null,
    val measurementsAvailable: Boolean = false,
    val photoAnalysisAvailable: Boolean = false,
    val continuousListening: Boolean = false,
    val selectedMeasurement: String? = null,
    val measurement: HudMeasurement? = null,
    val uiLanguage: String = "",
    val uiResources: UiResources? = null,
) {
    internal fun text(id: Int, fallback: String, vararg args: Any): String =
        uiResources?.text(id, *args) ?: if (args.isEmpty()) fallback else String.format(java.util.Locale.ROOT, fallback, *args)
}

/** Text dictated from the glasses for the next message (2.x staging), or what is heard so far while [listening]. */
data class HudDictation(
    val text: String = "",
    val listening: Boolean = false,
    /** Words were heard in this turn (2.x HEAR after LISTEN). */
    val heard: Boolean = false,
)

object HudMenus {
    private val measurementChoices = linkedMapOf(
        "speed" to ("Tempo" to "Pixel · GPS"),
        "pulse" to ("Puls · Watch" to "Einzelmessung starten"),
        "ring_pulse" to ("Puls · R08" to "Einzelmessung starten"),
        "spo2" to ("SpO₂" to "R08 · Einzelmessung"),
        "pressure" to ("Blutdruck" to "Health Connect · letzter Wert"),
    )

    fun measurementLabel(id: String): String? = measurementChoices[id]?.first

    /** The existing conversation pages, followed by a separate EXIT page. */
    val PAGES: kotlin.collections.List<kotlin.collections.List<HudAction>> =
        listOf(
            listOf(HudAction.CAMERA, HudAction.MIC, HudAction.AR_TOOLS),
            listOf(HudAction.SIZE, HudAction.MORE, HudAction.COMMANDS, HudAction.SESSIONS),
            listOf(HudAction.EXIT),
        )

    /** All boxes in order; a menu index runs over this. */
    val BOXES: kotlin.collections.List<HudAction> = PAGES.flatten()

    fun pages(state: HudMenuState, apps: List<HudMenuEntry>): List<List<HudMenuEntry>> =
        arrangePages(state, apps) { box(it, state) }

    fun chatTools(
        state: HudMenuState,
        handoff: Boolean = false,
        regularChat: Boolean = false,
        voiceOnly: Boolean = false,
        history: Boolean = regularChat && state.display.workMode != HudWorkMode.OFF,
    ): List<HudMenuEntry> =
        buildList {
            if (voiceOnly) {
                add(HudAction.VOICE_VIEW)
                if (regularChat) add(HudAction.CONTINUOUS_LISTEN)
                add(HudAction.MIC)
            } else {
                addAll(listOf(HudAction.CHAT_PIN, HudAction.OPEN_APPS, HudAction.PHOTO_ANALYSIS))
                if (handoff) add(HudAction.CHAT_HANDOFF)
                addAll(listOf(HudAction.CAMERA, HudAction.MIC))
                if (regularChat) add(HudAction.CONTINUOUS_LISTEN)
                add(HudAction.VOICE_VIEW)
                if (history) add(HudAction.WORK_HISTORY)
            }
        }.map { action ->
            if (action == HudAction.VOICE_VIEW && voiceOnly) {
                HudMenuEntry(action, state.text(R.string.hud_menu_show_chat_panel, "Show chat panel"), "chat")
            } else describeBox(action, state, launcher = true)
        }

    /** Chat is the anchor; preserve the compact menu's relative order between the reserved neighbours. */
    internal fun launcherEntries(state: HudMenuState, extensions: List<ExtensionHudApp>): List<HudMenuEntry> {
        val assigned = listOf(2, 3, -4).mapNotNull { slot ->
            val index = extensions.indexOfFirst { it.launcherPosition == slot }
            if (index < 0) null else index to slot
        }.toMap()
        val extra = listOf(state.measurementsAvailable, state.photoAnalysisAvailable).count { it }
        val builtIns = BOXES.size + 1 + extra + if (state.quietUntil != null) 1 else 0
        var regularLeft = HudDocumentLimits.MAX_LAUNCHER_ITEMS - builtIns - assigned.size
        val pinned = mutableMapOf<Int, HudMenuEntry>()
        val apps = extensions.mapIndexedNotNull { index, app ->
            val slot = assigned[index]
            if (slot == null) {
                if (regularLeft <= 0) return@mapIndexedNotNull null
                regularLeft--
            }
            HudMenuEntry(HudAction.APP, app.launcherLabel, app.launcherIcon, app.id).also {
                if (slot != null) pinned[slot] = it
            }
        }
        fun box(action: HudAction) = describeBox(action, state, launcher = true)
        val ends = listOf(HudAction.SIZE, HudAction.MORE, HudAction.EXIT)
        return buildList {
            add(HudMenuEntry(HudAction.CHAT, "Chat", "chat"))
            add(box(HudAction.SESSIONS))
            pinned[2]?.let(::add)
            pinned[3]?.let(::add)
            for (page in arrangePages(state, apps, ::box)) for (entry in page) {
                if (entry.action == HudAction.PHOTO_ANALYSIS) continue
                if (entry.action != HudAction.SESSIONS && entry.action !in ends && pinned.values.none { it === entry }) {
                    add(entry)
                    if (entry.action == HudAction.CAMERA && state.photoAnalysisAvailable) add(box(HudAction.PHOTO_ANALYSIS))
                }
            }
            if (state.quietUntil != null) add(box(HudAction.QUIET))
            pinned[-4]?.let(::add)
            ends.forEach { add(box(it)) }
        }
    }

    private fun arrangePages(
        state: HudMenuState,
        apps: List<HudMenuEntry>,
        entry: (HudAction) -> HudMenuEntry,
    ): List<List<HudMenuEntry>> {
        val tools = buildList {
            addAll(PAGES[1])
            if (state.measurementsAvailable) add(HudAction.MEASUREMENTS)
            if (state.photoAnalysisAvailable) add(HudAction.PHOTO_ANALYSIS)
        }
        if (apps.isEmpty()) return listOf(PAGES[0].map(entry)) + tools.map(entry).chunked(APP_PAGE) + listOf(PAGES[2].map(entry))
        val firstPageApps = APP_PAGE - 2
        val first = listOf(entry(HudAction.CAMERA)) + apps.take(firstPageApps) + entry(HudAction.MIC)
        val remaining = apps.drop(firstPageApps) + (listOf(HudAction.AR_TOOLS) + tools).map(entry)
        return listOf(first) + remaining.chunked(APP_PAGE) + listOf(PAGES[2].map(entry))
    }

    internal fun extensionPages(state: HudMenuState, menu: List<ExtensionHudBox>, handoff: Boolean = false): List<List<HudMenuEntry>> {
        val own = menu.map { item ->
            when (item.action) {
                ExtensionHudBox.MIC -> box(HudAction.MIC, state)
                ExtensionHudBox.CAMERA -> box(HudAction.CAMERA, state)
                ExtensionHudBox.SIZE -> box(HudAction.SIZE, state)
                else -> HudMenuEntry(HudAction.APP_ACTION, item.label, item.icon, item.action)
            }
        }
        val handoffBox = if (handoff) listOf(box(HudAction.CHAT_HANDOFF, state)) else emptyList()
        val boxes = (listOf(APP_BACK) + handoffBox + own).take(HudDocumentLimits.MAX_MENU_ITEMS - 1)
        return (boxes + box(HudAction.EXIT, state)).chunked(APP_PAGE)
    }

    /** Boxes on one page of an extension's view (2.x: five). */
    const val APP_PAGE = 5

    /** The JSOS box that leads from an extension's view back to the conversation (2.x). */
    val APP_BACK = HudMenuEntry(HudAction.APP_BACK, "JSOS", "home")

    fun box(action: HudAction, state: HudMenuState): HudMenuEntry = describeBox(action, state, launcher = false)

    private fun describeBox(action: HudAction, state: HudMenuState, launcher: Boolean): HudMenuEntry {
        fun entry(short: String, full: String, icon: String, launcherIcon: String = icon) =
            HudMenuEntry(action, if (launcher) full else short, if (launcher) launcherIcon else icon)

        return when (action) {
            HudAction.CAMERA -> entry("CAM", state.text(R.string.hud_menu_camera, "Kamera"), "camera")
            HudAction.PHOTO_ANALYSIS -> HudMenuEntry(action, state.text(R.string.hud_menu_photo_analysis, "Foto analysieren"), "photo-analysis")
            HudAction.OPEN_APPS -> HudMenuEntry(action, state.text(R.string.hud_menu_open_apps, "Apps"), "apps")
            HudAction.CHAT_PIN -> HudMenuEntry(action, state.text(R.string.hud_menu_pin, "Anpinnen"), "pin")
            HudAction.WORK_HISTORY -> HudMenuEntry(action, title(HudList.WORK_HISTORY, state), "list")
            HudAction.CHAT_HANDOFF -> HudMenuEntry(action, state.text(R.string.hint_handoff, "Share chat"), "chat")
            HudAction.MIC -> if (state.talking) entry("END", state.text(R.string.hud_menu_end_conversation, "Gespräch beenden"), "stop") else entry("MIC", state.text(R.string.hud_menu_microphone, "Mikrofon"), "mic")
            HudAction.CONTINUOUS_LISTEN -> if (state.continuousListening) {
                HudMenuEntry(action, state.text(R.string.hint_stop, "STOP"), "stop")
            } else {
                HudMenuEntry(action, state.text(R.string.hud_menu_continuous_listen, "Keep listening"), "mic")
            }
            HudAction.VOICE_VIEW -> HudMenuEntry(action, state.text(R.string.hud_menu_voice_only, "Voice only"), "mic")
            HudAction.AR_TOOLS -> entry("AR", state.text(R.string.hud_menu_ar_tools, "AR-Werkzeuge"), "hud", "ar-tools")
            HudAction.SIZE -> entry("SIZE", state.text(R.string.hud_menu_panel_position, "HUD-Position"), "size", "text-size")
            HudAction.MORE -> entry("MORE", state.text(R.string.hud_menu_settings, "Einstellungen"), "more", "settings")
            HudAction.COMMANDS -> entry("CMD", state.text(R.string.hud_menu_commands, "Befehle"), "code", "commands")
            HudAction.SESSIONS -> entry("SESS", state.text(R.string.hud_menu_sessions, "Sitzungen"), "list", "sessions")
            HudAction.QUIET -> {
                val status = state.quietUntil?.takeIf { it > 0L }?.let { " · " + quietTime(state, it) }.orEmpty()
                HudMenuEntry(action, title(HudList.QUIET, state) + status, "quiet")
            }
            HudAction.MEASUREMENTS -> HudMenuEntry(action, state.text(R.string.hud_menu_measurements, "Messwerte"), "metrics")
            HudAction.EXIT -> entry("EXIT", state.text(R.string.hud_menu_quit, "JSOS beenden"), "stop", "exit")
            else -> HudMenuEntry(action, action.name, "")
        }
    }

    /** The page a menu index is on, its boxes, and the index within the page. */
    fun page(index: Int): Pair<kotlin.collections.List<HudAction>, Int> {
        var rest = index.coerceIn(0, BOXES.lastIndex)
        for (page in PAGES) {
            if (rest < page.size) return page to rest
            rest -= page.size
        }
        return PAGES.last() to PAGES.last().lastIndex
    }

    fun title(list: HudList, state: HudMenuState): String =
        when (list) {
            HudList.SESSIONS -> state.text(R.string.hud_menu_sessions, list.title)
            HudList.OPTIONS -> state.text(R.string.hud_menu_settings, list.title)
            HudList.WORK_HISTORY -> state.uiResources?.tools?.text(R.string.tool_history) ?: list.title
            HudList.WORK_MODE -> state.text(R.string.tool_activity, list.title)
            HudList.CHAT_SETTINGS -> state.text(R.string.hud_settings_chat, list.title)
            HudList.AUDIO_SETTINGS -> state.text(R.string.hud_settings_audio, list.title)
            HudList.TALK_VISUAL -> state.text(R.string.hud_menu_avatar, list.title)
            HudList.QUIET -> state.text(R.string.hud_quiet, list.title)
            HudList.APP_NOTICES -> state.text(R.string.hud_menu_notifications, list.title)
            HudList.MEASUREMENTS -> state.text(R.string.hud_menu_measurements, list.title)
            HudList.AR -> state.text(R.string.hud_menu_ar_tools, list.title)
            HudList.DISPLAY -> state.text(R.string.hud_menu_display, list.title)
            HudList.LANGUAGE -> state.text(R.string.hud_menu_language, list.title)
            HudList.RING -> state.text(R.string.hud_menu_ring, list.title)
            HudList.COMMANDS -> state.text(R.string.hud_menu_commands, list.title)
            HudList.MODELS -> state.text(R.string.hud_menu_models, list.title)
            HudList.HIDDEN_SESSIONS -> state.text(R.string.hud_menu_hidden_sessions, list.title)
            HudList.HIDDEN_MODELS -> state.text(R.string.hud_menu_hidden_models, list.title)
            HudList.THINK -> state.text(R.string.hint_think, list.title)
            HudList.FAST -> state.text(R.string.hint_fast, list.title)
            HudList.HANDOFF -> state.text(R.string.hint_handoff, list.title)
            HudList.APP -> list.title
        }

    private fun workModeLabel(mode: HudWorkMode, state: HudMenuState) = when (mode) {
        HudWorkMode.OFF -> state.text(R.string.tool_off, "Off")
        HudWorkMode.ICON -> state.text(R.string.tool_icons, "Icons only")
        HudWorkMode.BRIEF -> state.text(R.string.tool_brief, "Brief")
        HudWorkMode.DETAIL -> state.text(R.string.tool_detailed, "Detailed")
    }

    /** Static HUD rows and choices offered for the current model, where available. */
    fun rows(
        list: HudList,
        state: HudMenuState,
        models: ModelOptions? = null,
    ): kotlin.collections.List<HudRow> =
        when (list) {
            HudList.OPTIONS -> listOf(
                HudRow(HudAction.DISPLAY, title(HudList.DISPLAY, state)),
                HudRow(HudAction.CHAT_SETTINGS, title(HudList.CHAT_SETTINGS, state)),
                HudRow(HudAction.AUDIO_SETTINGS, title(HudList.AUDIO_SETTINGS, state)),
                HudRow(HudAction.RING_TOOLS, title(HudList.RING, state)),
                HudRow(HudAction.AR_TOOLS, title(HudList.AR, state)),
            )
            HudList.WORK_HISTORY -> emptyList()
            HudList.WORK_MODE -> HudWorkMode.entries.map { mode ->
                val action = when (mode) {
                    HudWorkMode.OFF -> HudAction.WORK_OFF
                    HudWorkMode.ICON -> HudAction.WORK_ICON
                    HudWorkMode.BRIEF -> HudAction.WORK_BRIEF
                    HudWorkMode.DETAIL -> HudAction.WORK_DETAIL
                }
                HudRow(action, workModeLabel(mode, state), mark = mark(mode == state.display.workMode))
            }
            HudList.CHAT_SETTINGS -> listOfNotNull(
                HudRow(HudAction.OWN_MESSAGES, state.text(R.string.hud_settings_own, "Own messages"),
                    valueLabel = onOff(state, state.display.showOwn)),
                HudRow(HudAction.SEND_MODE, state.text(R.string.hud_settings_send, "Send mode"),
                valueLabel = if (state.sendAuto) state.text(R.string.hint_auto, "AUTO") else state.text(R.string.hint_ask, "ASK")),
                state.quietUntil?.let { until ->
                    HudRow(HudAction.QUIET, title(HudList.QUIET, state), valueLabel = quietTime(state, until))
                },
                state.appNoticesEnabled?.let { enabled ->
                    HudRow(HudAction.APP_NOTICES, title(HudList.APP_NOTICES, state), valueLabel = onOff(state, enabled))
                },
                HudRow(HudAction.WORK_MODE, title(HudList.WORK_MODE, state), valueLabel = workModeLabel(state.display.workMode, state)),
            )
            HudList.AUDIO_SETTINGS -> listOfNotNull(
                HudRow(HudAction.TTS, state.text(R.string.hud_settings_read, "Read aloud"),
                    valueLabel = onOff(state, state.speaking)),
                HudRow(HudAction.TTS_SOURCE, state.text(R.string.hud_settings_voice, "Voice"),
                    valueLabel = state.voice.uppercase()),
                HudRow(HudAction.TTS_OUT, state.text(R.string.hud_settings_output, "Audio output"),
                    valueLabel = outputName(state)),
                HudRow(HudAction.DARK_HUD_VOICE, state.text(R.string.hud_settings_dark, "Dark Voice"),
                    valueLabel = onOff(state, state.darkHudVoice)),
                state.talkVisualLabel?.let { label ->
                    HudRow(HudAction.TALK_VISUAL, label.take(HudProjection.MAX_ROW_CHARS),
                        detail = "Live Talk", valueLabel = onOff(state, state.talkVisualEnabled))
                },
            )
            HudList.LANGUAGE -> listOf(
                HudRow(
                    HudAction.SELECT_LANGUAGE,
                    state.text(R.string.hud_menu_system, "System"),
                    mark = mark(state.uiLanguage.isBlank()),
                ),
            ) + UiLanguages.options.filter { it.tag.isNotBlank() }.map { language ->
                HudRow(
                    HudAction.SELECT_LANGUAGE,
                    language.nativeName,
                    mark = mark(state.uiLanguage == language.tag),
                    value = language.tag,
                )
            }
            HudList.MEASUREMENTS -> if (!state.measurementsAvailable) emptyList() else buildList {
                add(HudRow(HudAction.SELECT_MEASUREMENT, state.text(R.string.hud_menu_measurement_off, "Anzeige aus"), mark = mark(state.selectedMeasurement == null)))
                for ((id, choice) in measurementChoices) {
                    val current = state.measurement.takeIf { state.selectedMeasurement == id }
                    val labelId = when (id) {
                        "speed" -> R.string.hud_menu_speed
                        "pulse" -> R.string.hud_menu_pulse_watch
                        "ring_pulse" -> R.string.hud_menu_pulse_ring
                        "pressure" -> R.string.hud_menu_blood_pressure
                        else -> null
                    }
                    val name = labelId?.let { state.text(it, choice.first) } ?: choice.first
                    val label = current?.let { "$name  ${it.value}" } ?: name
                    val detail = current?.let { reading ->
                        val time = reading.observedAtMs?.let {
                            java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                                .format(java.util.Date(it))
                        }
                        listOfNotNull(reading.detail, time).joinToString(" · ")
                    } ?: when (id) {
                        "pulse", "ring_pulse" -> state.text(R.string.hud_menu_measure_now, choice.second)
                        "spo2" -> state.text(R.string.hud_menu_measure_ring, choice.second)
                        "pressure" -> state.text(R.string.hud_menu_health_last, choice.second)
                        else -> choice.second
                    }
                    add(HudRow(HudAction.SELECT_MEASUREMENT, label, detail,
                        mark(state.selectedMeasurement == id), value = id))
                }
            }
            HudList.QUIET -> {
                val until = state.quietUntil ?: 0L
                listOf(
                    HudRow(HudAction.QUIET_SET, onOff(state, false), mark = mark(until == 0L), value = "0"),
                    HudRow(HudAction.QUIET_SET, state.text(R.string.hud_quiet_half, "30 min"), value = "30"),
                    HudRow(HudAction.QUIET_SET, state.text(R.string.hud_quiet_one, "1 hour"), value = "60"),
                    HudRow(HudAction.QUIET_SET, state.text(R.string.hud_quiet_two, "2 hours"), value = "120"),
                    HudRow(
                        HudAction.QUIET_SET,
                        state.text(R.string.hud_quiet_always, "Until turned off"),
                        mark = mark(until == Long.MAX_VALUE),
                        value = "-1",
                    ),
                )
            }
            HudList.APP_NOTICES -> state.appNoticesEnabled?.let { enabled ->
                listOf(
                    HudRow(HudAction.APP_NOTICES_ON, state.text(R.string.hud_menu_on, "AN"), mark = mark(enabled)),
                    HudRow(HudAction.APP_NOTICES_OFF, state.text(R.string.hud_menu_off, "AUS"), mark = mark(!enabled)),
                )
            }.orEmpty()
            HudList.TALK_VISUAL ->
                if (state.talkVisualLabel == null) {
                    emptyList()
                } else {
                    listOf(
                        HudRow(HudAction.TALK_VISUAL_ON, state.text(R.string.hud_menu_on, "ON"), mark = mark(state.talkVisualEnabled)),
                        HudRow(HudAction.TALK_VISUAL_OFF, state.text(R.string.hud_menu_off, "OFF"), mark = mark(!state.talkVisualEnabled)),
                    )
                }
            HudList.AR ->
                listOf(
                    HudRow(HudAction.CHAT_PIN, state.text(R.string.hud_menu_pin, "Anpinnen")),
                    HudRow(HudAction.AR_PICTURE, "AR PIC", state.text(R.string.hud_menu_ar_photo, "Take AR picture")),
                    HudRow(
                        HudAction.AR_RECORD_START,
                        "AR REC",
                        state.text(R.string.hud_menu_ar_start, "Start AR recording"),
                        mark = if (state.arRecording) "*" else "",
                    ),
                    HudRow(HudAction.AR_RECORD_STOP, "AR STOP", state.text(R.string.hud_menu_ar_stop, "Stop AR recording")),
                )
            HudList.DISPLAY -> {
                val size = state.display.size
                val position = when (state.display.position) {
                    ViewPosition.FULL -> state.text(R.string.hud_settings_position_top, "Top")
                    ViewPosition.MID -> state.text(R.string.hud_settings_position_middle, "Middle")
                    ViewPosition.BOTTOM -> state.text(R.string.hud_settings_position_bottom, "Bottom")
                }
                val language = UiLanguages.options.firstOrNull { it.tag == state.uiLanguage && it.tag.isNotBlank() }
                    ?.nativeName ?: state.text(R.string.hud_menu_system, "System")
                listOf(
                    HudRow(HudAction.SIZE, state.text(R.string.hud_menu_panel_position, "HUD position"), valueLabel = position),
                    HudRow(
                        HudAction.TEXT_EXTRA_SMALL,
                        state.text(R.string.hud_menu_text_extra_small, "Very small"),
                        state.text(R.string.hud_menu_size_small_detail, "Smallest text"),
                        mark(size == ViewSize.COMPACT && state.display.compactTextSize == ViewCompactTextSize.EXTRA_SMALL),
                    ),
                    HudRow(
                        HudAction.TEXT_SMALL,
                        state.text(R.string.hud_menu_text_small, "Small"),
                        mark = mark(size == ViewSize.COMPACT && state.display.compactTextSize == ViewCompactTextSize.SMALL),
                    ),
                    HudRow(
                        HudAction.TEXT_COMPACT,
                        state.text(R.string.hud_menu_compact, "COMPACT"),
                        mark = mark(size == ViewSize.COMPACT && state.display.compactTextSize == null),
                    ),
                    HudRow(HudAction.TEXT_NORMAL, state.text(R.string.hud_menu_normal, "NORMAL"), state.text(R.string.hud_menu_size_balanced_detail, "Balanced text"), mark(size == ViewSize.NORMAL)),
                    HudRow(HudAction.TEXT_COMFORTABLE, state.text(R.string.hud_menu_comfort, "COMFORT"), state.text(R.string.hud_menu_size_large_detail, "Larger text"), mark(size == ViewSize.COMFORTABLE)),
                    HudRow(HudAction.TEXT_LARGE, state.text(R.string.hud_menu_large, "LARGE"), state.text(R.string.hud_menu_size_largest_detail, "Largest text"), mark(size == ViewSize.LARGE)),
                    HudRow(HudAction.LANGUAGE, title(HudList.LANGUAGE, state), valueLabel = language),
                )
            }
            HudList.RING ->
                ringStatusRow(state) +
                    listOf(
                        HudRow(HudAction.RING_PAIR, state.text(R.string.hud_menu_pair, "PAIR"), state.text(R.string.hud_menu_ring_pair_detail, "Scan or reconnect R08")),
                        HudRow(HudAction.RING_TRIPLE, state.text(R.string.hud_menu_triple, "TAP 3 %1\$s", state.ring.tripleLabel), state.text(R.string.hud_menu_ring_triple_detail, "Cycle triple tap action")),
                        HudRow(
                            HudAction.RING_QUADRUPLE,
                            state.text(R.string.hud_menu_quad, "TAP 4 %1\$s", state.ring.quadruple.label),
                            state.text(R.string.hud_menu_ring_quad_detail, "Cycle quadruple tap action"),
                        ),
                        HudRow(HudAction.RING_FORGET, state.text(R.string.hud_menu_forget, "FORGET"), state.text(R.string.hud_menu_ring_forget_detail, "Remove saved R08 bond")),
                        HudRow(HudAction.RING_SETUP, state.text(R.string.hud_menu_access, "ACCESS"), state.text(R.string.hud_menu_ring_setup_detail, "Open service setup")),
                    )
            HudList.COMMANDS ->
                commands.map { (command, description, id) ->
                    HudRow(HudAction.COMMAND, command, state.text(id, description), value = command)
                }
            HudList.THINK ->
                modeRows(HudAction.THINK, thinkChoices(models?.thinkingLevels.orEmpty()), models?.thinkingLevel)
            HudList.FAST ->
                modeRows(HudAction.COMMAND, FAST, models?.fastMode)
            HudList.SESSIONS, HudList.MODELS, HudList.HIDDEN_SESSIONS, HudList.HIDDEN_MODELS, HudList.HANDOFF, HudList.APP -> emptyList()
        }

    private fun quietTime(state: HudMenuState, until: Long): String = when (until) {
        0L -> onOff(state, false)
        Long.MAX_VALUE -> onOff(state, true)
        else -> java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date(until))
    }

    private fun onOff(state: HudMenuState, enabled: Boolean): String =
        if (enabled) state.text(R.string.hud_menu_on, "ON") else state.text(R.string.hud_menu_off, "OFF")

    internal fun settingsIcon(action: HudAction): String =
        when (action) {
            HudAction.DISPLAY -> "hud"
            HudAction.CHAT_SETTINGS -> "chat"
            HudAction.WORK_MODE -> "list"
            HudAction.AUDIO_SETTINGS -> "tts"
            HudAction.RING_TOOLS -> "ring"
            HudAction.AR_TOOLS -> "camera"
            else -> ""
        }

    private fun outputName(state: HudMenuState): String =
        when (state.ttsOut) {
            "GLASSES" -> state.text(R.string.hud_menu_glasses, state.ttsOut)
            "PHONE" -> state.text(R.string.hud_menu_phone, state.ttsOut)
            "OFF" -> state.text(R.string.hud_menu_off, state.ttsOut)
            else -> state.ttsOut
        }

    private fun modeRows(
        action: HudAction,
        choices: kotlin.collections.List<Triple<String, String, String>>,
        confirmed: String?,
    ): kotlin.collections.List<HudRow> =
        choices.map { (label, command, description) ->
            HudRow(
                action,
                label,
                description,
                mark = mark(confirmed?.trim()?.equals(command.substringAfterLast(' '), ignoreCase = true) == true),
                value = command,
            )
        }

    internal fun confirmedThinkingLabel(raw: String?): String? {
        val level = raw?.trim()?.lowercase()?.takeIf { it != "default" && MODE_TOKEN.matches(it) } ?: return null
        return THINK.firstOrNull { it.second == "/think $level" }?.first ?: level.uppercase()
    }

    private fun thinkChoices(
        catalog: kotlin.collections.List<String>,
    ): kotlin.collections.List<Triple<String, String, String>> {
        if (catalog.isEmpty()) return THINK + THINK_DEFAULT
        return catalog.map { it.trim().lowercase() }
            .filter { it != "default" && MODE_TOKEN.matches(it) }
            .distinct()
            .map { level ->
                val command = "/think $level"
                THINK.firstOrNull { it.second == command } ?: Triple(level.uppercase(), command, "Thinking level")
            } + THINK_DEFAULT
    }

    private fun mark(on: Boolean): String = if (on) "*" else ""

    /** 2.x's RING TOOLS status line on top: bridge and ring; a tap on it does nothing. */
    private fun ringStatusRow(state: HudMenuState): kotlin.collections.List<HudRow> =
        when (state.ringStatus) {
            RingStatus.CONNECTED -> listOf(HudRow(
                HudAction.RING_STATUS,
                state.text(R.string.hud_menu_ring_connected, "R08 CONNECTED"),
                state.text(R.string.hud_menu_bridge_on, "Bridge on"),
                mark = "*",
            ))
            RingStatus.SEARCHING -> listOf(HudRow(
                HudAction.RING_STATUS,
                state.text(R.string.hud_menu_ring_searching, "R08 SEARCHING"),
                state.text(R.string.hud_menu_bridge_on, "Bridge on"),
            ))
            RingStatus.OFF -> listOf(HudRow(
                HudAction.RING_STATUS,
                state.text(R.string.hud_menu_bridge_off, "BRIDGE OFF"),
                state.text(R.string.hud_menu_bridge_setup, "Use ACCESS"),
            ))
            else -> emptyList()
        }

    /** Slash command IDs stay in gateway syntax; only their descriptions are translated. */
    private val commands =
        listOf(
            Triple("/status", "Show status", R.string.hud_menu_cmd_status),
            Triple("/model", "Switch model", R.string.hud_menu_cmd_model),
            Triple("/think", "Thinking level", R.string.hud_menu_cmd_think),
            Triple("/fast", "Fast mode", R.string.hud_menu_cmd_fast),
            Triple("/reset", "New session", R.string.hud_menu_cmd_new),
            Triple("/stop", "Stop generation", R.string.hud_menu_cmd_stop),
            Triple("/help", "Show help", R.string.hud_menu_cmd_help),
            Triple("/commands", "List commands", R.string.hud_menu_cmd_commands),
            Triple("/compact", "Compact context", R.string.hud_menu_cmd_compact),
            Triple("/context", "Show context", R.string.hud_menu_cmd_context),
            Triple("/usage", "Usage info", R.string.hud_menu_cmd_usage),
            Triple("/whoami", "Show identity", R.string.hud_menu_cmd_identity),
            Triple("/reasoning", "Toggle reasoning", R.string.hud_menu_cmd_reason),
            Triple("/elevated", "Elevated mode", R.string.hud_menu_cmd_elevated),
            Triple("/verbose", "Verbose output", R.string.hud_menu_cmd_verbose),
            Triple("/exec", "Exec settings", R.string.hud_menu_cmd_exec),
            Triple("/subagents", "Sub-agents", R.string.hud_menu_cmd_subagents),
        )

    private val MODE_TOKEN = Regex("[a-z0-9_-]+")
    private val THINK_DEFAULT = Triple("DEFAULT", "/think default", "Gateway default")
    private val FAST =
        listOf(
            Triple("DEFAULT", "/fast default", "Gateway default"),
            Triple("OFF", "/fast off", "Standard speed"),
            Triple("AUTO", "/fast auto", "Automatic fast mode"),
            Triple("ON", "/fast on", "Enable fast mode"),
            Triple("ULTRAFAST", "/fast ultrafast", "When supported by the provider"),
        )

    /** 2.x's fallback levels when the gateway does not offer a list. */
    val THINK: kotlin.collections.List<Triple<String, String, String>> =
        listOf(
            Triple("OFF", "/think off", "Disable thinking"),
            Triple("MIN", "/think minimal", "Minimal thinking"),
            Triple("LOW", "/think low", "Low thinking"),
            Triple("MED", "/think medium", "Medium thinking"),
            Triple("HIGH", "/think high", "High thinking"),
            Triple("XHIGH", "/think xhigh", "Extra high"),
            Triple("AUTO", "/think adaptive", "Adaptive thinking"),
            Triple("MAX", "/think max", "Maximum thinking"),
            Triple("ON", "/think on", "Provider default"),
        )

    /** 2.x's relative session time ("now", "5m ago", "yesterday"). */
    fun relativeTime(
        timestampMs: Long,
        nowMs: Long,
    ): String {
        val diff = nowMs - timestampMs
        if (diff < 60_000L) return "now"
        val minutes = diff / 60_000L
        val hours = minutes / 60
        val days = hours / 24
        return when {
            minutes < 60 -> "${minutes}m ago"
            hours < 24 -> "${hours}h ago"
            days == 1L -> "yesterday"
            days < 30 -> "${days}d ago"
            else -> "${days / 30}mo ago"
        }
    }
}
