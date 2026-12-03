package com.jsos.phone.hud

import com.jsos.core.hud.document.HudDocumentLimits
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudMeasurement
import com.jsos.core.hud.document.ViewPosition
import com.jsos.core.hud.document.ViewSize
import com.jsos.core.openclaw.ModelOptions
import com.jsos.core.protocol.RingStatus
import com.jsos.core.protocol.RingTapAction
import com.jsos.extension.phone.ExtensionHudApp
import com.jsos.extension.phone.ExtensionHudBox

/**
 * What a menu box or a list row does. The boxes and rows are JSOS 2.x's (`MenuBarItem`,
 * `MoreMenuItem`, the AR / DISPLAY / RING sub-menus, the slash commands); CODEX belongs to the
 * optional module; 2.x's WATCH step of TTS OUT waits for the watch.
 */
enum class HudAction {
    CHAT,
    CAMERA,
    MIC,
    AR_TOOLS,
    SIZE,
    MORE,
    COMMANDS,
    SESSIONS,
    EXIT,
    DISPLAY,
    RING_TOOLS,
    TTS,
    TTS_SOURCE,
    SEND_MODE,
    DARK_HUD_VOICE,
    TALK_VISUAL,
    TALK_VISUAL_ON,
    TALK_VISUAL_OFF,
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
    TALK_VISUAL("AVATAR"),
    APP_NOTICES("APP-MELDUNGEN"),
    MEASUREMENTS("Messwerte"),
    AR("AR TOOLS"),
    DISPLAY("DISPLAY"),
    RING("RING TOOLS"),
    COMMANDS("COMMANDS"),
    MODELS("MODELS"),
    THINK("THINK"),
    FAST("FAST"),
    HIDDEN_SESSIONS("HIDDEN SESSIONS"),
    HIDDEN_MODELS("HIDDEN MODELS"),

