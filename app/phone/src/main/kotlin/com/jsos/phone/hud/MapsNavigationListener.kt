package com.jsos.phone.hud

import android.app.AlarmManager
import android.app.Notification
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Process
import androidx.core.content.ContextCompat
import com.jsos.core.protocol.HudAppNoticeBody
import com.jsos.phone.data.HudNotificationStore
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.jsos.core.hud.document.HudNavigation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged

/** Route presence is independent of whether Maps currently provides a usable maneuver. */
data class MapsRoute(val active: Boolean = false, val step: HudNavigation? = null)

/** Live Google Maps guidance, in process memory for the duration of a current navigation notification. */
class MapsNavigationListener : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private val alarms by lazy { getSystemService(AlarmManager::class.java) }
    private var currentKey: String? = null
    private var lastStatus: String? = null
    private val noticeSettings by lazy { HudNotificationStore(this) }
    private val relay = HudNotificationRelay { event -> noticeEvents.tryEmit(event) }
    private var connectedAtElapsed = 0L
    private var stopObserving: (() -> Unit)? = null
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (boundListener === this@MapsNavigationListener && intent.action == Intent.ACTION_SCREEN_OFF) relay.reset()
        }
    }


    /** Diagnostics contain only fixed classifications and are emitted on state changes. */
    private fun report(status: String) {
        if (lastStatus != status) Log.i("JsosMaps", status)
        lastStatus = status
    }

    private val expiry = AlarmManager.OnAlarmListener {
        val step = mutableGuidance.value
        if (step != null && SystemClock.elapsedRealtime() >= step.expiresAt) verifyActive()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        boundListener?.stopNotices()
        boundListener = this
        connectedAtElapsed = SystemClock.elapsedRealtime()
        stopObserving = noticeSettings.observe { if (boundListener === this) relay.reset() }
        ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        verifyActive()
    }

    /** Android, not a local replay or post age alone, decides whether the route still exists. */
    private fun verifyActive(removedKey: String? = null) {
        if (boundListener !== this) return
        val active = try {
            activeNotifications
        } catch (_: SecurityException) {
            clearGuidance("listener_unavailable")
            return
        }
        // Check the package before accessing notification content or its extras.
        if (active == null) {
            clearGuidance("listener_unavailable")
            return
        }
        val maps = active.filter { it.packageName == MAPS && it.key != removedKey }
        val route = maps.asSequence().filter { it.notification.isNavigationNotice() }.maxByOrNull { it.postTime }
        if (route != null) updateGuidance(route)
        else clearGuidance(if (maps.isEmpty()) "no_active_maps" else "maps_filtered")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = posted(sbn) { currentRanking }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) = posted(sbn) { rankingMap }

    private fun posted(sbn: StatusBarNotification, ranking: () -> RankingMap?) {
        if (boundListener !== this) return
        val now = System.currentTimeMillis()
        if (sbn.packageName == MAPS) {
            if (sbn.notification.isNavigationNotice()) {
                if (now - sbn.postTime in 0 until MAX_AGE_MS) updateGuidance(sbn) else verifyActive()
                return
            }
            if (sbn.key == currentKey || currentKey == null) clearGuidance("maps_filtered")
        }
        // The lifetime of the listener is monotonic even if the device's wall clock is adjusted.
        val connectedAt = now - (SystemClock.elapsedRealtime() - connectedAtElapsed)
        if (sbn.packageName == packageName || sbn.user != Process.myUserHandle() ||
            !HudNotificationRelay.fresh(sbn.postTime, connectedAt, now)) return
        val settings = noticeSettings.read()
        if (!settings.enabled) return
        HudNotificationStore.observeSender(sbn.packageName)
        if (!settings.includes(sbn.packageName)) return
        val locked = getSystemService(KeyguardManager::class.java)?.isDeviceLocked != false
        relay.post(sbn, settings, packageName, connectedAt, now, locked, { NoticeRank.from(ranking(), sbn.key) }, noticeSettings::label)
    }

    override fun onNotificationRankingUpdate(rankingMap: RankingMap) {
        if (boundListener === this) {
            val locked = getSystemService(KeyguardManager::class.java)?.isDeviceLocked != false
            relay.rankingChanged(locked) { key -> NoticeRank.from(rankingMap, key) }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (boundListener !== this) return
        if (sbn.packageName == MAPS && sbn.key == currentKey) verifyActive(removedKey = sbn.key)
        relay.remove(sbn.key)
    }

    override fun onListenerDisconnected() {
        detach()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        detach()
        super.onDestroy()
    }

    private fun stopNotices() {
        val unsubscribe = stopObserving ?: return
        stopObserving = null
        unsubscribe()
        unregisterReceiver(screenOff)
        relay.reset()
    }

    private fun detach() {
        stopNotices()
        if (boundListener === this) {
            boundListener = null
            clearGuidance("listener_disconnected")
        } else alarms.cancel(expiry)
    }

    private fun updateGuidance(sbn: StatusBarNotification) {
        alarms.cancel(expiry)
        val extras = sbn.notification.extras
        val step = mapsStep(
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            extras.getCharSequence("android.shortCriticalText")?.toString(),
        )
        currentKey = sbn.key
        report(if (step == null) "active_without_step" else "active_step")
        val timed = TimedStep(step, SystemClock.elapsedRealtime() + MAX_AGE_MS)
        mutableGuidance.value = timed
        // ELAPSED_REALTIME includes deep sleep. This process-bound listener never wakes the phone.
        if (step != null) alarms.setExact(AlarmManager.ELAPSED_REALTIME, timed.expiresAt, "jsos-navigation", expiry, main)
    }

    private fun clearGuidance(reason: String) {
        alarms.cancel(expiry)
        report(reason)
        currentKey = null
        mutableGuidance.value = null
    }

    companion object {
        private val noticeEvents = MutableSharedFlow<HudAppNoticeBody>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val hudNotices = noticeEvents.asSharedFlow()

        internal const val MAPS = "com.google.android.apps.maps"
        internal const val MAX_AGE_MS = 3 * 60_000L
        private data class TimedStep(val step: HudNavigation?, val expiresAt: Long)
        private val mutableGuidance = MutableStateFlow<TimedStep?>(null)

        private var boundListener: MapsNavigationListener? = null // owned only on the main looper

        fun whileConnected(connected: Flow<Boolean>): Flow<HudNavigation?> =
            routesWhileConnected(connected).map { it.step }.distinctUntilChanged()

        @OptIn(ExperimentalCoroutinesApi::class)
        internal fun routesWhileConnected(connected: Flow<Boolean>): Flow<MapsRoute> =
            connected.distinctUntilChanged().flatMapLatest { ready ->
                if (!ready) flowOf(MapsRoute()) else flow {
                    withContext(Dispatchers.Main.immediate) { boundListener?.verifyActive() }
                    emitAll(mutableGuidance.map { timed ->
                        MapsRoute(active = timed != null, step = timed?.takeIf {
                            SystemClock.elapsedRealtime() < it.expiresAt
                        }?.step)
                    })
                }
            }.distinctUntilChanged()
    }
}

