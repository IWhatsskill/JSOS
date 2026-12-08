package com.jsos.core.protocol

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/** Transient HUD card. Neither notification keys nor source package names travel on this path. */
@Serializable
data class HudAppNoticeBody(
    val id: String,
    val app: String,
    val title: String,
    val text: String = "",
    val removed: Boolean = false,
    val postedAtMs: Long = 0,
    /** Core resolves actions against the opaque [id] on the current link. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val actionable: Boolean = false,
    /** The chat window over which an actionable card was issued. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val windowId: Long? = null,
) {
    val clearsAll: Boolean get() = removed && id == CLEAR_ID

    /** Age matters both before transmission and again after transport. Never prolong a late card. */
    fun remainingMs(now: Long): Long {
        if (postedAtMs <= 0 || now < postedAtMs - CLOCK_SKEW_MS) return 0
        return (DISPLAY_MS - (now - postedAtMs).coerceAtLeast(0)).coerceAtLeast(0)
    }

    fun isValid(): Boolean {
        if (id.isEmpty() || id.length > 64 || !id.all { it.isLetterOrDigit() || it == '-' }) return false
        if (removed) return !actionable && windowId == null && app.isEmpty() && title.isEmpty() && text.isEmpty()
        if (actionable && (windowId == null || windowId <= 0)) return false
        if (!actionable && windowId != null) return false
        return id != CLEAR_ID && app.isNotBlank() && app.length <= 48 && title.length <= 96 && text.length <= 160 &&
            listOf(app,title,text).none { it.any(Char::isISOControl) }
    }
    companion object {
        const val DISPLAY_MS = 5_000L
        private const val CLOCK_SKEW_MS = 10_000L
        private const val CLEAR_ID = "clear-all"
        fun clearAll() = HudAppNoticeBody(CLEAR_ID, "", "", removed = true)
    }
}

@Serializable
data class HudAppNoticePacket(val owner: String, val peer: String, val notice: HudAppNoticeBody) {
    fun matches(coreSession: String, hudSession: String): Boolean =
        coreSession.isNotBlank() && hudSession.isNotBlank() && owner == coreSession && peer == hudSession && notice.isValid()

    companion object { const val TYPE = "hud.appNotice" }
}