    /** A list of an extension's glasses view; its title comes from the extension. */
    APP(""),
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
)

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
    ) : HudFocus

    data class List(
        val list: HudList,
        val index: Int,
        val parent: HudList? = null,
        val parentOrigin: HudList? = null,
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
) {
    fun nextSize(): HudDisplay = copy(size = ViewSize.entries[(size.ordinal + 1) % ViewSize.entries.size])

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
                ViewSize.COMPACT -> 1.44f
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
    val appNoticesEnabled: Boolean? = null,
    val measurementsAvailable: Boolean = false,
    val selectedMeasurement: String? = null,
    val measurement: HudMeasurement? = null,
)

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

    /** Chat is the anchor; preserve the compact menu's relative order between the reserved neighbours. */
    internal fun launcherEntries(state: HudMenuState, extensions: List<ExtensionHudApp>): List<HudMenuEntry> {
        val assigned = listOf(2, 3, -4).mapNotNull { slot ->
            val index = extensions.indexOfFirst { it.launcherPosition == slot }
            if (index < 0) null else index to slot
        }.toMap()
        val builtIns = BOXES.size + 1 + if (state.measurementsAvailable) 1 else 0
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
                if (entry.action != HudAction.SESSIONS && entry.action !in ends && pinned.values.none { it === entry }) add(entry)
            }
            pinned[-4]?.let(::add)
            ends.forEach { add(box(it)) }
        }
    }

    private fun arrangePages(
        state: HudMenuState,
        apps: List<HudMenuEntry>,
        entry: (HudAction) -> HudMenuEntry,
    ): List<List<HudMenuEntry>> {
        val tools = if (state.measurementsAvailable) PAGES[1] + HudAction.MEASUREMENTS else PAGES[1]
        if (apps.isEmpty()) return listOf(PAGES[0].map(entry), tools.map(entry), PAGES[2].map(entry))
        val firstPageApps = APP_PAGE - 2
        val first = listOf(entry(HudAction.CAMERA)) + apps.take(firstPageApps) + entry(HudAction.MIC)
        val remaining = apps.drop(firstPageApps) + (listOf(HudAction.AR_TOOLS) + tools).map(entry)
        return listOf(first) + remaining.chunked(APP_PAGE) + listOf(PAGES[2].map(entry))
    }

    internal fun extensionPages(state: HudMenuState, menu: List<ExtensionHudBox>): List<List<HudMenuEntry>> {
        val own = menu.map { item ->
            when (item.action) {
                ExtensionHudBox.MIC -> box(HudAction.MIC, state)
                ExtensionHudBox.CAMERA -> box(HudAction.CAMERA, state)
                ExtensionHudBox.SIZE -> box(HudAction.SIZE, state)
                else -> HudMenuEntry(HudAction.APP_ACTION, item.label, item.icon, item.action)
            }
        }
        val boxes = (listOf(APP_BACK) + own).take(HudDocumentLimits.MAX_MENU_ITEMS - 1)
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
            HudAction.CAMERA -> entry("CAM", "Kamera", "camera")
            HudAction.MIC -> if (state.talking) entry("END", "Gespräch beenden", "stop") else entry("MIC", "Mikrofon", "mic")
            HudAction.AR_TOOLS -> entry("AR", "AR-Werkzeuge", "hud", "ar-tools")
            HudAction.SIZE -> entry("SIZE", "Panelhöhe", "size", "text-size")
            HudAction.MORE -> entry("MORE", "Einstellungen", "more", "settings")
            HudAction.COMMANDS -> entry("CMD", "Befehle", "code", "commands")
            HudAction.SESSIONS -> entry("SESS", "Sitzungen", "list", "sessions")
            HudAction.MEASUREMENTS -> HudMenuEntry(action, "Messwerte", "metrics")
            HudAction.EXIT -> entry("EXIT", "JSOS beenden", "stop", "exit")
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

    /** Static HUD rows and choices offered for the current model, where available. */
    fun rows(
        list: HudList,
        state: HudMenuState,
        models: ModelOptions? = null,
    ): kotlin.collections.List<HudRow> =
        when (list) {
            HudList.OPTIONS ->
                listOfNotNull(
                    HudRow(HudAction.AR_TOOLS, "AR TOOLS"),
                    HudRow(HudAction.DISPLAY, "DISPLAY"),
                    HudRow(HudAction.RING_TOOLS, "RING TOOLS"),
                    HudRow(
                        HudAction.TTS,
                        if (state.speaking) "TTS ON" else "TTS OFF",
                        mark = if (state.speaking) "*" else "",
                    ),
                    HudRow(HudAction.TTS_SOURCE, "SRC ${state.voice.uppercase()}"),
                    HudRow(HudAction.TTS_OUT, "OUT ${state.ttsOut}"),
                    HudRow(
                        HudAction.SEND_MODE,
                        if (state.sendAuto) "SEND AUTO" else "SEND ASK",
                        mark = if (state.sendAuto) "*" else "",
                    ),
                    HudRow(
                        HudAction.DARK_HUD_VOICE,
                        if (state.darkHudVoice) "DARK VOICE ON" else "DARK VOICE OFF",
                        mark = if (state.darkHudVoice) "*" else "",
                    ),
                    state.talkVisualLabel?.let { label ->
                        val status = if (state.talkVisualEnabled) "ON" else "OFF"
                        val name = label.uppercase().take(HudProjection.MAX_ROW_CHARS - 4)
                        HudRow(HudAction.TALK_VISUAL, "$name $status", "Live Talk")
                    },
                    state.appNoticesEnabled?.let { enabled ->
                        HudRow(HudAction.APP_NOTICES, if (enabled) "APP-MELDUNGEN AN" else "APP-MELDUNGEN AUS")
                    },
                )
            HudList.MEASUREMENTS -> if (!state.measurementsAvailable) emptyList() else buildList {
                add(HudRow(HudAction.SELECT_MEASUREMENT, "Anzeige aus", mark = mark(state.selectedMeasurement == null)))
                for ((id, choice) in measurementChoices) {
                    val current = state.measurement.takeIf { state.selectedMeasurement == id }
                    val label = current?.let { "${choice.first}  ${it.value}" } ?: choice.first
                    val detail = current?.let { reading ->
                        val time = reading.observedAtMs?.let {
                            java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                                .format(java.util.Date(it))
                        }
                        listOfNotNull(reading.detail, time).joinToString(" · ")
                    } ?: choice.second
                    add(HudRow(HudAction.SELECT_MEASUREMENT, label, detail,
                        mark(state.selectedMeasurement == id), value = id))
                }
            }
            HudList.APP_NOTICES -> state.appNoticesEnabled?.let { enabled ->
                listOf(
                    HudRow(HudAction.APP_NOTICES_ON, "AN", mark = mark(enabled)),
                    HudRow(HudAction.APP_NOTICES_OFF, "AUS", mark = mark(!enabled)),
                )
            }.orEmpty()
            HudList.TALK_VISUAL ->
                if (state.talkVisualLabel == null) {
                    emptyList()
                } else {
                    listOf(
                        HudRow(HudAction.TALK_VISUAL_ON, "ON", mark = mark(state.talkVisualEnabled)),
                        HudRow(HudAction.TALK_VISUAL_OFF, "OFF", mark = mark(!state.talkVisualEnabled)),
                    )
                }
            HudList.AR ->
                listOf(
                    HudRow(HudAction.CHAT_PIN, "Anpinnen"),
                    HudRow(HudAction.AR_PICTURE, "AR PIC", "Take AR picture"),
                    HudRow(
                        HudAction.AR_RECORD_START,
                        "AR REC",
                        "Start AR recording",
                        mark = if (state.arRecording) "*" else "",
                    ),
                    HudRow(HudAction.AR_RECORD_STOP, "AR STOP", "Stop AR recording"),
                )
            HudList.DISPLAY -> {
                val size = state.display.size
                listOf(
                    HudRow(HudAction.TEXT_COMPACT, "COMPACT", "Smallest text", mark(size == ViewSize.COMPACT)),
                    HudRow(HudAction.TEXT_NORMAL, "NORMAL", "Balanced text", mark(size == ViewSize.NORMAL)),
                    HudRow(HudAction.TEXT_COMFORTABLE, "COMFORT", "Larger text", mark(size == ViewSize.COMFORTABLE)),
                    HudRow(HudAction.TEXT_LARGE, "LARGE", "Largest text", mark(size == ViewSize.LARGE)),
                    HudRow(
                        HudAction.OWN_MESSAGES,
                        if (state.display.showOwn) "YOU ON" else "YOU OFF",
                        if (state.display.showOwn) "Hide your messages" else "Show your messages",
                        mark(state.display.showOwn),
                    ),
                )
            }
            HudList.RING ->
                ringStatusRow(state.ringStatus) +
                    listOf(
                        HudRow(HudAction.RING_PAIR, "PAIR", "Scan or reconnect R08"),
                        HudRow(HudAction.RING_TRIPLE, "TAP 3 ${state.ring.tripleLabel}", "Cycle triple tap action"),
                        HudRow(
                            HudAction.RING_QUADRUPLE,
                            "TAP 4 ${state.ring.quadruple.label}",
                            "Cycle quadruple tap action",
                        ),
                        HudRow(HudAction.RING_FORGET, "FORGET", "Remove saved R08 bond"),
                        HudRow(HudAction.RING_SETUP, "ACCESS", "Open service setup"),
                    )
            HudList.COMMANDS ->
                COMMANDS.map { (command, description) ->
                    HudRow(HudAction.COMMAND, command, description, value = command)
                }
            HudList.THINK ->
                modeRows(HudAction.THINK, thinkChoices(models?.thinkingLevels.orEmpty()), models?.thinkingLevel)
            HudList.FAST ->
                modeRows(HudAction.COMMAND, FAST, models?.fastMode)
            HudList.SESSIONS, HudList.MODELS, HudList.HIDDEN_SESSIONS, HudList.HIDDEN_MODELS, HudList.APP -> emptyList()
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
    private fun ringStatusRow(status: String): kotlin.collections.List<HudRow> =
        when (status) {
            RingStatus.CONNECTED -> listOf(HudRow(HudAction.RING_STATUS, "R08 CONNECTED", "Bridge on", mark = "*"))
            RingStatus.SEARCHING -> listOf(HudRow(HudAction.RING_STATUS, "R08 SEARCHING", "Bridge on"))
            RingStatus.OFF -> listOf(HudRow(HudAction.RING_STATUS, "BRIDGE OFF", "Use ACCESS"))
            else -> emptyList()
        }

    /** Slash commands for CMD; the model and mode entries open their own lists. */
    val COMMANDS: kotlin.collections.List<Pair<String, String>> =
        listOf(
            "/status" to "Show status",
            "/model" to "Switch model",
            "/think" to "Thinking level",
            "/fast" to "Fast mode",
            "/reset" to "New session",
            "/stop" to "Stop generation",
            "/help" to "Show help",
            "/commands" to "List commands",
            "/compact" to "Compact context",
            "/context" to "Show context",
            "/usage" to "Usage info",
            "/whoami" to "Show identity",
            "/reasoning" to "Toggle reasoning",
            "/elevated" to "Elevated mode",
            "/verbose" to "Verbose output",
            "/exec" to "Exec settings",
            "/subagents" to "Sub-agents",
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
