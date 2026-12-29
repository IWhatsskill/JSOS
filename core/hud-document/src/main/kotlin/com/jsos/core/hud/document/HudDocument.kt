package com.jsos.core.hud.document

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Declarative HUD document: Core describes *what* the glasses show, the HUD app only renders it.
 *
 * A document is a revisioned tree of [HudNode]s. Revisions are monotonic per surface so the
 * renderer can drop stale frames. Limits in [HudDocumentLimits] are enforced on both ends.
 */
@Serializable
data class HudDocument(
    val revision: Long,
    val root: HudNode,
    /** How the wearer wants it drawn; the default is left off the wire (protocol 3.1). */
    val view: HudView = HudView(),
    /**
     * The last wearer input Core had handled when it built this document, by the glasses' own
     * count (`HudInputBody.n`): the glasses drop their guesses up to it ([HudPrediction]).
     */
    val input: Long = 0,
) {
    /** Stable across redraws. Resolve the visible surface locally so predicted moves match Core's answer. */
    val windowKey: String
        get() {
            if (view.windowId == 0L) return ""
            val children = (root as? Panel)?.children ?: return ""
            val bar = children.filterIsInstance<MenuBar>().singleOrNull()
            return when {
                bar?.launcher == true -> if (bar.selected < 0) "home" else "apps"
                children.singleOrNull() is ListPanel -> "list:${view.windowId}"
                bar != null -> "menu:${view.windowId}"
                else -> "content:${view.windowId}"
            }
        }
}

/** The ring shortcut is available in the ordinary chat if its controls include photo analysis. */
fun HudDocument.offersDirectChatPhoto(): Boolean {
    val panel = root as? Panel ?: return false
    return !view.voiceOnly && view.directPhotoOnTap && HudLayouts.isRokidConversation(view.layout) && !panel.outlined &&
        view.chatTools?.items?.any { it.actionId == MenuItem.ACTION_PHOTO_ANALYSIS } == true &&
        panel.children.firstOrNull() is TopStrip &&
        panel.children.none { it is ListPanel || it is MenuBar || it is StagedInput } &&
        view.companion != HudCompanionPhase.LISTENING && view.companion != HudCompanionPhase.SPEAKING
}

/** A conversation card that the wearer can pin while its usual transcript owns the display. */
fun HudDocument.isPinnableChat(): Boolean = pinConversation()?.none { it is StagedInput } == true

/** The recognized voice command may still be visible as a text-only draft on its own chat. */
fun HudDocument.isVoicePinnableChat(): Boolean {
    if (card != null) return false
    val drafts = pinConversation()?.filterIsInstance<StagedInput>() ?: return false
    if (drafts.isEmpty()) return true
    val draft = drafts.singleOrNull() ?: return false
    return (draft.text.isNotBlank() || draft.listening) && draft.photos == 0 && draft.thumbnails.isEmpty()
}

private fun HudDocument.pinConversation(): List<HudNode>? {
    val panel = root as? Panel ?: return null
    if (view.voiceOnly || !HudLayouts.isRokidConversation(view.layout) || panel.outlined) return null
    return panel.children.takeIf { nodes ->
        nodes.firstOrNull() is TopStrip && nodes.any { it is Message } &&
            nodes.none { it is MenuBar || it is ListPanel }
    }
}

/**
 * Reading size and the part of the display the HUD uses, both chosen by the wearer on the glasses
 * menu and kept by Core. The presets and the three positions are the JSOS 2.x ones.
 */
