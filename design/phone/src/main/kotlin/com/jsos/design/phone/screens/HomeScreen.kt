package com.jsos.design.phone.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.uiString
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.R
import com.jsos.design.phone.components.Dot
import com.jsos.design.phone.components.GlassesButtonCard
import com.jsos.design.phone.components.JsosScaffold
import com.jsos.design.phone.components.JsosTab
import com.jsos.design.phone.components.LiveStateCard
import com.jsos.design.phone.components.SessionChipRow
import com.jsos.design.phone.components.StatusChipRow
import com.jsos.design.phone.components.StatusTone

/** Connection setup and diagnostics. The drawer owns tool navigation. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    onTab: (JsosTab) -> Unit = {},
    actions: HomeActions = HomeActions(),
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    var detailsOpen by rememberSaveable { mutableStateOf(false) }
    val openHud = { actions.onQuickAction(HomeActions.HUD) }
    JsosScaffold(
        activeTab = JsosTab.Home,
        onTab = onTab,
        subtitle = "JSOS Core",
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
                Text(
                    if (state.hudOnline) {
                        uiString(
                            R.string.jsos_phone_hud_online,
                        )
                    } else {
                        uiString(R.string.jsos_phone_hud_offline)
                    },
                    style = t.bodySmall,
                    color = c.text,
                )
            }
        },
    ) {
        Text(uiString(R.string.jsos_phone_control_room), style = t.brand, color = c.text)
        if (!state.gatewayConfigured) {
            DeckRow(
                label = uiString(R.string.jsos_phone_setup_gateway),
                detail = uiString(R.string.jsos_phone_gateway_address),
                icon = JsosIcons.Link,
                onClick = { actions.onQuickAction(HomeActions.GATEWAY) },
            )
        }
        DeckRow(uiString(R.string.jsos_phone_hud_link), "Rokid", JsosIcons.Hud, openHud)
        DeckRow(uiString(R.string.jsos_phone_open_chat), state.sessionName, JsosIcons.Chat) {
            actions.onQuickAction(HomeActions.CHAT)
        }
        val gateway = state.liveState.firstOrNull { it.label == "Gateway" }
        if (state.gatewayConfigured) {
            DeckRow(
                label = uiString(R.string.jsos_phone_gateway),
                detail =
                    if (state.gatewayOnline) {
                        uiString(R.string.jsos_phone_connected)
                    } else {
                        gateway?.value
                            ?: uiString(R.string.jsos_phone_offline)
                    },
                icon = JsosIcons.Link,
                onClick = { actions.onQuickAction(HomeActions.GATEWAY) },
            )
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
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Icon(icon, null, tint = c.text, modifier = Modifier.size(18.dp))
        Text(label, style = t.body, color = c.text, modifier = Modifier.weight(1f))
        detail?.let {
            Text(
                it,
                style = t.bodySmall,
                color = c.muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
        }
        Icon(JsosIcons.ChevronRight, null, tint = c.muted, modifier = Modifier.size(15.dp))
    }
}
