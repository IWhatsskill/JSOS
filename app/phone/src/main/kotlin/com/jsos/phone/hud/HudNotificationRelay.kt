package com.jsos.phone.hud

import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import android.os.Process
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import com.jsos.core.protocol.HudAppNoticeBody
import com.jsos.core.protocol.HudAppNoticePacket
import com.jsos.core.protocol.ProtocolJson
import com.jsos.phone.data.HudNotificationSettings
import com.jsos.phone.data.HudNotificationStore
import com.jsos.transport.rokid.GlassesLinkManager
import com.jsos.transport.rokid.HudLinkState
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** A short-lived event for one HUD. Only ids and a digest survive the callback for duplicate suppression. */
internal class HudNotificationRelay(private val publish: (HudAppNoticeBody) -> Unit) {
    private data class Seen(val id: String, val signature: ByteArray, val hasDetails: Boolean)

    private val seen = LinkedHashMap<String, Seen>()
    private var latest: String? = null

    fun post(
        sbn: StatusBarNotification, settings: HudNotificationSettings, ownPackage: String,
        connectedAtMs: Long, now: Long, locked: Boolean, ranking: () -> NoticeRank?,
        label: (String) -> String,
    ) {
        // Never touch extras or resolve app labels before the local package allowlist.
        if (sbn.packageName == ownPackage || !settings.includes(sbn.packageName) ||
            sbn.user != Process.myUserHandle() || !fresh(sbn.postTime, connectedAtMs, now)) return
        val n = sbn.notification
        if (n.flags and EXCLUDED_FLAGS != 0 || n.category in EXCLUDED_CATEGORIES) {
            remove(sbn.key)
            return
        }
        val rank = ranking()
        if (rank == null || !rank.alerting || (locked && (n.visibility == Notification.VISIBILITY_SECRET || rank.hiddenOnLock))) {
            remove(sbn.key)
            return
        }
        val prior = seen[sbn.key]
        if (prior != null && n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0) return
        val app = clipped(label(sbn.packageName), 36).ifBlank { "App" }
        val title = if (locked) "" else notificationLine(n, Notification.EXTRA_TITLE, 72)
        val text = if (locked || !settings.preview) "" else notificationLine(n, Notification.EXTRA_TEXT, 120)
        val cardTitle = title.ifBlank { "Neue Mitteilung" }
        val signature = MessageDigest.getInstance("SHA-256").digest("$app\u0000$cardTitle\u0000$text".toByteArray(Charsets.UTF_8))
        if (prior != null && prior.signature.contentEquals(signature)) return
        val id = prior?.id ?: UUID.randomUUID().toString()
        seen.remove(sbn.key)
        seen[sbn.key] = Seen(id, signature, title.isNotEmpty() || text.isNotEmpty())
        if (seen.size > 128) seen.remove(seen.keys.first())
        latest = sbn.key
        publish(HudAppNoticeBody(id = id, app = app, title = cardTitle, text = text, postedAtMs = sbn.postTime))
    }

    fun remove(key: String) {
        val notice = seen.remove(key) ?: return
        if (latest == key) latest = null
        publish(HudAppNoticeBody(id = notice.id, app = "", title = "", removed = true))
    }

    fun rankingChanged(locked: Boolean, lookup: (String) -> NoticeRank?) {
        val key = latest ?: return
        val rank = lookup(key)
        if (rank == null || !rank.alerting || (locked && (rank.hiddenOnLock || seen[key]?.hasDetails == true))) remove(key)
    }

    fun reset() {
        latest = null
        seen.clear()
        // The HUD may still show an earlier card if a later send was lost.
        publish(HudAppNoticeBody.clearAll())
    }

    companion object {
        internal fun fresh(posted: Long, connected: Long, now: Long) =
            posted >= connected && now - posted in 0L..15_000L
        private const val EXCLUDED_FLAGS = Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT or
            Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_LOCAL_ONLY
        private val EXCLUDED_CATEGORIES = setOf(Notification.CATEGORY_NAVIGATION, Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_SERVICE)
    }
}

