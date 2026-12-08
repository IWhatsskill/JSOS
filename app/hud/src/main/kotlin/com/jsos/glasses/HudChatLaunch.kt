package com.jsos.glasses

/** A launcher request waits for the current Core link and ends when its input is reflected back. */
internal class HudChatLaunch {
    private var link: Pair<String, String>? = null
    var pending = false
        private set
    var input: Long? = null
        private set

    fun request() {
        pending = true
        input = null
    }

    fun onLink(coreSession: String?, hudSession: String) {
        if (coreSession == null) return
        val current = coreSession to hudSession
        if (link != current) {
            link = current
            input = null
        }
    }

    fun prepareInput(lastInput: Long): Long? {
        if (!pending || input != null || link == null) return null
        return (lastInput + 1).also { input = it }
    }

    fun confirm(acknowledged: Long): Boolean {
        val expected = input ?: return false
        if (acknowledged < expected) return false
        pending = false
        input = null
        return true
    }
}