private fun Notification.isNavigationNotice(): Boolean =
    flags and Notification.FLAG_ONGOING_EVENT != 0 && flags and Notification.FLAG_GROUP_SUMMARY == 0 &&
        (category == Notification.CATEGORY_NAVIGATION || channelId == "navigation" || channelId == "navigation_new")

private const val AMOUNT = """\d+(?:[.,]\d+)?"""
private const val UNITS = """(?:kilomet(?:er[ns]?|res?)|met(?:er[ns]?|res?)|miles?|meilen?|feet|foot|yards?|km|mi|ft|yd|m)"""
private const val DISTANCE = """($AMOUNT)\s*($UNITS)"""
private val distanceOnly = Regex("""(?i)^$DISTANCE$""")
private val stepDistance = Regex("""(?i)(?:^\s*(?:in\s+)?|\bin\s+)$DISTANCE(?![\p{L}\d]|\s*/|\s+(?:per|pro)\b)""")
private val journeyDistance = Regex(
    """(?i)\b(?:reststrecke|restentfernung|gesamtstrecke|verbleibend|bis (?:zum (?:reise)?ziel|zur ankunft)|""" +
        """(?:ziel|ankunft|destination|arrival) in|(?:to|until) (?:your |the )?(?:destination|arrival)|remaining|in total)\b""",
)

private fun MatchResult.shortDistance(): String {
    val unit = groupValues[2].lowercase()
    val symbol = when {
        unit == "km" || unit.startsWith("kilo") -> "km"
        unit == "ft" || unit == "feet" || unit == "foot" -> "ft"
        unit == "yd" || unit.startsWith("yard") -> "yd"
        unit.startsWith("mi") || unit.startsWith("meil") -> "mi"
        else -> "m"
    }
    return "${groupValues[1]} $symbol"
}

// A route summary and a maneuver are often two separate pieces of the same notification.
private fun maneuverDistance(clause: String): String? =
    clause.split('·', '•', ';', '|').firstNotNullOfOrNull { part ->
        if (journeyDistance.containsMatchIn(part) || tripTime.matches(part.trim())) null
        else stepDistance.find(part.trim())?.shortDistance()
    }

