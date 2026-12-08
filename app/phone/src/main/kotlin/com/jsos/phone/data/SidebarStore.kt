package com.jsos.phone.data

import android.content.Context
import androidx.core.content.edit
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

object SidebarSections {
    const val PAGES = "pages"
    const val PINNED = "pinned"
    const val RECENT = "recent"
    const val TOOLS = "tools"
    const val STATUS = "status"
    fun group(id: String) = "group:$id"
}

data class SidebarGroup(val id: String, val name: String, val sessionKeys: List<String> = emptyList())

/** Apply a saved order to the live catalog. Missing and hidden entries never leak into the projection. */
fun sidebarOrdered(visible: List<String>, saved: List<String>): List<String> {
    val live = visible.toSet()
    return (saved.filter { it in live } + visible).distinct()
}

private fun moved(saved: List<String>, source: String, anchor: String?, after: Boolean, visible: List<String>): List<String> {
    if (source == anchor) return saved
    val known = (saved + visible + listOfNotNull(anchor, source)).distinct()
    val shown = (visible.ifEmpty { known } + listOfNotNull(source, anchor)).toSet()
    val order = known.filter { it in shown && it != source }.toMutableList()
    val pos = order.indexOf(anchor)
    order.add(if (pos < 0) order.size else pos + if (after) 1 else 0, source)
    val next = order.iterator()
    return known.map { if (it in shown) next.next() else it }
}

data class SidebarLayout(
    val sectionOrder: List<String> = emptyList(),
    val pinnedSections: Set<String> = emptySet(),
    val pageOrder: List<String> = emptyList(),
    val toolOrder: List<String> = emptyList(),
    val ungroupedOrder: List<String> = emptyList(),
    val pinnedOrder: List<String> = emptyList(),
    val groups: List<SidebarGroup> = emptyList(),
    val pinnedSessionKeys: Set<String> = emptySet(),
) {
    fun validGroupName(name: String, exceptId: String? = null): Boolean {
        val n = name.trim()
        return n.length in 1..64 && n.none(Char::isISOControl) &&
            groups.none { it.id != exceptId && it.name.equals(n, ignoreCase = true) }
    }

    fun createGroupFrom(source: String, target: String, name: String): SidebarLayout {
        if (source == target || source.isBlank() || target.isBlank() || !validGroupName(name)) return this
        val group = SidebarGroup(UUID.randomUUID().toString(), name.trim(), listOf(target, source))
        val keys = group.sessionKeys.toSet()
        return copy(
            groups = groups.map { it.copy(sessionKeys = it.sessionKeys - keys) } + group,
            ungroupedOrder = ungroupedOrder - keys,
            pinnedSessionKeys = pinnedSessionKeys - keys,
            pinnedOrder = pinnedOrder - keys,
        )
    }

    fun renameGroup(id: String, name: String): SidebarLayout =
        if (!validGroupName(name, id)) this else copy(groups = groups.map { if (it.id == id) it.copy(name = name.trim()) else it })

    fun removeGroup(id: String): SidebarLayout {
        val group = groups.find { it.id == id } ?: return this
        val key = SidebarSections.group(id)
        return copy(groups = groups - group, ungroupedOrder = (ungroupedOrder + group.sessionKeys).distinct(),
            sectionOrder = sectionOrder - key, pinnedSections = pinnedSections - key)
    }

    fun moveSession(source: String, destGroup: String?, anchor: String? = null, after: Boolean = false,
                    visible: List<String> = emptyList()): SidebarLayout {
        if (source.isBlank() || source == anchor) return this
        val destination = groups.firstOrNull { it.id == destGroup }
        if (destGroup != null && destination == null) return this
        val grouped = groups.flatMap { it.sessionKeys }.toSet()
        fun belongsHere(key: String) = if (destination == null) key !in grouped else key in destination.sessionKeys
        if (anchor != null && (!belongsHere(anchor) || anchor in pinnedSessionKeys)) return this
        val currentVisible = visible.filter { belongsHere(it) && it !in pinnedSessionKeys }
        return copy(
            groups = groups.map { group ->
                group.copy(sessionKeys = if (group.id == destGroup) moved(group.sessionKeys, source, anchor, after, currentVisible)
                else group.sessionKeys - source)
            },
            ungroupedOrder = if (destGroup == null) moved(ungroupedOrder, source, anchor, after, currentVisible)
                else ungroupedOrder - source,
            pinnedSessionKeys = pinnedSessionKeys - source, pinnedOrder = pinnedOrder - source,
        )
    }

    fun pinSession(key: String) = if (key in pinnedSessionKeys)
        copy(pinnedSessionKeys = pinnedSessionKeys - key, pinnedOrder = pinnedOrder - key)
    else copy(pinnedSessionKeys = pinnedSessionKeys + key, pinnedOrder = (pinnedOrder + key).distinct())

    fun movePinnedSession(source: String, anchor: String?, after: Boolean, visible: List<String>): SidebarLayout {
        if (anchor != null && anchor !in pinnedSessionKeys) return this
        return copy(
            pinnedSessionKeys = pinnedSessionKeys + source,
            pinnedOrder = moved(pinnedOrder, source, anchor, after, visible.filter { it in pinnedSessionKeys }),
        )
    }
    fun movePage(source: String, anchor: String?, after: Boolean, visible: List<String>) =
        copy(pageOrder = moved(pageOrder, source, anchor, after, visible))
    fun moveTool(source: String, anchor: String?, after: Boolean, visible: List<String>) =
        copy(toolOrder = moved(toolOrder, source, anchor, after, visible))
    fun moveSection(source: String, anchor: String?, after: Boolean, visible: List<String>) =
        copy(sectionOrder = moved(sectionOrder, source, anchor, after, visible),
            pinnedSections = when {
                anchor == null -> pinnedSections
                anchor in pinnedSections -> pinnedSections + source
                else -> pinnedSections - source
            })
    fun pinSection(id: String) =
        copy(pinnedSections = if (id in pinnedSections) pinnedSections - id else pinnedSections + id)
}

class SidebarStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE)

    fun read(gateway: String): SidebarLayout = synchronized(lock) { load(gateway) }

    fun update(gateway: String, edit: (SidebarLayout) -> SidebarLayout): SidebarLayout = synchronized(lock) {
        if (gateway.isBlank()) return@synchronized SidebarLayout()
        val before = load(gateway)
        val after = edit(before)
        if (before != after) {
            prefs.edit {
                putString("sidebar_v1_$gateway", encode(after).toString())
                putStringSet("pinned_$gateway", after.pinnedSessionKeys.toSet())
            }
        }
        after
    }

    private fun load(gateway: String): SidebarLayout {
        val raw = prefs.getString("sidebar_v1_$gateway", null)
        val layout = raw?.let { runCatching { decode(JSONObject(it)) }.getOrNull() }
        return (layout ?: SidebarLayout()).copy(pinnedSessionKeys = prefs.getStringSet("pinned_$gateway", emptySet()).orEmpty().toSet())
    }

    private companion object {
        val lock = Any()
        fun JSONObject.strings(key: String): List<String> {
            val values = optJSONArray(key) ?: return emptyList()
            return (0 until values.length()).mapNotNull { i -> (values.opt(i) as? String)?.takeIf(String::isNotBlank) }.distinct()
        }

        fun encode(layout: SidebarLayout) = JSONObject().apply {
            put("sections", JSONArray(layout.sectionOrder))
            put("pinnedSections", JSONArray(layout.pinnedSections))
            put("pages", JSONArray(layout.pageOrder))
            put("tools", JSONArray(layout.toolOrder))
            put("recent", JSONArray(layout.ungroupedOrder))
            put("pinnedOrder", JSONArray(layout.pinnedOrder))
            val folders = JSONArray()
            layout.groups.forEach { group ->
                folders.put(JSONObject().put("id", group.id).put("name", group.name).put("chats", JSONArray(group.sessionKeys)))
            }
            put("groups", folders)
        }

        fun decode(json: JSONObject): SidebarLayout {
            val folders = json.optJSONArray("groups") ?: JSONArray()
            return SidebarLayout(
                sectionOrder = json.strings("sections"), pinnedSections = json.strings("pinnedSections").toSet(),
                pageOrder = json.strings("pages"), toolOrder = json.strings("tools"),
                ungroupedOrder = json.strings("recent"), pinnedOrder = json.strings("pinnedOrder"),
                groups = (0 until folders.length()).mapNotNull { i ->
                    val group = folders.optJSONObject(i) ?: return@mapNotNull null
                    val id = group.optString("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val name = group.optString("name").takeIf(String::isNotBlank) ?: return@mapNotNull null
                    SidebarGroup(id, name, group.strings("chats"))
                }.distinctBy { it.id },
            )
        }
    }
}

