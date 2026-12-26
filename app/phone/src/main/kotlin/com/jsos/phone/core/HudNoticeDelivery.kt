package com.jsos.phone.core

import android.app.KeyguardManager
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.protocol.HudAppNoticeBody
import com.jsos.core.protocol.HudAppNoticePacket
import com.jsos.core.protocol.ProtocolJson
import com.jsos.extension.phone.ExtensionHudApp
import com.jsos.phone.data.HudNotificationStore
import com.jsos.phone.hud.HudProjection
import com.jsos.transport.rokid.GlassesLinkManager
import com.jsos.transport.rokid.HudLinkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/** An app notice, its short lifetime and the action attached to that exact visible card. */
internal class HudNoticeDelivery(
    private val context: Context,
    private val client: OpenClawClient,
    private val noticeStore: HudNotificationStore,
    private val linkScope: CoroutineScope,
    private val managerForNotice: () -> GlassesLinkManager,
    private val surface: () -> HudProjection?,
    private val apps: () -> List<ExtensionHudApp>,
    private val dark: () -> Boolean,
    private val isQuiet: () -> Boolean,
    private val observedDark: () -> Pair<String, Boolean>?,
    private val noticeTitle: () -> String,
) {
    data class PendingGlassesNotice(
        val id: String,
        val appId: String,
        val manager: GlassesLinkManager,
        val ready: HudLinkState.Ready,
        val coreSession: String,
        val chatWindow: Long,
        val selection: String,
        val expiresAt: Long,
        val containsPreview: Boolean,
        val prepare: () -> Boolean,
    )

    // Owned by linkScope on the main thread. The private destination never leaves Core.
    var glassesNotice: PendingGlassesNotice? = null
        private set
    private var glassesNoticeExpiry: Job? = null
    val replacedNotices = ReplacedNotices<PendingGlassesNotice>()

    fun publishGlassesAppNotice(
        appId: String,
        title: String,
        preview: String,
        prepare: () -> Boolean,
    ): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper() || dark() || isQuiet()) return false
        val preferences = noticeStore.read()
        if (!preferences.enabled) return false
        val app = apps().singleOrNull { it.id == appId } ?: return false
        val manager = managerForNotice()
        val ready = manager.state.value as? HudLinkState.Ready ?: return false
        if (!ready.appNotices || observedDark() == (ready.peerSession to true)) return false
        val sourceWindow = surface()?.noticeWindow(ready.peerSession) ?: return false
        val coreSession = manager.localSession
        if (coreSession.isBlank() || ready.peerSession.isBlank()) return false

        val deviceLocked = context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked != false
        val safePreview = if (!deviceLocked && preferences.preview) noticeLine(preview, 160) else ""
        val id = UUID.randomUUID().toString()
        val notice =
            HudAppNoticeBody(
                id = id,
                app = noticeLine(app.launcherLabel, 48),
                title = if (deviceLocked) noticeTitle() else noticeLine(title, 96).ifBlank { noticeTitle() },
                text = safePreview,
                postedAtMs = System.currentTimeMillis(),
                actionable = true,
                windowId = sourceWindow,
            )
        if (!notice.isValid()) return false
        val pending =
            PendingGlassesNotice(
                id,
                appId,
                manager,
                ready,
                coreSession,
                sourceWindow,
                client.selectionStamp,
                SystemClock.elapsedRealtime() + HudAppNoticeBody.DISPLAY_MS,
                safePreview.isNotEmpty(),
                prepare,
            )
        val previous = glassesNotice
        glassesNotice = pending
        val packet = HudAppNoticePacket(coreSession, ready.peerSession, notice)
        if (!sendGlassesNoticePacket(manager, packet)) {
            glassesNotice = previous
            return false
        }
        // A 400 ms tap may already be underway. Never extend the original card lifetime.
        if (previous != null &&
            previous.manager === manager &&
            previous.ready === ready &&
            previous.chatWindow == pending.chatWindow &&
            previous.selection == pending.selection &&
            previous.coreSession == pending.coreSession
        ) {
            replacedNotices.retain(previous.id, previous, previous.expiresAt, SystemClock.elapsedRealtime())
        } else {
            replacedNotices.clear()
        }
        glassesNoticeExpiry?.cancel()
        glassesNoticeExpiry =
            linkScope.launch {
                delay(HudAppNoticeBody.DISPLAY_MS)
                if (glassesNotice === pending) clearGlassesNotice()
            }
        return true
    }

    private fun noticeLine(
        value: String,
        limit: Int,
    ): String =
        value
            .map { if (it.isISOControl()) ' ' else it }
            .joinToString("")
            .trim()
            .take(limit)
            .dropLastWhile { Character.isHighSurrogate(it) }

    private fun sendGlassesNoticePacket(
        manager: GlassesLinkManager,
        packet: HudAppNoticePacket,
    ): Boolean =
        manager.send(
            HudAppNoticePacket.TYPE,
            ProtocolJson.codec.encodeToJsonElement(HudAppNoticePacket.serializer(), packet),
        )

    fun clearGlassesNotice(removeFromHud: Boolean = false) {
        val pending = glassesNotice
        glassesNotice = null
        replacedNotices.clear()
        glassesNoticeExpiry?.cancel()
        glassesNoticeExpiry = null
        if (removeFromHud &&
            pending != null &&
            pending.manager.state.value === pending.ready &&
            pending.manager.localSession == pending.coreSession
        ) {
            val removal = HudAppNoticeBody(id = pending.id, app = "", title = "", removed = true)
            sendGlassesNoticePacket(
                pending.manager,
                HudAppNoticePacket(pending.coreSession, pending.ready.peerSession, removal),
            )
        }
    }

    fun handleGlassesNoticeAction(
        manager: GlassesLinkManager,
        id: String,
        open: Boolean,
    ) {
        val latest = glassesNotice ?: return
        val pending = if (latest.id == id) latest else replacedNotices.take(id, SystemClock.elapsedRealtime()) ?: return
        if (id != pending.id ||
            manager !== pending.manager ||
            manager.state.value !== pending.ready ||
            manager.localSession != pending.coreSession
        ) {
            return
        }

        // The HUD already consumed the gesture. Keep its local dismissal animation uninterrupted.
        // Consume once before the callback so a retry cannot affect a different card.
        if (latest === pending) clearGlassesNotice()
        if (!open ||
            SystemClock.elapsedRealtime() >= pending.expiresAt ||
            !noticeStore.enabled ||
            client.selectionStamp != pending.selection ||
            dark() ||
            observedDark() == (pending.ready.peerSession to true)
        ) {
            return
        }
        surface()?.openNoticeApp(pending.appId, pending.id, pending.ready.peerSession, pending.chatWindow) {
            runCatching { pending.prepare() }.getOrDefault(false)
        }
    }
}
