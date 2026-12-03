package com.jsos.design.hud.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.design.hud.JsosHudTheme
import com.jsos.design.hud.screens.HudMenuItem

/**
 * The bottom menu row as JSOS 2.x draws it (`ChatMenuBar`): up to five small outlined boxes,
 * centred, a glyph over a bold label. The selected box only gets a brighter, thicker frame - no
 * fill. 2.x sizes (48 x 25 dp boxes, 7 sp labels) times 1.5 in canvas units.
 */
@Composable
fun HudMenuBar(
    items: List<HudMenuItem>,
    selectedIndex: Int,
) {
    val c = JsosHudTheme.colors
    val t = JsosHudTheme.typography
    val shape = RoundedCornerShape(4.5.dp)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, item ->
            val selected = index == selectedIndex
            val ink = if (selected) c.ink else c.green.copy(alpha = 0.92f)
            Box(
                modifier =
                    Modifier
                        .width(72.dp)
                        .height(37.5.dp)
                        .border(
                            if (selected) 1.35.dp else 0.8.dp,
                            if (selected) c.ink else c.green.copy(alpha = 0.42f),
                            shape,
                        ),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    item.icon?.let { Icon(it, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp)) }
                    Text(
                        item.label,
                        style = t.menu.copy(fontSize = 10.5.sp, lineHeight = 10.5.sp, fontWeight = FontWeight.Bold),
                        color = ink,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