@Serializable
data class HudView(
    val size: ViewSize = ViewSize.NORMAL,
    val position: ViewPosition = ViewPosition.FULL,
    /** Stable wire ID; an older document omits it, and an older HUD ignores it. */
    val layout: String = HudLayouts.CLASSIC,
    val menuStyle: String = HudMenuStyles.CLASSIC,
    /** Opaque identity of this navigation context. Older peers omit this field. */
    val windowId: Long = 0,
    val weather: HudWeather? = null,
    val navigation: HudNavigation? = null,
    /** Reserve the weather slot even while the phone has no current local reading. */
    val weatherEnabled: Boolean = false,
    /** Same carousel semantics as Rokid; older HUDs render its familiar rail. */
    val segmentedLauncher: Boolean = false,
    /** The single reading explicitly selected for this glasses link. */
    val measurement: HudMeasurement? = null,
    /** Core identifies a conversation with height controls. The HUD checks local focus before editing. */
    val chatHeightControl: Boolean = false,
    /** Ephemeral dictation identity, present for the visible microphone turn, never for individual amplitudes. */
    val microphoneTurn: Long = 0L,
    /** Confirmed activity for this view. Older senders leave the presentation to the existing strip. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val companion: HudCompanionPhase? = null,
    /** Mutually exclusive with microphoneTurn. Only a measured playing reply owns this meter. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val speakerTurn: Long = 0L,
    val chatHeader: HudChatHeader? = null,
    /** An app opened from a temporary notice scrolls independently of the underlying chat. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val noticeApp: String? = null,
    /** A confirmed wait for the active question's first reply. Null lets the renderer infer legacy waits. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val awaitingReply: Boolean? = null,
    /** Main gateway conversations open on one answer, with the transcript available in history. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val focusLatestReply: Boolean = false,
    /** 0 follows the live tail. Larger values identify successively older display windows. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val historyDepth: Int = 0,
    /** Local prediction can open these controls directly below the current chat. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val chatTools: MenuBar? = null,
    val directPhotoOnTap: Boolean = true,
    /** An explicit ring-started conversation keeps its STOP control accessible between turns. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val continuousListening: Boolean = false,
    /** Optional compact chat refinement. Older HUDs still render the COMPACT preset. */
    val compactTextSize: ViewCompactTextSize? = null,
    /** Show the companion in place of the transcript, keeping the same chat and audio turns. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val voiceOnly: Boolean = false,
    /** Maps can remain active while recalculating and while it has no current maneuver. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val navigationActive: Boolean = false,
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val work: HudWork? = null,
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val workMode: HudWorkMode = HudWorkMode.BRIEF,
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val workCount: Int = 0,
) {
    val hasActiveNavigation: Boolean get() = navigationActive || navigation != null
}

/** Backend values for the active conversation. Unknown values stay absent. */
@Serializable
data class HudChatHeader(
    val agent: String? = null,
    val model: String? = null,
    val thinking: String? = null,
)

@Serializable
enum class HudCompanionPhase { IDLE, LISTENING, THINKING, SPEAKING }

@Serializable
enum class HudWork { THINK, SEARCH, READ, WORK, WRITE, WAIT }

@Serializable
enum class HudWorkMode { OFF, ICON, BRIEF, DETAIL }

@Serializable
data class HudMeasurement(
    val label: String,
    val value: String,
    val detail: String,
    val observedAtMs: Long? = null,
)

@Serializable
data class HudWeather(
    val temperatureC: Int,
    val weatherCode: Int,
    val isDay: Boolean,
    /** Unix seconds of a provider observation being shown as a cached fallback. */
    val cachedObservedAt: Long? = null,
)

@Serializable
data class HudNavigation(
    val instruction: String,
    val maneuver: String = "",
    val distance: String = "",
    val nextManeuver: String = "",
    /** Maps' first clause when the next maneuver is displayed separately without a distance. */
    val primaryInstruction: String? = null,
)

object HudMenuStyles {
    const val CLASSIC = "classic"
    const val ROKID = "rokid"

    // Beta 2 stores this wire value for the Arc menu. Keep existing preferences readable.
    const val ARC = "jarvis"

    fun hasCarousel(id: String?): Boolean = id == ROKID || id == ARC
    fun normalize(id: String?): String = when (id) {
        ROKID -> ROKID
        ARC -> ARC
        else -> CLASSIC
    }
}

object HudLayouts {
    const val CLASSIC = "classic"
    const val FOCUS = "focus"
    const val DIALOG = "dialog"
    const val GLANCE = "glance"
    const val ROKID_CHAT = "rokid_chat"

    fun isRokidConversation(id: String?): Boolean = id == ROKID_CHAT || id == GLANCE

    fun normalize(id: String?): String =
        when (id) {
            FOCUS -> FOCUS
            DIALOG -> DIALOG
            GLANCE -> GLANCE
            ROKID_CHAT -> ROKID_CHAT
            else -> CLASSIC
        }
}

enum class ViewSize { COMPACT, NORMAL, COMFORTABLE, LARGE }

/** Reduce the transcript's glyph size while keeping the compact line spacing. */
@Serializable
enum class ViewCompactTextSize(val scale: Float) {
    SMALL(0.94f),
    EXTRA_SMALL(0.88f),
}

/** FULL: all below the ghost band; MID: its upper 66 %; BOTTOM: the lower half of the display. */
enum class ViewPosition { FULL, MID, BOTTOM }

@Serializable
sealed interface HudNode

/** Outlined container; the HUD keeps fills minimal to avoid ghosting at low brightness. */
@Serializable
@SerialName("panel")
data class Panel(
    val children: List<HudNode>,
    val outlined: Boolean = true,
    /** A voice presentation owns the foreground conversation, without an active menu or input. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val talkVisual: Boolean = false,
    /** A chat reply is being read aloud. Its face takes precedence over the transient WAKE strip. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val readingVisual: Boolean = false,
) : HudNode

@Serializable
@SerialName("text")
data class TextBlock(
    val text: String,
    val emphasis: Emphasis = Emphasis.NORMAL,
) : HudNode

/**
 * Top-bar style status line. Tones are semantic: on the phone they map to the JSOS colour rules,
 * on the glasses (one green, no hue) the renderer expresses them with luminance, line style,
 * glyphs and labels - never with colour alone.
 */
@Serializable
@SerialName("status")
data class StatusStrip(
    val items: List<StatusItem>,
) : HudNode

@Serializable
data class StatusItem(
    val label: String,
    val tone: Tone = Tone.NEUTRAL,
)

/** Top strip of the conversation view: a one-word pulse plus the meta line ("[OK] | MAIN | 21:11"). */
@Serializable
@SerialName("strip")
data class TopStrip(
    val pulse: Pulse,
    val meta: String,
) : HudNode

/**
 * The strip's state word (2.x pulse modes): LOAD while older history loads, WAKE after the glasses
 * woke for content, HEAR once dictation hears words (LISTEN before).
 */
enum class Pulse { READY, THINK, LIVE, LISTEN, DONE, ERROR, LOAD, WAKE, HEAR }

/**
 * One conversation entry. [tier] picks the luminance ladder on the glasses: older entries on a
 * 24 % rail at 48 %, the wearer's own at 72 %, the streaming reply outlined at 100 % with a caret.
 * (Named `tier`, not `kind`: `kind` is the JSON class discriminator.)
 */
@Serializable
@SerialName("message")
data class Message(
    val label: String,
    val text: String,
    val tier: MessageKind = MessageKind.OLDER,
    /** The wearer's own message: drawn on the right, as in 2.x. */
    val own: Boolean = false,
    /** Small previews of the photos sent with it (base64 JPEG, 2.x `PhotoThumbnailRow`). */
    val thumbnails: List<String> = emptyList(),
) : HudNode

enum class MessageKind { OLDER, RECENT, STREAMING }

/**
 * The menu row at the bottom of the glasses: up to four boxes, [selected] carries the focus frame.
 * [MenuItem.icon] names a glyph of the shared icon set (`mic`, `camera`, `list`, ...); a surface
 * that does not know the name shows the label alone.
 */
@Serializable
@SerialName("menu")
data class MenuBar(
    val items: List<MenuItem>,
    val selected: Int = -1,
    /**
     * How [items] split into pages (2.x: three boxes, then four); the glasses show the page with
     * [selected] and can move over both on their own. Empty: one page.
     */
    val pages: List<Int> = emptyList(),
    /** The floating app launcher shares its item order with Home. On Home no app is selected. */
    val launcher: Boolean = false,
) : HudNode {
    /** The page on screen: its items and the selection within it (-1 for none). */
    fun page(): Pair<List<MenuItem>, Int> {
        var start = 0
        for (size in pages) {
            if (selected <
                start + size
            ) {
                return items.subList(start, (start + size).coerceAtMost(items.size)) to selected - start
            }
            start += size
        }
        return items to selected
    }
}

@Serializable
data class MenuItem(
    val label: String,
    val icon: String = "",
    /** Optional stable action understood by a surface, independently of the displayed label. */
    val actionId: String = "",
) {
    companion object {
        const val ACTION_EXIT = "exit"
        const val ACTION_PHOTO_ANALYSIS = "photo-analysis"
    }
}

/**
 * Input waiting for the wearer's word, as 2.x's input row: [photos] taken and not yet sent, and
 * [text] dictated for the next message (or, while [listening], what is heard so far). The row's
 * items are the photos, then SEND, then CLEAR while there is dictated text ([lastIndex]).
 */
@Serializable
@SerialName("staged")
data class StagedInput(
    val photos: Int,
    val text: String = "",
    /** Small JPEG previews, base64, one per photo (2.x: green-filtered thumbnails); may be empty. */
    val thumbnails: List<String> = emptyList(),
    /** The wearer's focus in this row: a photo index, [photos] for SEND, [photos] + 1 for CLEAR, -1 for none. */
    val selected: Int = -1,
    /** True while the phone listens; [text] is then what it heard so far (2.x HEAR). */
    val listening: Boolean = false,
) : HudNode {
    /** While dictating, photos can still be removed, but a partial transcript cannot be sent. */
    val canClear: Boolean get() = !listening && text.isNotBlank()
    val canSend: Boolean get() = !listening && (photos > 0 || canClear)

    val lastIndex: Int get() = when {
        canClear -> photos + 1
        canSend -> photos
        else -> photos - 1
    }

    /** Enter the row on SEND, otherwise on the last waiting photo; -1 skips an empty row. */
    val entryIndex: Int get() = minOf(photos, lastIndex)
}

/**
 * A titled list to pick from (sessions, models, ...): rows, the selected one framed, a gesture
 * hint. As a card (an approval, an agent's question) it carries [lines] above the rows - what is
 * asked - and is an [alert]: the glasses light up for it even when they do not wake for new content.
 */
@Serializable
@SerialName("list")
data class ListPanel(
    val title: String,
    val rows: List<ListRow>,
    val hint: String = "",
    val lines: List<String> = emptyList(),
    val alert: Boolean = false,
    /** A gateway question with a readable focused answer. Older HUDs render its ordinary rows. */
    val question: Boolean = false,
    val settings: Boolean = false,
    val handoff: Boolean = false,
) : HudNode {
    /**
     * The rows on screen: [HudDocumentLimits.LIST_VISIBLE_ROWS] around the selected one, as 2.x's
     * overlays scroll. Core sends the whole list, so the glasses can move in it on their own.
     */
    fun visibleRows(): List<ListRow> {
        val visible = if (lines.isEmpty()) HudDocumentLimits.LIST_VISIBLE_ROWS else HudDocumentLimits.CARD_VISIBLE_ROWS
        val selected = rows.indexOfFirst { it.selected }.coerceAtLeast(0)
        val start = (selected - visible / 2).coerceIn(0, (rows.size - visible).coerceAtLeast(0))
        return rows.drop(start).take(visible)
    }
}

@Serializable
data class ListRow(
    val primary: String,
    val secondary: String = "",
    val selected: Boolean = false,
    val muted: Boolean = false,
    /** One-character mark before the label, as in 2.x: `*` current or on, `!` unread, `+` new. */
    val mark: String = "",
    /** Optional local action, independent of the row's translated label and its position. */
    val actionId: String = "",
    val icon: String = "",
    val valueLabel: String = "",
    val opensSubmenu: Boolean = false,
) {
    companion object {
        const val ACTION_CHAT_PIN = "chat_pin"
    }
}

enum class Emphasis { NORMAL, STRONG, MUTED }

/** Semantic tone of a status item; see [StatusStrip] for how surfaces are allowed to render it. */
enum class Tone { NEUTRAL, OK, WARN, ERROR, LIVE }

object HudDocumentLimits {
    const val MAX_NODES = 256
    const val MAX_DEPTH = 32
    const val MAX_TEXT_CHARS = 4_096
    const val MAX_ENCODED_BYTES = 64 * 1024

    /**
     * Menu boxes and list rows one document carries: the whole menu (both pages) and a list up to
     * this long, so the glasses can move in them before Core answers; Core sends a longer list as
     * a window around the selection. [LIST_VISIBLE_ROWS] are on screen at once. Thirteen boxes: an
     * extension's view (2.x's CODEX terminal) has eleven, JSOS and EXIT.
     */
    const val MAX_MENU_ITEMS = 13
    const val MAX_LAUNCHER_ITEMS = 32
    const val MAX_LIST_ROWS = 32
    const val LIST_VISIBLE_ROWS = 7

    /** Lines a card carries above its rows, together at most [MAX_TEXT_CHARS]. */
    const val MAX_CARD_LINES = 8

    /** Rows on screen under a card's lines: 2.x shows up to four answers and OTHER. */
    const val CARD_VISIBLE_ROWS = 5

    /** Photos the input row carries (2.x `MAX_PHOTOS`) and the size a preview may have. */
    const val MAX_STAGED_PHOTOS = 4
    const val MAX_THUMBNAIL_CHARS = 12 * 1024
}

sealed interface HudValidation {
    data object Valid : HudValidation

    data class Invalid(
        val reason: String,
    ) : HudValidation
}

fun HudDocument.validate(): HudValidation {
    view.navigation?.let {
        if (it.instruction.isBlank() || it.instruction.length > 120 || it.maneuver.length > 12 ||
            it.distance.length > 20 || it.nextManeuver.length > 12 || it.primaryInstruction.orEmpty().length > 120) {
            return HudValidation.Invalid("invalid navigation hint")
        }
    }
    if (view.microphoneTurn < 0) return HudValidation.Invalid("invalid HUD microphone turn")
    if (view.speakerTurn < 0 || (view.speakerTurn > 0 &&
        (view.microphoneTurn > 0 || view.companion != HudCompanionPhase.SPEAKING))) {
        return HudValidation.Invalid("invalid HUD speaker turn")
    }
    view.measurement?.let {
        if (it.label.isBlank() || it.label.length > 32 || it.value.length > 32 || it.detail.length > 96 ||
            (it.observedAtMs != null && it.observedAtMs <= 0)) return HudValidation.Invalid("invalid HUD measurement")
    }
    view.weather?.let {
        if (it.temperatureC !in -100..100 || it.weatherCode !in 0..99) return HudValidation.Invalid("invalid weather")
    }
    var nodes = 0

    fun walk(
        node: HudNode,
        depth: Int,
    ): HudValidation? {
        nodes++
        if (nodes >
            HudDocumentLimits.MAX_NODES
        ) {
            return HudValidation.Invalid("more than ${HudDocumentLimits.MAX_NODES} nodes")
        }
        if (depth >
            HudDocumentLimits.MAX_DEPTH
        ) {
            return HudValidation.Invalid("deeper than ${HudDocumentLimits.MAX_DEPTH}")
        }
        return when (node) {
            is Panel -> node.children.firstNotNullOfOrNull { walk(it, depth + 1) }
            is TextBlock ->
                if (node.text.length > HudDocumentLimits.MAX_TEXT_CHARS) {
                    HudValidation.Invalid("text longer than ${HudDocumentLimits.MAX_TEXT_CHARS} chars")
                } else {
                    null
                }
            is StatusStrip, is TopStrip -> null
            is MenuBar -> {
                val limit = if (node.launcher) HudDocumentLimits.MAX_LAUNCHER_ITEMS else {
                    val metrics = if (node.items.any { it.icon == "metrics" }) 1 else 0
                    val analysis = if (node.items.any { it.actionId == MenuItem.ACTION_PHOTO_ANALYSIS }) 1 else 0
                    HudDocumentLimits.MAX_MENU_ITEMS + metrics + analysis
                }
                when {
                    node.pages.isNotEmpty() && (node.pages.sum() != node.items.size || node.pages.any { it < 1 }) ->
                        HudValidation.Invalid("menu pages do not add up to its items")
                    node.launcher && node.selected !in -1 until node.items.size ->
                        HudValidation.Invalid("launcher selection outside its items")
                    node.items.size > limit -> HudValidation.Invalid("more than $limit menu items")
                    else -> null
                }
            }
            is StagedInput ->
                when {
                    node.text.length > HudDocumentLimits.MAX_TEXT_CHARS ->
                        HudValidation.Invalid("staged text longer than ${HudDocumentLimits.MAX_TEXT_CHARS} chars")
                    node.thumbnails.size > HudDocumentLimits.MAX_STAGED_PHOTOS ->
                        HudValidation.Invalid("more than ${HudDocumentLimits.MAX_STAGED_PHOTOS} photo previews")
                    node.thumbnails.any { it.length > HudDocumentLimits.MAX_THUMBNAIL_CHARS } ->
                        HudValidation.Invalid("photo preview over ${HudDocumentLimits.MAX_THUMBNAIL_CHARS} chars")
                    else -> null
                }
            is ListPanel ->
                when {
                    node.rows.size > HudDocumentLimits.MAX_LIST_ROWS ->
                        HudValidation.Invalid("more than ${HudDocumentLimits.MAX_LIST_ROWS} list rows")
                    node.lines.size > HudDocumentLimits.MAX_CARD_LINES ->
                        HudValidation.Invalid("more than ${HudDocumentLimits.MAX_CARD_LINES} card lines")
                    node.lines.sumOf { it.length } > HudDocumentLimits.MAX_TEXT_CHARS ->
                        HudValidation.Invalid("card lines longer than ${HudDocumentLimits.MAX_TEXT_CHARS} chars")
                    else -> null
                }
            is Message ->
                when {
                    node.text.length > HudDocumentLimits.MAX_TEXT_CHARS ->
                        HudValidation.Invalid("message longer than ${HudDocumentLimits.MAX_TEXT_CHARS} chars")
                    node.thumbnails.size > HudDocumentLimits.MAX_STAGED_PHOTOS ->
                        HudValidation.Invalid("more than ${HudDocumentLimits.MAX_STAGED_PHOTOS} photos on a message")
                    node.thumbnails.any { it.length > HudDocumentLimits.MAX_THUMBNAIL_CHARS } ->
                        HudValidation.Invalid("photo preview over ${HudDocumentLimits.MAX_THUMBNAIL_CHARS} chars")
                    else -> null
                }
        }
    }

    walk(root, depth = 1)?.let { return it }
    val bytes = HudDocumentJson.encode(this).toByteArray(Charsets.UTF_8).size
    if (bytes > HudDocumentLimits.MAX_ENCODED_BYTES) {
        return HudValidation.Invalid("encoded size $bytes exceeds ${HudDocumentLimits.MAX_ENCODED_BYTES} bytes")
    }
    return HudValidation.Valid
}

/** The card up on this document that asks the wearer something (an approval, a question), if any. */
val HudDocument.card: ListPanel?
    get() =
        (root as? Panel)
            ?.children
            ?.filterIsInstance<ListPanel>()
            ?.singleOrNull()
            ?.takeIf { it.alert }

/** A transfer selection, scoped to the visible window like a prompt but without alert behavior. */
val HudDocument.handoffPanel: ListPanel?
    get() = (root as? Panel)?.children?.filterIsInstance<ListPanel>()?.singleOrNull()
        ?.takeIf { it.handoff && !it.alert }

object HudDocumentJson {
    val codec: Json =
        Json {
            classDiscriminator = "kind"
            ignoreUnknownKeys = true
            encodeDefaults = false
        }

    fun encode(document: HudDocument): String = codec.encodeToString(HudDocument.serializer(), document)

    fun decode(text: String): HudDocument = codec.decodeFromString(HudDocument.serializer(), text)
}
