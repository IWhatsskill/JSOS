package com.jsos.design.phone.screens

import com.jsos.design.localization.uiString
import com.jsos.design.phone.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.components.JsosCard
import com.jsos.design.phone.components.JsosTextField
import com.jsos.design.phone.components.PillButton

data class HudNotificationChoice(val id: String, val label: String)

@Composable
fun HudNotificationChoices(
    apps: List<HudNotificationChoice>?,
    selected: Set<String>,
    preview: Boolean,
    loadFailed: Boolean,
    onSelect: (String, Boolean) -> Unit,
    onPreview: (Boolean) -> Unit,
    onRetry: () -> Unit,
    enabled: Boolean,
    onEnabled: (Boolean) -> Unit,
    access: @Composable () -> Unit,
) {
    var search by rememberSaveable { mutableStateOf("") }
    val matching = remember(apps, search) {
        val filter = search.trim()
        apps.orEmpty().filter { it.label.contains(filter, ignoreCase = true) || it.id.contains(filter, ignoreCase = true) }
    }
    val ambiguous = remember(apps) { apps.orEmpty().groupingBy { it.label }.eachCount().filterValues { it > 1 }.keys }
    val c = JsosPhoneTheme.colors
    val type = JsosPhoneTheme.typography
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item("enabled") {
            NoticeSwitch(uiString(R.string.jsos_phone_app_notices), uiString(R.string.jsos_phone_app_notices_detail), enabled, onEnabled)
        }
        item("access") { access() }
        item("preview") {
            NoticeSwitch(uiString(R.string.jsos_phone_text_preview), uiString(R.string.jsos_phone_text_preview_detail), preview, onPreview)
        }
        item("search") {
            JsosTextField(search, { search = it }, uiString(R.string.jsos_phone_search_apps), placeholder = uiString(R.string.jsos_phone_app_name))
        }
        item("count") {
            Text(
                if (selected.isEmpty()) uiString(R.string.jsos_phone_no_app_selected) else uiString(R.string.jsos_phone_app_count, selected.size),
                Modifier.padding(vertical = 5.dp), color = c.mutedStrong, style = type.bodySmall,
            )
        }
        if (loadFailed || apps == null || matching.isEmpty()) {
            item("status") {
                val status = when {
                    loadFailed -> uiString(R.string.jsos_phone_app_load_failed)
                    apps == null -> uiString(R.string.jsos_phone_apps_loading)
                    search.isNotBlank() -> uiString(R.string.jsos_phone_no_app_matches)
                    else -> uiString(R.string.jsos_phone_no_apps)
                }
                Text(status, color = c.mutedStrong, style = type.bodySmall)
                if (loadFailed) PillButton(uiString(R.string.jsos_phone_retry), onClick = onRetry)
            }
        } else {
            items(matching, key = { "app:" + it.id }) { app ->
                val checked = app.id in selected
                Column {
                    Row(
                        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) { onSelect(app.id, it) }
                            .heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(app.label, color = c.text, style = type.body)
                            if (app.label in ambiguous) Text(app.id, color = c.mutedStrong, style = type.bodySmall)
                        }
                        Checkbox(checked, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = c.accent))
                    }
                    HorizontalDivider(color = c.borderSubtle)
                }
            }
        }
    }
}

@Composable
private fun NoticeSwitch(label: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = JsosPhoneTheme.colors
    val type = JsosPhoneTheme.typography
    JsosCard {
        Row(
            Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange)
                .heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, color = c.text, style = type.button)
                Text(description, color = c.mutedStrong, style = type.bodySmall)
            }
            Switch(checked = checked, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = c.accent))
        }
    }
}
