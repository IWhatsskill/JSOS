package com.jsos.phone.ui

import com.jsos.design.localization.uiString
import com.jsos.phone.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsos.design.icons.JsosIcons
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.components.DeckChoice
import com.jsos.design.phone.components.DeckChoiceSheet
import com.jsos.design.phone.components.JsosTab
import com.jsos.design.phone.components.JsosTextField
import com.jsos.design.phone.components.LocalCoreMenu
import com.jsos.phone.core.CoreRuntime
import com.jsos.phone.data.SidebarLayout
import com.jsos.phone.data.SidebarStore
import com.jsos.transport.rokid.HudLinkState
import kotlinx.coroutines.launch

@Composable
internal fun CoreMenuShell(
    runtime: CoreRuntime,
    chat: ChatViewModel,
    onTab: (JsosTab) -> Unit,
    onExtension: (String) -> Unit,
    onNewSession: () -> Unit,
    content: @Composable () -> Unit,
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val openMenu: () -> Unit = { scope.launch { drawer.open() } }
    val closeMenu: () -> Unit = { scope.launch { drawer.close() } }
    var dragging by remember { mutableStateOf(false) }
    var widthPx by remember { mutableIntStateOf(0) }
    // Read the chat flow only while the sheet is actually coming into view.
    val visible by remember(drawer) {
        derivedStateOf { drawer.isOpen || drawer.targetValue == DrawerValue.Open || (widthPx > 0 && drawer.currentOffset > -widthPx + 1f) }
    }
    val colors = JsosPhoneTheme.colors
    CompositionLocalProvider(LocalCoreMenu provides openMenu) {
        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = !dragging,
            scrimColor = colors.scrim,
            drawerContent = {
                ModalDrawerSheet(
                    modifier = Modifier.widthIn(max = 410.dp).fillMaxWidth(0.88f).onSizeChanged { widthPx = it.width },
                    drawerShape = RoundedCornerShape(0.dp),
                    drawerContainerColor = colors.card,
                    drawerContentColor = colors.text,
                ) {
                    if (visible) {
                        CoreMenuContents(runtime, chat, onTab, onExtension, onNewSession, closeMenu) { dragging = it }
                    }
                }
            },
        ) {
            content()
        }
        BackHandler(enabled = drawer.isOpen) { closeMenu() }
    }
}

@Composable
private fun CoreMenuContents(
    runtime: CoreRuntime,
    chat: ChatViewModel,
    onTab: (JsosTab) -> Unit,
    onExtension: (String) -> Unit,
    onNewSession: () -> Unit,
    closeMenu: () -> Unit,
    onDrag: (Boolean) -> Unit,
) {
    val state by chat.state.collectAsStateWithLifecycle()
    val hud by runtime.hudLink.collectAsStateWithLifecycle()
    val gateway = state.gatewayFingerprint
    val currentAgent = state.agents.firstOrNull { it.selected }?.id
    val context = LocalContext.current
    val store = remember(context) { SidebarStore(context) }
    var layout by remember(gateway) { mutableStateOf(gateway?.let(store::read) ?: SidebarLayout()) }
    var choosingAgent by remember(gateway, currentAgent) { mutableStateOf(false) }
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    LaunchedEffect(gateway) { chat.refreshAgents() }
    key(gateway, currentAgent) {
        var query by remember { mutableStateOf("") }
        var editing by remember { mutableStateOf(false) }
        val visible = remember(state.sessions, currentAgent, query) {
            state.sessions.filter { !it.hidden && (currentAgent == null || it.agentId == currentAgent || it.selected) &&
                it.name.contains(query.trim(), ignoreCase = true) }.sortedByDescending { it.selected }
        }
        val update: ((SidebarLayout) -> SidebarLayout) -> Unit = { change ->
            val current = chat.state.value
            if (gateway != null && gateway == current.gatewayFingerprint && gateway == runtime.client.currentGatewayFingerprint &&
                state.sessionKey == runtime.client.currentSessionKey.value && currentAgent == current.agents.firstOrNull { it.selected }?.id) {
                layout = store.update(gateway, change)
            }
        }
        val status = when (hud) {
            is HudLinkState.Ready -> uiString(R.string.jsos_core_shell_rokid_online)
            is HudLinkState.Connecting -> uiString(R.string.jsos_core_shell_rokid_connecting)
            is HudLinkState.Waiting -> uiString(R.string.jsos_core_shell_rokid_waiting)
            else -> uiString(R.string.jsos_core_shell_rokid_offline)
        }
        val tabs = listOf(JsosTab.Home, JsosTab.Chat, JsosTab.Voice)
        Column(Modifier.fillMaxHeight().imePadding().padding(horizontal = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("JSOS", Modifier.weight(1f), style = t.brand, color = c.text)
                TextButton(enabled = gateway != null, onClick = { editing = !editing }) { Text(if (editing) uiString(R.string.jsos_core_shell_done) else uiString(R.string.jsos_core_shell_organize), color = c.accentInk) }
                IconButton(onClick = closeMenu) { Icon(JsosIcons.ChevronRight, uiString(R.string.jsos_core_shell_close), tint = c.accentInk) }
            }
            HorizontalDivider(color = c.borderSubtle)
            SidebarOrganizer(
                layout = layout, sessions = visible, query = query, editing = editing, canEdit = gateway != null,
                pages = tabs.map { SidebarLink(it.name, uiString(it.labelRes), it.icon) },
                tools = runtime.extensionScreens.filter { it.showInTools }.map { SidebarLink(it.id, it.label, it.icon) },
                hudStatus = status,
                update = update, onDrag = onDrag,
                openSession = { chat.selectSession(it); onTab(JsosTab.Chat); closeMenu() },
                openPage = { id -> tabs.firstOrNull { it.name == id }?.let { onTab(it); closeMenu() } },
                openTool = { onExtension(it); closeMenu() },
                header = {
                    MenuLink(uiString(R.string.jsos_core_shell_current_agent, state.agentName), JsosIcons.ChevronDown, { chat.refreshAgents(); choosingAgent = true })
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(uiString(R.string.jsos_core_shell_conversations), Modifier.weight(1f), style = t.cardTitle, color = c.text)
                        IconButton(enabled = !state.offline, onClick = {
                            onNewSession(); onTab(JsosTab.Chat); closeMenu()
                        }) { Icon(JsosIcons.Plus, uiString(R.string.jsos_core_shell_new_session), tint = c.accentInk) }
                    }
                    JsosTextField(value = query, onValueChange = { query = it }, label = uiString(R.string.jsos_core_shell_search_sessions))
                },
            )
        }
    }
    if (choosingAgent) {
        DeckChoiceSheet(
            title = uiString(R.string.jsos_core_shell_choose_agent),
            choices = state.agents.map { DeckChoice(id = it.id, label = it.name, selected = it.selected, enabled = it.enabled) },
            onDismiss = { choosingAgent = false },
            onSelect = { id ->
                choosingAgent = false
                chat.selectAgent(id)
                onTab(JsosTab.Chat)
                closeMenu()
            },
            searchable = true,
        )
    }
}

@Composable
private fun MenuLink(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = JsosPhoneTheme.colors
    Row(
        modifier = modifier.clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = c.accentInk, modifier = Modifier.size(18.dp))
        Text(label, style = JsosPhoneTheme.typography.body, color = c.text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
