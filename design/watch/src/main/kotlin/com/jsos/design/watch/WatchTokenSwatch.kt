package com.jsos.design.watch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text

/** Visual inventory of the Watch colour roles on a round face; used by the screenshot test. */
@Composable
fun WatchTokenSwatch(modifier: Modifier = Modifier) {
    val c = JsosWatchTheme.colors
    val entries =
        listOf(
            "surface" to c.surface,
            "raised" to c.surfaceRaised,
            "text" to c.text,
            "muted" to c.muted,
            "disabled" to c.disabled,
            "accent" to c.accent,
            "ok" to c.ok,
            "caution" to c.caution,
            "warn" to c.warn,
            "error" to c.error,
        )
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(c.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 26.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("JSOS Watch", color = c.accent, style = MaterialTheme.typography.titleSmall)
            entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { (name, color) -> Chip(name, color) }
                }
            }
        }
    }
}

@Composable
private fun Chip(
    name: String,
    color: Color,
) {
    val c = JsosWatchTheme.colors
    Row(
        modifier =
            Modifier
                .background(c.surface, RoundedCornerShape(12.dp))
                .border(1.dp, c.border, RoundedCornerShape(12.dp))
                .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(modifier = Modifier.size(10.dp).background(color, CircleShape))
        Text(name, color = c.text, fontSize = 9.sp)
    }
}
