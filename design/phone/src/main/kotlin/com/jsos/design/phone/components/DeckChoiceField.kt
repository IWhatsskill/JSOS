package com.jsos.design.phone.components

import com.jsos.design.localization.uiString
import com.jsos.design.phone.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import com.jsos.design.phone.JsosPhoneTheme

/** A field backed by the caller's current selection; opening the sheet never changes that selection. */
@Composable
fun DeckChoiceField(
    title: String,
    choices: List<DeckChoice>,
    modifier: Modifier = Modifier,
    placeholder: String = uiString(R.string.jsos_phone_select),
    searchable: Boolean = false,
    onSelect: (String) -> Unit,
) {
    var open by remember(title) { mutableStateOf(false) }
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .widthIn(max = 360.dp)
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(c.cardAlt)
            .border(1.dp, c.border, shape)
            .clickable(role = Role.Button) { open = true }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f, fill = false)) {
            Text(title, style = t.bodySmall, color = c.muted)
            Text(
                choices.firstOrNull { it.selected }?.label ?: placeholder,
                style = t.button,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(JsosIcons.ChevronDown, null, tint = c.accentInk, modifier = Modifier.size(16.dp))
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