internal data class NoticeRank(val alerting: Boolean, val hiddenOnLock: Boolean) {
    companion object {
        internal fun mayInterrupt(
            importance: Int, suspended: Boolean, allowedByFocus: Boolean, ambient: Boolean, suppressed: Int,
            channelImportance: Int?, channelAudible: Boolean,
        ): Boolean = !suspended && allowedByFocus && !ambient && importance >= NotificationManager.IMPORTANCE_DEFAULT &&
            suppressed and NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK == 0 &&
            (channelImportance == null || channelImportance >= NotificationManager.IMPORTANCE_DEFAULT) && channelAudible

        // Before Android 12 the per-notification lockscreen override is unavailable. Only a
        // channel explicitly made public may then even disclose the app name while locked.
        internal fun hiddenOnLock(rankVisibility: Int?, channelVisibility: Int?): Boolean =
            if (rankVisibility == null) channelVisibility != Notification.VISIBILITY_PUBLIC
            else rankVisibility == Notification.VISIBILITY_SECRET || channelVisibility == Notification.VISIBILITY_SECRET

        fun from(map: RankingMap?, key: String): NoticeRank? {
            val r = Ranking()
            if (map?.getRanking(key, r) != true) return null
            val c = r.channel
            return NoticeRank(
                mayInterrupt(r.importance, r.isSuspended, r.matchesInterruptionFilter(), r.isAmbient,
                    r.suppressedVisualEffects, c?.importance, c == null || c.sound != null || c.shouldVibrate()),
                hiddenOnLock(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) r.lockscreenVisibilityOverride else null,
                    c?.lockscreenVisibility,
                ),
            )
        }
    }
}

private fun notificationLine(note: Notification, key: String, limit: Int): String =
    try {
        clipped(note.extras.getCharSequence(key), limit)
    } catch (_: RuntimeException) {
        // Selected apps can supply malformed parcels. Never fall back to dumping notification extras.
        ""
    }

/** Plain single-line text for a round monochrome HUD, without layout controls or split surrogates. */
private fun clipped(input: CharSequence?, limit: Int): String {
    if (input == null) return ""
    val out = StringBuilder(limit)
    var pos = 0
    var spacing = false
    while (pos < minOf(input.length, 512) && out.length < limit) {
        val cp = Character.codePointAt(input, pos)
        pos += Character.charCount(cp)
        if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
            spacing = out.isNotEmpty()
        } else if (!Character.isISOControl(cp) && Character.getType(cp) != Character.FORMAT.toInt() &&
            cp !in 0xD800..0xDFFF) {
            if (out.length + (if (spacing) 1 else 0) + Character.charCount(cp) > limit) break
            if (spacing) out.append(' ')
            out.appendCodePoint(cp)
            spacing = false
        }
    }
    return out.toString()
}

/** Subscribe only for this ready peer, and re-check the user's selection before sending an event. */
internal fun GlassesLinkManager.forwardAppNotices(
    scope: CoroutineScope,
    store: HudNotificationStore,
    quiet: () -> Boolean = { false },
) {
    scope.launch {
        state.collectLatest { link ->
            val ready = link as? HudLinkState.Ready ?: return@collectLatest
            if (!ready.appNotices || ready.peerSession.isBlank()) return@collectLatest
            val owner = localSession
            MapsNavigationListener.hudNotices.collect { notice ->
                if (state.value !== ready || localSession != owner || !notice.isValid()) return@collect
                if (!notice.removed && (quiet() || !store.enabled || notice.remainingMs(System.currentTimeMillis()) <= 0)) return@collect
                val packet = HudAppNoticePacket(owner, ready.peerSession, notice)
                send(HudAppNoticePacket.TYPE, ProtocolJson.codec.encodeToJsonElement(HudAppNoticePacket.serializer(), packet))
            }
        }
    }
}
