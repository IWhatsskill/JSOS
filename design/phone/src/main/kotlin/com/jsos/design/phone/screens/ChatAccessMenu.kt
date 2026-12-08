package com.jsos.design.phone.screens

import com.jsos.design.localization.uiString
import com.jsos.design.phone.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.phone.JsosPhoneTheme
import kotlinx.coroutines.delay

private enum class AccessOption(val wire: String?, val titleRes: Int, val detailRes: Int, private val mark: String) {
    Default(null, R.string.jsos_phone_agent_default, R.string.jsos_phone_agent_default_detail, "M8.8 11.6l2.2 2.2 4.5-4.7"),
    ReadOnly("read-only", R.string.jsos_phone_read_only, R.string.jsos_phone_read_only_detail, "M8.7 10.1h6.6M8.7 13h4.2"),
    Guarded("guarded", R.string.jsos_phone_ask_me, R.string.jsos_phone_ask_detail, "M10 9.5a2 2 0 0 1 4 .3c0 1.4-2 1.6-2 3M12 15v.1"),
    Workspace("workspace", R.string.jsos_phone_auto_review, R.string.jsos_phone_auto_review_detail, "M12 7.8l1.2 2.9 2.9 1.2-2.9 1.2L12 16l-1.2-2.9L8 11.9l2.8-1.2z"),
    Full("full", R.string.jsos_phone_full_access, R.string.jsos_phone_full_access_detail, "M9 10V9a3 3 0 0 1 5.2-2M9 10.6h6v5H9z");

    val icon by lazy {
        accessIcon(name, "M12 2.5c2.4 1.8 5 2.7 8 3.1v5.3c0 4.5-3.1 8.3-8 10.6-4.9-2.3-8-6.1-8-10.6V5.6c3-.4 5.6-1.3 8-3.1z", mark)
    }
}

private fun accessIcon(name: String, vararg paths: String): ImageVector {
    val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    for (path in paths) {
        builder.addPath(
            pathData = addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
    }
    return builder.build()
}

private val accessLock by lazy { accessIcon("Gesperrt", "M6 10h12v10H6z", "M8.5 10V7a3.5 3.5 0 0 1 7 0v3M12 14v2") }

@Composable
internal fun ChatAccessState.composerLabel(): String {
    if (busy || pending) return uiString(R.string.jsos_phone_waiting_gateway)
    if (sessionId == null) return uiString(R.string.jsos_phone_not_available)
    val mode = selected ?: agentDefault
    return uiString(AccessOption.entries.firstOrNull { it.wire == mode }?.titleRes ?: R.string.jsos_phone_not_available)
}

@Composable
internal fun ChatAccessMenu(
    access: ChatAccessState,
    reload: () -> Unit,
    select: (ChatAccessState, String?) -> Unit,
    dismiss: () -> Unit,
) {
    val colors = JsosPhoneTheme.colors
    val known = access.sessionId != null
    val available = known && access.canChange && !access.busy && !access.pending
    val summary = when {
        access.busy -> uiString(R.string.jsos_phone_waiting_gateway)
        access.problem != null -> access.problem
        access.pending -> uiString(R.string.jsos_phone_applying_change)
        !known -> uiString(R.string.jsos_phone_unavailable_session)
        !access.canChange -> uiString(R.string.jsos_phone_access_view_only)
        else -> null
    }
    LaunchedEffect(access.sessionId, access.pending, access.busy) {
        if (access.pending && !access.busy) {
            delay(1500)
            reload()
        }
    }
    val windowWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    DropdownMenu(
        expanded = true, onDismissRequest = dismiss, containerColor = composerSurface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.width((windowWidth - 24.dp).coerceIn(1.dp, 416.dp)).heightIn(max = 440.dp),
    ) {
        Text(
            uiString(R.string.jsos_phone_access), Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
            color = colors.mutedStrong, fontFamily = ChatFont, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
        )
        if (summary != null) {
            Text(
                summary, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 5.dp),
                color = colors.mutedStrong, style = JsosPhoneTheme.typography.bodySmall,
            )
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 5.dp).selectableGroup()) {
            for (option in AccessOption.entries) {
                val selected = known && option.wire == access.selected
                val adminLocked = option == AccessOption.Full && !access.canSelectFull
                AccessChoiceRow(
                    option = option, selected = selected, enabled = available && !adminLocked,
                    agentDefault = option.wire != null && option.wire == access.agentDefault,
                    fullAccess = (option.wire ?: access.agentDefault) == "full",
                    locked = adminLocked && access.canChange, pending = selected && access.pending,
                    onClick = { if (selected) dismiss() else select(access, option.wire) },
                )
            }
        }
        if (!access.busy && (access.problem != null || !known)) {
            HorizontalDivider()
            DropdownMenuItem(text = { Text(uiString(R.string.jsos_phone_retry)) }, onClick = reload)
        }
    }
}

@Composable
private fun AccessChoiceRow(
    option: AccessOption, selected: Boolean, enabled: Boolean, agentDefault: Boolean,
    fullAccess: Boolean, locked: Boolean, pending: Boolean, onClick: () -> Unit,
) {
    val colors = JsosPhoneTheme.colors
    val titleColor = when {
        selected && fullAccess -> colors.accentInk
        locked -> colors.mutedStrong
        else -> colors.text
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
            .background(if (selected) colors.text.copy(alpha = .085f) else Color.Transparent)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 53.dp).padding(horizontal = 11.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val iconColor = if (fullAccess && !locked) colors.accentInk else colors.mutedStrong
        Icon(option.icon, null, Modifier.size(19.dp), tint = iconColor)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    uiString(option.titleRes), Modifier.weight(1f, fill = false), color = titleColor, fontFamily = ChatFont,
                    fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 19.sp,
                )
                if (agentDefault) {
                    Text(
                        uiString(R.string.jsos_phone_default), Modifier.background(colors.text.copy(alpha = .09f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                        color = colors.mutedStrong, fontFamily = ChatFont, fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp, lineHeight = 12.sp,
                    )
                }
            }
            Text(
                if (locked) uiString(R.string.jsos_phone_gateway_admin_only) else uiString(option.detailRes),
                color = colors.mutedStrong, fontFamily = ChatFont, fontSize = 12.sp, lineHeight = 16.sp,
            )
        }
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            when {
                pending -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = colors.accentInk)
                selected -> Icon(JsosIcons.Check, null, Modifier.size(18.dp), tint = colors.accentInk)
                locked -> Icon(accessLock, null, Modifier.size(15.dp), tint = colors.mutedStrong)
                else -> Unit
            }
        }
    }
}
