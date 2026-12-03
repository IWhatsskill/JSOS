package com.jsos.design.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Visual inventory of every Core colour role; used by the screenshot test and design reviews. */
@Composable
fun TokenSwatch(modifier: Modifier = Modifier) {
    val c = JsosPhoneTheme.colors
    val groups =
        listOf(
            "Surfaces" to
                listOf(
                    "screenTop" to c.screenTop,
                    "screenMid" to c.screenMid,
                    "screenBottom" to c.screenBottom,
                    "card" to c.card,
                    "cardAlt" to c.cardAlt,
                    "cardDark" to c.cardDark,
                ),
            "Text" to
                listOf(
                    "text" to c.text,
                    "mutedStrong" to c.mutedStrong,
                    "muted" to c.muted,
                    "disabled" to c.disabled,
                ),
            "Structure" to
                listOf(
                    "accent" to c.accent,
                    "accentInk" to c.accentInk,
                    "accentSoft" to c.accentSoft,
                    "border" to c.border,
                    "borderSubtle" to c.borderSubtle,
                    "scrim" to c.scrim,
                ),
            "Status" to
                listOf(
                    "ok" to c.ok,
                    "okInk" to c.okInk,
                    "okSoft" to c.okSoft,
                    "caution" to c.caution,
                    "cautionInk" to c.cautionInk,
                    "warn" to c.warn,
                    "warnInk" to c.warnInk,
                    "warnSoft" to c.warnSoft,
                    "error" to c.error,
                    "errorInk" to c.errorInk,
                    "errorSoft" to c.errorSoft,
                ),
        )
    Column(
        modifier =
            modifier
                .background(c.screenTop)
                .padding(JsosPhoneSpacing.panelPadding),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("JSOS Core palette", color = c.text, style = MaterialTheme.typography.titleMedium)
        groups.forEach { (title, entries) ->
            Text(title.uppercase(), color = c.accentInk, style = MaterialTheme.typography.labelSmall)
            entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { (name, color) -> SwatchChip(name, color, Modifier.weight(1f)) }
                    if (pair.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SwatchChip(
    name: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val c = JsosPhoneTheme.colors
    Row(
        modifier =
            modifier
                .background(c.card, RoundedCornerShape(10.dp))
                .border(1.dp, c.borderSubtle, RoundedCornerShape(10.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(22.dp)
                    .background(color, RoundedCornerShape(6.dp))
                    .border(1.dp, c.border, RoundedCornerShape(6.dp)),
        )
        Text(name, color = c.text, style = MaterialTheme.typography.bodySmall)
    }
}
