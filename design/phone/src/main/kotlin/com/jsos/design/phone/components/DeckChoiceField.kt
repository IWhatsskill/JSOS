package com.jsos.design.phone.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.uiString
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.R

/** A field backed by the caller's current selection; opening the sheet never changes that selection. */
@Composable
fun DeckChoiceField(
    title: String,
    choices: List<DeckChoice>,
    modifier: Modifier = Modifier,
    placeholder: String = uiString(R.string.jsos_phone_select),
    searchable: Boolean = false,
    icon: androidx.compose.ui.graphics.vector.ImageVector = JsosIcons.Layers,
    onSelect: (String) -> Unit,
) {
    var open by remember(title) { mutableStateOf(false) }
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .clickable(role = Role.Button) { open = true }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.text, modifier = Modifier.size(21.dp))
        Text(title, style = t.body, color = c.text, modifier = Modifier.weight(1f))
        Text(
            choices.firstOrNull { it.selected }?.label ?: placeholder,
            style = t.bodySmall,
            color = c.mutedStrong,
            maxLines = 2,
            modifier = Modifier.weight(.85f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(JsosIcons.ChevronDown, null, tint = c.mutedStrong, modifier = Modifier.size(16.dp))
    }
    if (open) {
        DeckChoiceSheet(
            title = title,
            choices = choices,
            onDismiss = { open = false },
            onSelect = onSelect,
            searchable = searchable,
        )
    }
}

@Composable
fun OptionRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    detail: String? = null,
    checked: Boolean? = null,
    danger: Boolean = false,
    action: (() -> Unit)? = null,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    val ink = if (danger) c.errorInk else c.text
    val target =
        when {
            action == null -> Modifier
            checked == null -> Modifier.clickable(role = Role.Button, onClick = action)
            else -> Modifier.toggleable(checked, role = Role.Switch) { action() }
        }
    Row(
        Modifier
            .fillMaxWidth()
            .then(target)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(22.dp))
        Text(title, Modifier.weight(1f), style = t.body, color = ink)
        if (!detail.isNullOrBlank()) {
            Text(
                detail,
                Modifier.weight(.75f),
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                style = t.bodySmall,
                color = c.mutedStrong,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (checked != null) {
            androidx.compose.material3.Switch(
                checked,
                onCheckedChange = null,
                colors =
                    androidx.compose.material3.SwitchDefaults.colors(
                        checkedThumbColor = c.text,
                        checkedTrackColor = c.accent,
                        uncheckedThumbColor = c.text,
                        uncheckedTrackColor = c.cardDark,
                        uncheckedBorderColor = c.muted,
                    ),
            )
        } else if (action !=
            null
        ) {
            Icon(JsosIcons.ChevronRight, null, tint = c.mutedStrong, modifier = Modifier.size(16.dp))
        }
    }
}
