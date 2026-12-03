package com.jsos.transport.rokid.hud

/**
 * Decides which documents the HUD renders. Core numbers its documents per link, starting again
 * at one whenever it reconnects, so a revision is only meaningful within one peer session: a new
 * session starts the count over, an older revision inside the same session is a late frame and is
 * dropped.
 */
class DocumentGate {
    private var peerSession: String? = null
    private var newest = 0L

    /** The peer said hello; a different session means a fresh Core, so the count starts over. */
    fun onPeer(session: String) {
        if (session == peerSession) return
        peerSession = session
        newest = 0L
    }

    /** True when [revision] should be rendered. */
    fun accept(revision: Long): Boolean {
        if (revision < newest) return false
        newest = revision
        return true
    }
}