private const val IMPERATIVE_TURN = """(?:biegen sie|biege)\s+(?:in\s+$DISTANCE\s+)?(?:leicht\s+|scharf\s+)?(?:nach\s+)?"""
private val nextStep = Regex("""(?i)\b(?:danach|dann|anschließend|anschliessend|then|after that)\b""")
private val tripTime = Regex("""(?i)^\d+\s*(?::\d\d|(?:h|hr|std|min)\b).*""")
private val noStep = Regex(
    """(?i)(?:\brerouting\b|\brecalculating\b|route wird (?:neu )?berechnet|gps.signal (?:lost|verloren)|""" +
        """ziel erreicht|navigation beendet|navigation ended|you have arrived|you.ve arrived|searching for gps|gps.signal wird gesucht)""",
)
private val maneuvers = mapOf(
    "left" to Regex("""(?i)\b(?:links (?:abbiegen|halten|auf|in die|in den)|${IMPERATIVE_TURN}links\s+ab|turn (?:slightly |sharp )?left|keep left|bear left)\b"""),
    "right" to Regex("""(?i)\b(?:rechts (?:abbiegen|halten|auf|in die|in den)|${IMPERATIVE_TURN}rechts\s+ab|turn (?:slightly |sharp )?right|keep right|bear right)\b"""),
    "straight" to Regex("""(?i)\b(?:geradeaus (?:weiter|fahren|gehen)|weiter geradeaus|continue straight|go straight)\b"""),
    "uturn" to Regex("""(?i)\b(?:bitte wenden|hier wenden|make a u[- ]turn)\b"""),
)
private fun maneuverOf(clause: String): String {
    val matches = maneuvers.filterValues { it.containsMatchIn(clause) }
    if (matches.size == 1) return matches.keys.single()
    val bare = stepDistance.replaceFirst(clause, "").trim(' ', '·', ',', '.', ':', '-').lowercase()
    return when (bare) {
        "links", "left" -> "left"
        "rechts", "right" -> "right"
        "geradeaus", "straight" -> "straight"
        "wenden", "u-turn" -> "uturn"
        else -> ""
    }
}
private val whitespace = Regex("""[\s\u00a0\u202f]+""")

/** Maps owns its text format. Preserve its wording; only a published, unambiguous turn gets an arrow. */
internal fun mapsStep(title: String?, text: String?, bigText: String?, shortText: String? = null): HudNavigation? {
    val lines = listOfNotNull(title, text, bigText).flatMap { it.lineSequence().take(3).toList() }
        .map { it.trim().replace(whitespace, " ") }.filter { it.isNotEmpty() }.distinct()
    if (lines.any(noStep::containsMatchIn)) return null
    val instructions = lines.filterNot {
        it.equals("Google Maps", true) || it.equals("Navigation", true) ||
            it.equals("Navigation läuft", true) || it.equals("Navigation is running", true) || tripTime.matches(it)
    }
    val first = instructions.firstOrNull() ?: return null
    val next = instructions.getOrNull(1)
    val compact = when {
        next == null -> first
        next.startsWith(first, ignoreCase = true) -> next
        first.contains(next, ignoreCase = true) -> first
        distanceOnly.matches(next) -> "$next · $first"
        else -> "$first · $next"
    }
    val detail = includeExpandedInstruction(compact, bigText)
    val distanceChip = shortText?.trim()?.replace(whitespace, " ")?.let(distanceOnly::matchEntire)
    val distance = distanceChip?.value
    val words = if (distance != null && !detail.contains(distance, ignoreCase = true)) "$distance · $detail" else detail
    val clauses = nextStep.split(words, limit = 3)
    val firstClause = clauses.first()
    val primary = maneuverOf(firstClause)
    val compactDistance = if (detail != compact && !journeyDistance.containsMatchIn(compact)) {
        compact.split('·').firstNotNullOfOrNull { distanceOnly.matchEntire(it.trim())?.shortDistance() }
    } else null
    val publishedDistance = (distanceChip?.shortDistance() ?: maneuverDistance(firstClause) ?: compactDistance)
        ?.takeIf { it.length <= 20 }.orEmpty()
    val following = if (primary.isEmpty()) "" else clauses.getOrNull(1)?.let(::maneuverOf).orEmpty()
    val primaryInstruction = if (following.isNotEmpty() && publishedDistance.isEmpty()) {
        firstClause.take(100).trimEnd(' ', '·', '•', ',', '.', ':', ';', '-', '–', '—')
    } else null
    return HudNavigation(words.take(100), primary, publishedDistance, following, primaryInstruction = primaryInstruction)
}

/** Expanded Maps text can supply the turn when its compact counterpart only names the road. */
private fun includeExpandedInstruction(compact: String, bigText: String?): String {
    if (bigText == null || nextStep.containsMatchIn(compact)) return compact
    val expanded = bigText.lineSequence().take(3).joinToString(" ").replace(whitespace, " ").trim()
    val connector = nextStep.find(expanded)
    val lead = connector?.let { expanded.substring(0, it.range.first) } ?: expanded
    val current = maneuverOf(compact)
    val expandedTurn = maneuverOf(lead)
    if (expandedTurn.isNotEmpty() && !journeyDistance.containsMatchIn(lead)) {
        // Keep ambiguous compact directions ambiguous. A street or heading alone makes no turn claim.
        if (current.isEmpty() && maneuvers.values.none { it.containsMatchIn(compact) } &&
            compact.split('·').none { maneuverOf(it).let { turn -> turn.isNotEmpty() && turn != expandedTurn } }
        ) return expanded
        if (expandedTurn == current && maneuverDistance(compact) == null && maneuverDistance(lead) != null) return expanded
    }
    if (connector == null || current.isEmpty() || (lead.isNotBlank() && expandedTurn != current)) return compact
    return "$compact · ${expanded.substring(connector.range.first)}"
}
