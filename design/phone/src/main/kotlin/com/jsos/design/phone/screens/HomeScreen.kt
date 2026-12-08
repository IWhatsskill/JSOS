package com.jsos.design.phone.screens

import com.jsos.design.localization.uiString
import com.jsos.design.phone.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.components.Dot
import com.jsos.design.phone.components.GlassesButtonCard
import com.jsos.design.phone.components.JsosScaffold
import com.jsos.design.phone.components.JsosTab
import com.jsos.design.phone.components.LatestCard
import com.jsos.design.phone.components.LiveStateCard
import com.jsos.design.phone.components.QuickAction
import com.jsos.design.phone.components.SessionChipRow
import com.jsos.design.phone.components.StatusChipRow
import com.jsos.design.phone.components.StatusTone

/** The phone Deck uses the live link and session state. Extension tiles keep their registered route IDs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    onTab: (JsosTab) -> Unit = {},
    actions: HomeActions = HomeActions(),
    extraActions: List<QuickAction> = emptyList(),
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    var toolsOpen by rememberSaveable { mutableStateOf(false) }
    var detailsOpen by rememberSaveable { mutableStateOf(false) }
    val openHud = { actions.onQuickAction(HomeActions.HUD) }
    JsosScaffold(
        activeTab = JsosTab.Home,
        onTab = onTab,
        subtitle = uiString(R.string.jsos_phone_home),
        headerTrailing = {
            Row(
                Modifier
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = openHud)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Dot(if (state.hudOnline) c.ok else c.warn)
                Text(if (state.hudOnline) uiString(R.string.jsos_phone_hud_online) else uiString(R.string.jsos_phone_hud_offline), style = t.bodySmall, color = c.text)
            }
        },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                uiString(R.string.jsos_phone_control_room),
                style = t.cardTitle.copy(fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-1.5).sp),
                fontWeight = FontWeight.Bold,
                color = c.text,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { onTab(JsosTab.Settings) }) {
                Icon(JsosIcons.Settings, contentDescription = uiString(R.string.jsos_phone_settings), tint = c.accentInk)
            }
        }
        if (!state.gatewayConfigured) {
            DeckRow(
                label = uiString(R.string.jsos_phone_setup_gateway),
                detail = uiString(R.string.jsos_phone_gateway_address),
                icon = JsosIcons.Settings,
                onClick = { actions.onQuickAction(HomeActions.GATEWAY) },
            )
        }
        GlassesHero(online = state.hudOnline, onOpen = openHud)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(uiString(R.string.jsos_phone_quick_actions), style = t.cardTitle, color = c.text)
            TextButton(onClick = { toolsOpen = true }) {
                Text(uiString(R.string.jsos_phone_all_tools), style = t.bodySmall, color = c.accentInk)
                Icon(JsosIcons.ChevronRight, null, tint = c.accentInk, modifier = Modifier.size(16.dp))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DeckTile(
                state.sessionName, uiString(R.string.jsos_phone_open_chat), JsosIcons.Chat, Modifier.weight(1.12f),
                primary = true, onClick = { actions.onQuickAction(HomeActions.CHAT) },
            )
            DeckTile("Live Talk", uiString(R.string.jsos_phone_speak), JsosIcons.Voice, Modifier.weight(.88f), onClick = actions.onTalk)
        }
        if (extraActions.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                extraActions.take(2).forEachIndexed { index, item ->
                    DeckTile(
                        item.label, null, item.icon, Modifier.weight(if (index == 0) 1.12f else .88f),
                        onClick = { actions.onQuickAction(item.id) },
                    )
                }
                if (extraActions.size == 1) Spacer(Modifier.weight(.88f))
            }
        }
        val gateway = state.liveState.firstOrNull { it.label == "Gateway" }
        if (state.gatewayConfigured) DeckRow(
            label = uiString(R.string.jsos_phone_gateway),
            detail = if (state.gatewayOnline) uiString(R.string.jsos_phone_connected) else gateway?.value ?: uiString(R.string.jsos_phone_offline),
            icon = JsosIcons.Hud,
            onClick = { actions.onQuickAction(HomeActions.GATEWAY) },
        )
        state.latest?.let {
            LatestCard(latest = it, pendingPhotos = state.pendingPhotos, onOpen = actions.onOpenLatest)
        }
        DeckRow(
            label = uiString(R.string.jsos_phone_controls_status),
            detail = if (detailsOpen) uiString(R.string.jsos_phone_collapse) else uiString(R.string.jsos_phone_show),
            icon = JsosIcons.Wave,
            onClick = { detailsOpen = !detailsOpen },
        )
        if (detailsOpen) {
            StatusChipRow(
                listOf(
                    "CORE" to if (state.coreOnline) StatusTone.Ok else StatusTone.Warn,
                    "GATEWAY" to if (state.gatewayOnline) StatusTone.Ok else StatusTone.Warn,
                    "HUD" to if (state.hudOnline) StatusTone.Ok else StatusTone.Warn,
                ),
            )
            LiveStateCard(rows = state.liveState, onDisconnect = actions.onDisconnect)
            GlassesButtonCard(mode = state.glassesMode, state = state.glassesState, onMode = actions.onGlassesMode)
            SessionChipRow(sessions = state.sessions, onSelect = actions.onSelectSession, onNew = actions.onNewSession)
        }
    }

    if (toolsOpen) {
        ModalBottomSheet(onDismissRequest = { toolsOpen = false }, containerColor = c.card) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(uiString(R.string.jsos_phone_tools), style = t.cardTitle, color = c.text)
                DeckRow(uiString(R.string.jsos_phone_take_photo), null, JsosIcons.Camera) {
                    toolsOpen = false
                    actions.onCamera()
                }
                extraActions.forEach { item ->
                    DeckRow(item.label, null, item.icon) {
                        toolsOpen = false
                        actions.onQuickAction(item.id)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeckTile(
    label: String,
    detail: String?,
    icon: ImageVector,
    modifier: Modifier,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    val shape = RoundedCornerShape(15.dp)
    val fg = if (primary) c.onAccent else c.text
    Column(
        modifier
            .heightIn(min = 88.dp)
            .clip(shape)
            .background(if (primary) c.accent else c.cardAlt)
            .border(1.dp, if (primary) c.accent else c.border, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, null, tint = if (primary) fg else c.accentInk, modifier = Modifier.size(19.dp))
        Text(
            label, style = t.cardTitle, color = fg, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
        )
        detail?.let { Text(it, style = t.bodySmall, color = if (primary) fg else c.muted) }
    }
}

@Composable
private fun DeckRow(
    label: String,
    detail: String?,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(c.card).border(1.dp, c.border, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Icon(icon, null, tint = c.accentInk, modifier = Modifier.size(18.dp))
        Text(label, style = t.tile, color = c.text, modifier = Modifier.weight(1f))
        detail?.let {
            Text(
                it,
                style = t.bodySmall,
                color = c.muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        Icon(JsosIcons.ChevronRight, null, tint = c.muted, modifier = Modifier.size(15.dp))
    }
}
