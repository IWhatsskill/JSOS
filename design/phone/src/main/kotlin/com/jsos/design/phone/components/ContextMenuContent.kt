package com.jsos.design.phone.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.screens.ChatUiState
import com.jsos.design.phone.screens.formatTokenCount

@Composable
fun ContextMenuContent(state: ChatUiState) {
    val context = state.context
    val textColor = JsosPhoneTheme.colors.text
    val style = JsosPhoneTheme.typography.monoMeta
    fun count(value: Long?): String = value?.let { "${formatTokenCount(it)} Token" } ?: "Nicht gemeldet"
    val used = when {
        context.usedTokens == null -> "Nicht gemeldet"
        state.offline -> "${count(context.usedTokens)} · offline"
        context.fresh == false -> "${count(context.usedTokens)} · veraltet"
        context.fresh == null -> "${count(context.usedTokens)} · Aktualität unbekannt"
        else -> count(context.usedTokens)
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(state.model, style = style, color = textColor)
        Text("Modellfenster (Katalog) · ${count(context.modelWindow)}", style = style, color = textColor)
        Text("Aktives Sitzungsfenster · ${count(context.sessionWindow)}", style = style, color = textColor)
        val percent = context.usedPercent(!state.offline)
        Text("Belegte Token · " + used + (percent?.let { " ($it %)" } ?: ""), style = style, color = textColor)
    }
}
