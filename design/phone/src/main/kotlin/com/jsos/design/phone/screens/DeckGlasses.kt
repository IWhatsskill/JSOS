package com.jsos.design.phone.screens

import com.jsos.design.localization.uiString
import com.jsos.design.phone.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.PhoneColorWorld

private data class HeroPalette(
    val gradient: List<Color>,
    val ink: Color,
    val frame: Color,
    val frameEdge: Color,
    val leftLens: Color,
    val rightLens: Color,
)

private val AuroraHero =
    HeroPalette(
        listOf(Color(0xFFE1FAFF), Color(0xFF7EF6ED), Color(0xFF74CAFF), Color(0xFFAD99FC)),
        Color(0xFF111B43), Color(0xFF20325B), Color(0xFF42669F), Color(0xFF738BF0), Color(0xFF5CD9E3),
    )

private val ApricotHero =
    HeroPalette(
        listOf(Color(0xFFFFE9BF), Color(0xFFFFD6B0), Color(0xFFFFBCAC), Color(0xFFEEB3CD)),
        Color(0xFF341833), Color(0xFF492A42), Color(0xFF775067), Color(0xFFE0A1A1), Color(0xFFCA8CA6),
    )

private val CobaltHero =
    HeroPalette(
        listOf(Color(0xFF1F349D), Color(0xFF3B55D9), Color(0xFF5068EE)),
        Color(0xFFFFFEF0), Color(0xFF101C56), Color(0xFF899DF7), Color(0xFFCAD1FF), Color(0xFFA4BCFC),
    )

private val AbsolutelyHero =
    HeroPalette(
        listOf(Color(0xFF232320), Color(0xFF232320)),
        Color(0xFFE4DFD4), Color(0xFFB8926A), Color(0xFFD97757), Color(0xFF413832), Color(0xFF332D28),
    )

@Composable
internal fun GlassesHero(online: Boolean, onOpen: () -> Unit) {
    val world = JsosPhoneTheme.world
    val palette =
        when (world) {
            PhoneColorWorld.Aurora -> AuroraHero
            PhoneColorWorld.Apricot -> ApricotHero
            PhoneColorWorld.Cobalt -> CobaltHero
            PhoneColorWorld.Absolutely -> AbsolutelyHero
        }
    val shape = RoundedCornerShape(18.dp)
    val t = JsosPhoneTheme.typography
    val frame = remember(palette) { makeGlassesVector(palette) }
    Box(
        Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(palette.gradient))
            .border(1.dp, palette.ink.copy(alpha = 0.18f), shape)
            .clickable(role = Role.Button, onClick = onOpen),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            when (world) {
                PhoneColorWorld.Aurora -> {
                    val topLeft = Offset(w * .47f, h * .72f)
                    val arcSize = Size(w * 1.24f, h * .98f)
                    drawOval(Color(0xFFAB91FA).copy(alpha = .46f), topLeft, arcSize, style = Stroke(h * .14f))
                    drawOval(Color.White.copy(alpha = .68f), topLeft, arcSize, style = Stroke(h * .035f))
                }
                PhoneColorWorld.Apricot -> {
                    drawCircle(Color(0xFFFFD592), h * .31f, Offset(w * .8f, h * .27f))
                    drawCircle(Color(0xFFFFF8CD), h * .20f, Offset(w * .8f, h * .27f))
                    drawOval(Color(0xFFFD9D8B), Offset(w * .4f, h * .65f), Size(w, h))
                    drawOval(Color(0xFFD9687E), Offset(w * .68f, h * .81f), Size(w * .72f, h * .65f))
                }
                PhoneColorWorld.Absolutely -> Unit // The reference uses a flat warm surface.
                PhoneColorWorld.Cobalt -> {
                    listOf(Color(0xFF7994FF), Color(0xFFBAC9FF), Color(0xFFE7FF77)).forEachIndexed { index, color ->
                        val x = w * (.50f + index * .12f)
                        drawLine(color, Offset(x, h), Offset(x + h, 0f), h * .05f)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 154.dp).padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(uiString(R.string.jsos_phone_glasses_connection), style = t.bodySmall, color = palette.ink)
                Text(
                    "Rokid HUD",
                    style = t.cardTitle.copy(fontSize = 27.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold),
                    color = palette.ink,
                )
                val colors = JsosPhoneTheme.colors
                val statusInk = when {
                    world == PhoneColorWorld.Absolutely -> if (online) colors.okInk else colors.warnInk
                    online -> Color(0xFF154A37)
                    else -> Color(0xFF602F21)
                }
                val statusFill = when {
                    world == PhoneColorWorld.Absolutely -> if (online) colors.okSoft else colors.warnSoft
                    online -> Color(0xFFE8FFF3)
                    else -> Color(0xFFFFECD9)
                }
                Row(
                    Modifier.background(statusFill, CircleShape)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(Modifier.size(6.dp).background(statusInk, CircleShape))
                    Text(if (online) uiString(R.string.jsos_phone_online) else uiString(R.string.jsos_phone_offline), style = t.bodySmall, color = statusInk)
                }
                Row(
                    Modifier.padding(top = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(uiString(R.string.jsos_phone_hud_link), style = t.button, color = palette.ink)
                    Icon(JsosIcons.ChevronRight, null, tint = palette.ink, modifier = Modifier.size(14.dp))
                }
            }
            Image(
                imageVector = frame,
                contentDescription = null,
                modifier = Modifier.weight(1.05f).aspectRatio(270f / 146f).rotate(-9f),
            )
        }
    }
}

/** Scalable drawing of the frame used on the Deck mockup. Stroke and lens colours follow the selected world. */
private fun makeGlassesVector(ink: HeroPalette): ImageVector {
    val vector = ImageVector.Builder("DeckGlasses", 270.dp, 146.dp, 270f, 146f)
    fun path(d: String, fill: Color? = null, stroke: Color? = null, width: Float = 0f) {
        vector.addPath(
            pathData = addPathNodes(d),
            fill = fill?.let { SolidColor(it) },
            stroke = stroke?.let { SolidColor(it) },
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    path("M22 56L112 24Q119 22 126 27L139 34M236 62L171 17Q166 13 158 15L145 18", stroke = ink.frameEdge, width = 8f)
    path("M21 54L111 22Q118 20 126 25L138 32M236 59L172 15Q165 10 157 13L145 16", stroke = ink.frame, width = 3.2f)
    path(
        "M17 53Q55 44 97 55Q114 59 125 59Q141 56 160 60Q195 62 237 72L239 82L231 82Q222 110 208 115" +
            "Q185 121 152 108Q143 105 137 87Q132 76 121 76Q111 75 106 86Q97 105 77 103L54 99Q35 96 26 78L23 68L16 65Z",
        fill = ink.frame,
    )
    path("M33 59Q63 53 89 60Q102 63 102 70Q100 88 87 95Q71 102 50 91Q36 84 33 70Z", ink.leftLens, ink.frame, 2f)
    path(
        "M146 67Q173 65 220 77Q225 80 222 86Q215 104 204 108Q184 114 160 102Q150 96 144 77Q142 69 146 67Z",
        ink.rightLens, ink.frame, 2f,
    )
    path("M38 61C53 56 69 57 84 60M151 69C174 68 199 75 213 77", stroke = Color(0xFFFFFAF0), width = 2f)
    path("M36 50C71 45 93 55 113 58M160 59C186 60 214 66 232 71", stroke = ink.frameEdge, width = 1.8f)
    path("M30 58a3 3 0 1 1-6 0a3 3 0 1 1 6 0", stroke = Color.White, width = 1.7f)
    return vector.build()
}
