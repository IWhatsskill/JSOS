package com.jsos.design.phone.components

import com.jsos.design.localization.uiString
import com.jsos.design.phone.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.phone.JsosPhoneTheme

data class DeckChoice(
    val id: String,
    val label: String,
    val detail: String = "",
    val group: String = "",
    val selected: Boolean = false,
    val hidden: Boolean = false,
    val enabled: Boolean = true,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckChoiceSheet(
    title: String,
    choices: List<DeckChoice>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    searchable: Boolean = false,
    onVisibility: ((String, Boolean) -> Unit)? = null,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    var query by remember(title) { mutableStateOf("") }
    var reveal by remember(title) { mutableStateOf(false) }
    val sections = remember(choices, query, reveal) {
        choices.filter { row ->
            (reveal || !row.hidden) && (query.isBlank() || listOf(row.label, row.detail, row.group).any { it.contains(query.trim(), ignoreCase = true) })
        }.groupBy { it.group }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.card,
        contentColor = c.text,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = t.brand, color = c.text, modifier = Modifier.weight(1f))
                Text(uiString(R.string.jsos_phone_close), color = c.accentInk, modifier = Modifier.clickable(onClick = onDismiss).padding(10.dp))
            }
            if (searchable) {
                JsosTextField(query, { query = it }, label = uiString(R.string.jsos_phone_search), placeholder = uiString(R.string.jsos_phone_search_list))
            }
            if (onVisibility != null && (reveal || choices.any { it.hidden })) {
                Text(
                    if (reveal) uiString(R.string.jsos_phone_hide_hidden) else uiString(R.string.jsos_phone_show_hidden),
                    style = t.bodySmall,
                    color = c.accentInk,
                    modifier = Modifier.clickable { reveal = !reveal }.padding(vertical = 8.dp),
                )
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                if (sections.isEmpty()) item {
                    Text(uiString(R.string.jsos_phone_no_matches), style = t.bodySmall, color = c.muted, modifier = Modifier.padding(vertical = 14.dp))
                }
                sections.forEach { (group, rows) ->
                    if (group.isNotEmpty()) item(key = "group:$group") {
                        Text(group, style = t.monoLabel, color = c.accentInk, modifier = Modifier.padding(top = 12.dp, bottom = 3.dp))
                    }
                    items(rows, key = { "choice:${it.id}" }) { row ->
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                                    .clickable(enabled = row.enabled && !row.hidden) { onDismiss(); onSelect(row.id) }
                                    .padding(horizontal = 6.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(row.label, style = t.body, color = if (row.hidden || !row.enabled) c.muted else c.text)
                                    if (row.detail.isNotBlank()) Text(row.detail, style = t.bodySmall, color = c.muted)
                                }
                                if (row.selected) Icon(JsosIcons.Check, uiString(R.string.jsos_phone_selected), tint = c.accentInk, modifier = Modifier.size(19.dp))
                            }
                            if (onVisibility != null && (!row.selected || row.hidden)) {
                                IconButton(onClick = { onVisibility(row.id, !row.hidden) }) {
                                    Icon(
                                        if (row.hidden) JsosIcons.EyeOff else JsosIcons.Eye,
                                        if (row.hidden) uiString(R.string.jsos_phone_show_item, row.label) else uiString(R.string.jsos_phone_hide_item, row.label),
                                        tint = c.muted, modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
