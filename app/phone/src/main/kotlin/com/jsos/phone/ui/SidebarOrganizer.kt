package com.jsos.phone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.components.JsosTextField
import com.jsos.design.phone.screens.SessionChoice
import com.jsos.phone.data.SidebarLayout
import com.jsos.phone.data.SidebarSections
import com.jsos.phone.data.sidebarOrdered

internal data class SidebarLink(val id: String, val label: String, val icon: ImageVector)

private fun groupId(section: String) = section.takeIf { it.startsWith("group:") }?.removePrefix("group:")

private enum class EditMode { Name, Rename, Move, Partner, Dissolve }
private data class EditDialog(val row: DrawerRow, val mode: EditMode, val partner: DrawerRow? = null)

@Composable
internal fun SidebarOrganizer(
    layout: SidebarLayout,
    sessions: List<SessionChoice>,
    query: String,
    editing: Boolean,
    canEdit: Boolean,
    pages: List<SidebarLink>,
    tools: List<SidebarLink>,
    hudStatus: String,
    update: ((SidebarLayout) -> SidebarLayout) -> Unit,
    onDrag: (Boolean) -> Unit,
    openSession: (String) -> Unit,
    openPage: (String) -> Unit,
    openTool: (String) -> Unit,
    header: @Composable () -> Unit,
) {
    val c = JsosPhoneTheme.colors
    val style = JsosPhoneTheme.typography
    var closed by remember { mutableStateOf(emptySet<String>()) }
    var all by remember { mutableStateOf(false) }
    var dialog by remember(editing) { mutableStateOf<EditDialog?>(null) }
    var menu by remember(editing) { mutableStateOf<String?>(null) }
    val searching = query.isNotBlank()
    val sessionsById = remember(sessions) { sessions.associateBy { it.key } }
    val pagesById = remember(pages) { pages.associateBy { it.id } }
    val toolsById = remember(tools) { tools.associateBy { it.id } }
    val groupOf = remember(layout.groups) { buildMap { for (g in layout.groups) for (k in g.sessionKeys) put(k, g.id) } }
    val allRows = remember(layout, sessions, pages, tools, hudStatus, editing, searching) {
        val sections = linkedMapOf<String, Pair<String, List<DrawerRow>>>()
        fun sessionSection(id: String, label: String, ids: List<String>) {
            sections[id] = label to ids.mapNotNull { key -> sessionsById[key]?.let { DrawerRow(SidebarKind.Session, key, it.name, id) } }
        }
        val visible = sessionsById.keys.toList()
        val pinned = sidebarOrdered(visible.filter { it in layout.pinnedSessionKeys }, layout.pinnedOrder)
        if (pinned.isNotEmpty() || (editing && !searching)) sessionSection(SidebarSections.PINNED, "Angeheftet", pinned)
        for (group in layout.groups) {
            val id = SidebarSections.group(group.id)
            val children = group.sessionKeys.filter { it in sessionsById && it !in layout.pinnedSessionKeys }
            if (children.isNotEmpty() || (editing && !searching && (group.sessionKeys.isEmpty() || group.sessionKeys.any { it in sessionsById }))) {
                sessionSection(id, group.name, children)
            }
        }
        sessionSection(SidebarSections.RECENT, "Sitzungen", sidebarOrdered(visible.filter { it !in layout.pinnedSessionKeys && it !in groupOf }, layout.ungroupedOrder))
        if (tools.isNotEmpty()) sections[SidebarSections.TOOLS] = "Werkzeuge" to sidebarOrdered(toolsById.keys.toList(), layout.toolOrder).map {
            DrawerRow(SidebarKind.Tool, it, toolsById.getValue(it).label, SidebarSections.TOOLS)
        }
        sections[SidebarSections.PAGES] = "Navigation" to sidebarOrdered(pagesById.keys.toList(), layout.pageOrder).map {
            DrawerRow(SidebarKind.Page, it, pagesById.getValue(it).label, SidebarSections.PAGES)
        }
        sections[SidebarSections.STATUS] = "Verbindung" to listOf(DrawerRow(SidebarKind.Status, "hud", hudStatus, SidebarSections.STATUS))
        val order = sidebarOrdered(sections.keys.toList(), layout.sectionOrder)
        buildList {
            for (id in order.sortedBy { it !in layout.pinnedSections }) {
                val (label, children) = sections.getValue(id)
                add(DrawerRow(SidebarKind.Section, id, label))
                addAll(children)
            }
        }
    }
    val visibleRows = remember(allRows, all, editing, closed, searching) {
        val recent = allRows.filter { it.section == SidebarSections.RECENT }
        val limit = !editing && !searching && recent.size > 8
        val shown = if (limit && !all) recent.take(8).toSet() else recent.toSet()
        buildList {
            for (row in allRows) {
                if (row.kind != SidebarKind.Section && !searching && row.section in closed) continue
                if (row.section != SidebarSections.RECENT || row in shown) add(row)
                if (limit && row == recent.last()) add(DrawerRow(SidebarKind.More, "all", if (all) "Weniger anzeigen" else "Alle Sitzungen (${recent.size})"))
                if (row.kind == SidebarKind.Section && row.id == SidebarSections.RECENT && recent.isEmpty() && (searching || row.id !in closed)) {
                    add(DrawerRow(SidebarKind.Empty, "empty", if (editing) "Chats zum Herauslösen hier ablegen" else "Keine passenden Sitzungen"))
                }
            }
        }
    }
    fun peers(row: DrawerRow, section: String = row.section) =
        allRows.filter { it.kind == row.kind && (row.kind == SidebarKind.Section || it.section == section) }
    fun applyDrop(drop: SidebarDrop) {
        val (src, dst, zone) = drop
        val after = zone == DropZone.After
        if (src.kind == SidebarKind.Session && dst.kind == SidebarKind.Session && zone == DropZone.Inside) {
            dialog = EditDialog(src, EditMode.Name, dst)
            return
        }
        val sec = if (dst.kind == SidebarKind.Section) dst.id else dst.section
        val anchor = dst.id.takeUnless { dst.kind == SidebarKind.Section && src.kind != SidebarKind.Section }
        val visible = peers(src, sec).map { it.id }
        update { old -> when (src.kind) {
            SidebarKind.Section -> old.moveSection(src.id, anchor, after, visible)
            SidebarKind.Tool -> old.moveTool(src.id, anchor, after, visible)
            SidebarKind.Page -> old.movePage(src.id, anchor, after, visible)
            SidebarKind.Session -> if (sec == SidebarSections.PINNED) {
                old.movePinnedSession(src.id, anchor, after, visible)
            } else old.moveSession(src.id, groupId(sec), anchor, after, visible)
            else -> old
        } }
    }
    val list = rememberLazyListState()
    val gesture = sidebarGesture(list, visibleRows, canEdit && menu == null && dialog == null, query, onDrag, ::applyDrop)
    if (dialog == null) LazyColumn(
        state = list,
        modifier = Modifier.fillMaxHeight().testTag("core-drawer-list").then(gesture.modifier),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        item(key = "header") { header() }
        if (editing) item(key = "hint") {
            Text("Halten und ziehen. Mittig auf einen Chat ablegen, um eine Gruppe zu erstellen.", Modifier.padding(8.dp), color = c.mutedStrong, style = style.bodySmall)
        }
        items(visibleRows, key = { it.key }) { row ->
            when (row.kind) {
                SidebarKind.Status, SidebarKind.Empty -> Text(row.label, Modifier.padding(8.dp), style = style.bodySmall, color = c.mutedStrong)
                SidebarKind.More -> TextButton(onClick = { all = !all }) { Text(row.label) }
                else -> {
                    val section = row.kind == SidebarKind.Section
                    val session = row.kind == SidebarKind.Session
                    val selected = session && sessionsById[row.id]?.selected == true
                    val pinned = if (section) row.id in layout.pinnedSections else session && row.id in layout.pinnedSessionKeys
                    val target = gesture.drop?.takeIf { it.target.key == row.key }?.zone
                    val shape = RoundedCornerShape(10.dp)
                    val icon = when (row.kind) {
                        SidebarKind.Section -> if (row.id in closed && !searching) JsosIcons.ChevronRight else JsosIcons.ChevronDown
                        SidebarKind.Tool -> toolsById.getValue(row.id).icon
                        SidebarKind.Page -> pagesById.getValue(row.id).icon
                        else -> JsosIcons.Chat
                    }
                    val activate: () -> Unit = {
                        if (section) closed = if (row.id in closed) closed - row.id else closed + row.id
                        else if (editing) menu = row.key
                        else when (row.kind) {
                            SidebarKind.Session -> openSession(row.id)
                            SidebarKind.Tool -> openTool(row.id)
                            SidebarKind.Page -> openPage(row.id)
                            SidebarKind.Section -> Unit
                        }
                    }
                    Box(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().background(if (selected || target == DropZone.Inside || gesture.source == row.key) c.accentSoft else Color.Transparent, shape)
                                .then(if (target == DropZone.Inside) Modifier.border(1.dp, c.accentInk, shape) else Modifier)
                                .then(if (target == null) Modifier else Modifier.semantics {
                                    stateDescription = when (target) {
                                        DropZone.Before -> "Davor ablegen"
                                        DropZone.After -> "Danach ablegen"
                                        DropZone.Inside -> if (session) "Zusammen gruppieren" else "In Bereich ablegen"
                                    }
                                }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.weight(1f).clickable(onClick = activate).heightIn(min = 48.dp)
                                    .padding(start = if (section) 4.dp else 12.dp, end = 2.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(icon, null, Modifier.size(if (section) 16.dp else 18.dp), tint = c.accentInk)
                                Text(row.label, Modifier.weight(1f), color = c.text, style = if (section) style.cardTitle else style.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (section && pinned) Text("★", color = c.accentInk)
                            }
                            if (editing) Box {
                                IconButton(onClick = { menu = row.key }) { Icon(JsosIcons.More, "${row.label} ordnen", tint = c.mutedStrong) }
                                DropdownMenu(expanded = menu == row.key, onDismissRequest = { menu = null }) {
                                    val nearby = peers(row)
                                    val index = nearby.indexOfFirst { it.id == row.id }
                                    @Composable fun cmd(label: String, enabled: Boolean = true, run: () -> Unit) {
                                        DropdownMenuItem(text = { Text(label) }, enabled = enabled, onClick = { menu = null; run() })
                                    }
                                    cmd("Nach oben", index > 0) { applyDrop(SidebarDrop(row, nearby[index - 1], DropZone.Before)) }
                                    cmd("Nach unten", index >= 0 && index < nearby.lastIndex) { applyDrop(SidebarDrop(row, nearby[index + 1], DropZone.After)) }
                                    if (section || session) cmd(if (pinned) "Anheften lösen" else "Anheften") {
                                        update { if (section) it.pinSection(row.id) else it.pinSession(row.id) }
                                    }
                                    if (session) {
                                        cmd("In Bereich verschieben") { dialog = EditDialog(row, EditMode.Move) }
                                        cmd("Mit Chat gruppieren", sessions.size > 1) { dialog = EditDialog(row, EditMode.Partner) }
                                    }
                                    if (section && groupId(row.id) != null) {
                                        cmd("Gruppe umbenennen") { dialog = EditDialog(row, EditMode.Rename) }
                                        cmd("Gruppe auflösen") { dialog = EditDialog(row, EditMode.Dissolve) }
                                    }
                                }
                            } else if (session && canEdit) {
                                IconButton(onClick = { update { it.pinSession(row.id) } }) {
                                    Text(if (pinned) "★" else "☆", color = if (pinned) c.accentInk else c.mutedStrong,
                                        modifier = Modifier.clearAndSetSemantics { contentDescription = if (pinned) "Anheften lösen" else "Sitzung anheften" })
                                }
                            }
                        }
                        if (target == DropZone.Before || target == DropZone.After) {
                            HorizontalDivider(Modifier.align(if (target == DropZone.Before) Alignment.TopCenter else Alignment.BottomCenter), thickness = 3.dp, color = c.accentInk)
                        }
                    }
                }
            }
        }
    }
    dialog?.let { edit ->
        if (edit.row !in allRows || (edit.partner != null && edit.partner !in allRows)) {
            LaunchedEffect(edit) { dialog = null }
            return@let
        }
        BackHandler { dialog = null }
        val close = { dialog = null }
        val title = when (edit.mode) {
            EditMode.Name -> "Neue Gruppe"
            EditMode.Rename -> "Gruppe umbenennen"
            EditMode.Dissolve -> "Gruppe auflösen?"
            EditMode.Partner -> "Chat zum Gruppieren"
            EditMode.Move -> "Ziel wählen"
        }
        Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = style.cardTitle, color = c.text)
            when (edit.mode) {
                EditMode.Name, EditMode.Rename -> {
                    val gid = groupId(edit.row.id).takeIf { edit.mode == EditMode.Rename }
                    var name by remember(edit) { mutableStateOf(if (gid != null) edit.row.label else "") }
                    edit.partner?.let { Text("${it.label} · ${edit.row.label}", color = c.mutedStrong, style = style.bodySmall) }
                    JsosTextField(name, { name = it }, label = "Gruppenname")
                    Row {
                        TextButton(onClick = close) { Text("Abbrechen") }
                        TextButton(enabled = layout.validGroupName(name, gid), onClick = {
                            update { if (gid == null) it.createGroupFrom(edit.row.id, requireNotNull(edit.partner).id, name) else it.renameGroup(gid, name) }
                            close()
                        }) { Text("Speichern") }
                    }
                }
                EditMode.Dissolve -> {
                    Text("Die Chats aus „${edit.row.label}“ bleiben in deinen Sitzungen.", color = c.text)
                    Row {
                        TextButton(onClick = close) { Text("Abbrechen") }
                        TextButton(onClick = { update { it.removeGroup(requireNotNull(groupId(edit.row.id))) }; close() }) { Text("Auflösen") }
                    }
                }
                EditMode.Partner, EditMode.Move -> {
                    val options = if (edit.mode == EditMode.Partner) allRows.filter { it.kind == SidebarKind.Session && it.id != edit.row.id } else
                        allRows.filter { it.kind == SidebarKind.Section && (it.id in setOf(SidebarSections.PINNED,SidebarSections.RECENT) || groupId(it.id) != null) }
                    TextButton(onClick = close) { Text("Abbrechen") }
                    LazyColumn { items(options, key = { it.key }) { other ->
                        TextButton(onClick = { close(); applyDrop(SidebarDrop(edit.row, other, DropZone.Inside)) }) { Text(other.label) }
                    } }
                }
            }
        }
    }
}
