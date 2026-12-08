package com.jsos.design.phone.components

import com.jsos.design.localization.uiString
import com.jsos.design.phone.R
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
    val notReported = uiString(R.string.jsos_phone_not_reported)
    @Composable
    fun count(value: Long?): String = value?.let { uiString(R.string.jsos_phone_tokens, formatTokenCount(it)) } ?: notReported
    val used = when {
        context.usedTokens == null -> notReported
        state.offline -> uiString(R.string.jsos_phone_setting_with_state, count(context.usedTokens), uiString(R.string.jsos_phone_offline))
        context.fresh == false -> uiString(R.string.jsos_phone_setting_with_state, count(context.usedTokens), uiString(R.string.jsos_phone_stale))
        context.fresh == null -> uiString(R.string.jsos_phone_setting_with_state, count(context.usedTokens), uiString(R.string.jsos_phone_unknown_freshness))
        else -> count(context.usedTokens)
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(state.model, style = style, color = textColor)
        Text(uiString(R.string.jsos_phone_model_window, count(context.modelWindow)), style = style, color = textColor)
        Text(uiString(R.string.jsos_phone_session_window, count(context.sessionWindow)), style = style, color = textColor)
        val percent = context.usedPercent(!state.offline)
        Text(uiString(R.string.jsos_phone_used_tokens, used + (percent?.let { " ($it %)" } ?: "")), style = style, color = textColor)
    }
}
