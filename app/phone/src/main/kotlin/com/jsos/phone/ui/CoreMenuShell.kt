package com.jsos.phone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.uiString
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.components.CoreSearch
import com.jsos.design.phone.components.DeckChoice
import com.jsos.design.phone.components.DeckChoiceSheet
import com.jsos.design.phone.components.JsosTab
import com.jsos.design.phone.components.LocalCoreMenu
import com.jsos.phone.R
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
        derivedStateOf {
            drawer.isOpen ||
                drawer.targetValue == DrawerValue.Open ||
                (widthPx > 0 && drawer.currentOffset > -widthPx + 1f)
        }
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
        val visible =
            remember(state.sessions, currentAgent, query) {
                state.sessions
                    .filter {
                        !it.hidden &&
                            (currentAgent == null || it.agentId == currentAgent || it.selected) &&
                            it.name.contains(query.trim(), ignoreCase = true)
                    }.sortedByDescending { it.selected }
            }
        val update: ((SidebarLayout) -> SidebarLayout) -> Unit = { change ->
            val current = chat.state.value
            if (gateway != null &&
                gateway == current.gatewayFingerprint &&
                gateway == runtime.client.currentGatewayFingerprint &&
                state.sessionKey == runtime.client.currentSessionKey.value &&
                currentAgent == current.agents.firstOrNull { it.selected }?.id
            ) {
                layout = store.update(gateway, change)
            }
        }
        val status =
            when (hud) {
                is HudLinkState.Ready -> uiString(R.string.jsos_core_shell_rokid_online)
                is HudLinkState.Connecting -> uiString(R.string.jsos_core_shell_rokid_connecting)
                is HudLinkState.Waiting -> uiString(R.string.jsos_core_shell_rokid_waiting)
                else -> uiString(R.string.jsos_core_shell_rokid_offline)
            }
        val defaults =
            listOf(
                androidx.compose.ui.res
                    .stringResource(R.string.jsos_home_primary_tool),
                androidx.compose.ui.res
                    .stringResource(R.string.jsos_home_secondary_tool),
            )
        val tabs = listOf(JsosTab.Chat, JsosTab.Voice, JsosTab.Home)
        Column(Modifier.fillMaxHeight().imePadding().padding(horizontal = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("JSOS Core", Modifier.weight(1f), style = t.brand, color = c.text)
                IconButton(enabled = gateway != null, onClick = { editing = !editing }) {
                    Icon(
                        if (editing) JsosIcons.Check else JsosIcons.Layers,
                        uiString(if (editing) R.string.jsos_core_shell_done else R.string.jsos_core_shell_organize),
                        tint = c.text,
                    )
                }
                IconButton(onClick = closeMenu) {
                    Icon(JsosIcons.ChevronRight, uiString(R.string.jsos_core_shell_close), tint = c.mutedStrong)
                }
            }
            val conversations = uiString(R.string.jsos_core_shell_conversations)
            Column(Modifier.weight(1f).semantics { paneTitle = conversations }) {
                SidebarOrganizer(
                    layout = layout,
                    sessions = visible,
                    query = query,
                    editing = editing,
                    canEdit = gateway != null,
                    pages = tabs.map { SidebarLink(it.name, uiString(it.labelRes), it.icon) },
                    tools =
                        runtime.extensionScreens
                            .filter { it.showInTools }
                            .sortedWith(
                                compareBy({ it.priority }, {
                                    defaults.indexOf(it.id).takeIf { rank ->
                                        rank >=
                                            0
                                    }
                                        ?: Int.MAX_VALUE
                                }),
                            ).map {
                                SidebarLink(
                                    it.id,
                                    it.label,
                                    it.icon,
                                )
                            },
                    hudStatus = status,
                    update = update,
                    onDrag = onDrag,
                    openSession = {
                        chat.selectSession(it)
                        onTab(JsosTab.Chat)
                        closeMenu()
                    },
                    openPage = { id ->
                        tabs.firstOrNull { it.name == id }?.let {
                            onTab(it)
                            closeMenu()
                        }
                    },
                    openTool = {
                        onExtension(it)
                        closeMenu()
                    },
                    header = {
                        CoreSearch(query, uiString(R.string.jsos_core_shell_search_sessions)) { query = it }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !state.offline) {
                                    onNewSession()
                                    onTab(JsosTab.Chat)
                                    closeMenu()
                                }.heightIn(min = 52.dp)
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Icon(JsosIcons.Plus, null, tint = c.text)
                            Text(
                                uiString(R.string.jsos_core_shell_new_session),
                                style = t.body,
                                color = if (state.offline) c.muted else c.text,
                            )
                        }
                    },
                )
            }
            HorizontalDivider(color = c.border)
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Surface(
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = c.accent,
                ) {
                    Text(
                        state.agentName.take(1).uppercase(),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        color = c.onAccent,
                        style = t.button,
                    )
                }
                val agentLabel = uiString(R.string.jsos_core_shell_current_agent, state.agentName)
                MenuLink(state.agentName, JsosIcons.ChevronDown, {
                    chat.refreshAgents()
                    choosingAgent = true
                }, Modifier.weight(1f).semantics { contentDescription = agentLabel })
                IconButton(modifier = Modifier.testTag("drawer-settings"), onClick = {
                    onTab(JsosTab.Settings)
                    closeMenu()
                }) {
                    Icon(JsosIcons.Gear, uiString(JsosTab.Settings.labelRes), tint = c.text)
                }
            }
        }
    }
    if (choosingAgent) {
        DeckChoiceSheet(
            title = uiString(R.string.jsos_core_shell_choose_agent),
            choices =
                state.agents.map {
                    DeckChoice(
                        id = it.id,
                        label = it.name,
                        selected = it.selected,
                        enabled = it.enabled,
                    )
                },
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
private fun MenuLink(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = JsosPhoneTheme.colors
    Row(
        modifier = modifier.clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = c.accentInk, modifier = Modifier.size(18.dp))
        Text(
            label,
            style = JsosPhoneTheme.typography.body,
            color = c.text,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}
