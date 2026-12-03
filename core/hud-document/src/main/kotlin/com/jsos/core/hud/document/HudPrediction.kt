package com.jsos.core.hud.document

/**
 * What the glasses show at once for a swipe or a double tap, before Core's answer is back: JSOS
 * 2.x moved the focus on the glasses themselves, and the way over the phone costs 70 to 300 ms.
 * Only what the document itself tells is guessed - the selection in a list, in the menu and in
 * the input row, leaving the menu or the row, going on down from the end of the conversation
 * (which the glasses scroll themselves), and opening the menu with the boxes seen last - by
 * Core's rules for those areas (`HudInputRouter`, `HudProjection`). Everything else is null and
 * waits for Core, which stays the truth: its next document replaces the guess.
 */
object HudPrediction {
    /** A swipe: [step] -1 towards the older entries (forward), +1 towards the newer (backward). */
    fun swipe(
        document: HudDocument,
        step: Int,
        menu: MenuBar?,
    ): HudDocument? {
        val area = Area.of(document) ?: return null
        val list = area.list
        val bar = area.bar
        val staged = area.staged
        return when {
            bar?.launcher == true -> {
                if (bar.items.isEmpty()) return null
                val at = when {
                    bar.selected < 0 -> if (step > 0) 0 else -1
                    else -> (bar.selected + step).mod(bar.items.size)
                }
                area.replace(bar, bar.copy(selected = at))
            }
            list != null -> {
                val index = list.rows.indexOfFirst { it.selected }
                if (index < 0) return null
                val next = (index + step).coerceIn(0, list.rows.lastIndex)
                area.replace(list, list.copy(rows = list.rows.mapIndexed { i, row -> row.copy(selected = i == next) }))
            }
            bar != null -> {
                val next = bar.selected + step
                when {
                    // Forward out of the first box: into the input row on SEND, else the conversation.
                    next < 0 -> area.withoutMenu(onSend = true)
                    next > bar.items.lastIndex -> document
                    else -> area.replace(bar, bar.copy(selected = next))
                }
            }
            staged != null && staged.selected in 0..staged.lastIndex -> {
                val next = staged.selected + step
                when {
                    next < 0 -> area.replace(staged, staged.copy(selected = -1))
                    // Backward past the row's last item: on into the menu.
                    next > staged.lastIndex -> if (document.view.menuStyle == HudMenuStyles.ROKID) null else menu?.let { area.withMenu(it) }
                    else -> area.replace(staged, staged.copy(selected = next))
                }
            }
            // The conversation: the glasses scroll it themselves and report only its ends -
            // backward at its end goes on down, forward at its top asks Core for more.
            step > 0 -> if (document.view.menuStyle == HudMenuStyles.ROKID && (staged?.entryIndex ?: -1) < 0) null else area.below(menu)
            else -> null
        }
    }

    /** True when the wearer is in the conversation: no list, no menu, the input row not chosen. */
    fun inConversation(document: HudDocument): Boolean {
        val area = Area.of(document) ?: return false
        return area.list == null && area.bar == null && !area.inRow
    }

    /**
     * The touchpad's double tap and the glasses' back key: out of the input row, and from the
     * conversation down into the row (on SEND) or the menu. In the menu it asks whether to close
     * JSOS, and back from a list needs Core.
     */
    fun toggle(
        document: HudDocument,
        menu: MenuBar?,
    ): HudDocument? {
        val area = Area.of(document) ?: return null
        return when {
            area.bar?.launcher == true -> area.replace(area.bar, area.bar.copy(selected = -1))
            document.view.menuStyle == HudMenuStyles.ROKID && !area.inRow -> null
            area.list != null || area.bar != null -> null
            area.inRow -> area.withoutMenu(onSend = false)
            else -> area.below(menu)
        }
    }

    /** The ring's double tap: back like [toggle], but in the conversation it starts talking - nothing to show. */
    fun back(document: HudDocument): HudDocument? {
        val area = Area.of(document) ?: return null
        return when {
            area.bar?.launcher == true -> area.replace(area.bar, area.bar.copy(selected = -1))
            area.list != null -> null
            area.bar != null || area.inRow -> area.withoutMenu(onSend = false)
            else -> null
        }
    }

    /** The menu as the last document had it, to open it again without waiting. */
    fun menuOf(document: HudDocument): MenuBar? =
        (document.root as? Panel)
            ?.children
            ?.filterIsInstance<MenuBar>()
            ?.singleOrNull()
            ?.takeIf { it.items.isNotEmpty() }

    private class Area(
        val document: HudDocument,
        val root: Panel,
    ) {
        val list = root.children.filterIsInstance<ListPanel>().singleOrNull()
        val bar = root.children.filterIsInstance<MenuBar>().singleOrNull()
        val staged = root.children.filterIsInstance<StagedInput>().singleOrNull()
        val inRow: Boolean get() = staged != null && staged.selected in 0..staged.lastIndex

        fun replace(
            old: HudNode,
            new: HudNode,
        ): HudDocument = with(root.children.map { if (it === old) new else it })

        /** Menu gone; the input row keeps its photos and is on SEND or not chosen. */
        fun withoutMenu(onSend: Boolean): HudDocument =
            with(
                root.children.filter { it !is MenuBar }.map {
                    if (it is StagedInput) it.copy(selected = if (onSend) it.entryIndex else -1) else it
                },
            )

        /** Down from the conversation, as Core pushes through: the input row on SEND, else the menu. */
        fun below(menu: MenuBar?): HudDocument? =
            when {
                staged != null && staged.entryIndex >= 0 -> replace(staged, staged.copy(selected = staged.entryIndex))
                else -> menu?.let { withMenu(it) }
            }

        /** The menu at the bottom on its first box, as Core opens it; the input row not chosen. */
        fun withMenu(menu: MenuBar): HudDocument =
            with(
                root.children.map { if (it is StagedInput) it.copy(selected = -1) else it } +
                    menu.copy(selected = 0),
            )

        private fun with(children: List<HudNode>): HudDocument = document.copy(root = root.copy(children = children))

        companion object {
            fun of(document: HudDocument): Area? = (document.root as? Panel)?.let { Area(document, it) }
        }
    }
}
