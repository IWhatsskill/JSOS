package com.jsos.watch

import java.util.UUID

/** A system recognition result belongs to one launch, one phone handshake and one conversation. */
internal class WatchDictationTicket {
    private var active: Pair<String, Pair<String,String>>? = null

    fun open(target: Pair<String,String>): String? {
        if (active != null) return null
        val id = UUID.randomUUID().toString()
        active = id to target
        return id
    }

    fun consume(id: String, current: Pair<String,String>?): Pair<String,String>? {
        val (expected, target) = active ?: return null
        if (id != expected) return null
        clear()
        return target.takeIf { it == current }
    }

    fun clear() { active = null }
}
