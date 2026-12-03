package com.jsos.design.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Stroke icons on a 24 px grid, 1.7 px line, round caps - the same paths as the design canvas,
 * shared by Core, HUD and Watch. Always tinted at the call site; never emoji, never filled
 * glyph masses (on the glasses a filled shape is a block of light).
 */
object JsosIcons {
    val Home: ImageVector by lazy { stroked("home", "M4 11l8-7 8 7v9H4z", "M10 20v-6h4v6") }
    val Chat: ImageVector by lazy { stroked("chat", "M4 5h16v11H9l-5 4z") }
    val Voice: ImageVector by lazy { stroked("voice", "M4 10v4M8 7v10M12 4v16M16 8v8M20 10v4") }
    val Settings: ImageVector by lazy {
        stroked(
            "settings",
            circle(12f, 12f, 3.2f),
            "M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1",
        )
    }
    val Hud: ImageVector by lazy {
        stroked("hud", circle(7f, 13f, 3.5f), circle(17f, 13f, 3.5f), "M10.5 13h3M3.5 12l1.5-4h14l1.5 4")
    }
    val Code: ImageVector by lazy { stroked("code", "M9 7l-5 5 5 5M15 7l5 5-5 5") }
    val Camera: ImageVector by lazy { stroked("camera", "M4 8h3l2-3h6l2 3h3v11H4z", circle(12f, 13f, 3.2f)) }
    val Mic: ImageVector by lazy { stroked("mic", roundRect(9f, 3f, 6f, 11f, 3f), "M6 11a6 6 0 0 0 12 0M12 17v4") }
    val ArrowUp: ImageVector by lazy { stroked("arrow-up", "M12 19V5m-6 6 6-6 6 6") }
    val Send: ImageVector by lazy { stroked("send", "M4 12l16-8-6 16-3-6z") }
    val Search: ImageVector by lazy { stroked("search", circle(11f, 11f, 6.5f), "M16 16l4.5 4.5") }
    val Power: ImageVector by lazy { stroked("power", "M12 3v9", "M6.3 6.3a8 8 0 1 0 11.4 0") }
    val ChevronRight: ImageVector by lazy { stroked("chevron-right", "M9 6l6 6-6 6") }
    val ChevronDown: ImageVector by lazy { stroked("chevron-down", "M6 9l6 6 6-6") }
    val Check: ImageVector by lazy { stroked("check", "M5 12.5l4.5 4.5L19 7.5") }
    val Eye: ImageVector by lazy {
        stroked("eye", "M2 12c3-4 6.2-6 10-6s7 2 10 6c-3 4-6.2 6-10 6s-7-2-10-6z", circle(12f, 12f, 2.6f))
    }
    val EyeOff: ImageVector by lazy {
        stroked(
            "eye-off",
            "M3 3l18 18",
            "M11 6.05c4-.35 7.67 1.5 11 5.95-.86 1.15-1.85 2.19-2.9 3.05",
            "M5.8 8.2C4.45 9.23 3.2 10.49 2 12c3 4 6.2 6 10 6 1.25 0 2.44-.22 3.58-.64",
        )
    }
    val Plus: ImageVector by lazy { stroked("plus", "M12 5v14M5 12h14") }
    val Watch: ImageVector by lazy { stroked("watch", roundRect(7f, 5f, 10f, 14f, 3f), "M10 2.5h4M10 21.5h4") }
    val Wave: ImageVector by lazy { stroked("wave", "M2 12h4l2-6 3 12 3-9 2 3h6") }
    val Tts: ImageVector by lazy {
        stroked("tts", circle(9f, 9f, 3.5f), "M3 20a6 6 0 0 1 12 0", "M16 8a4 4 0 0 1 0 8M18.5 5.5a7.5 7.5 0 0 1 0 13")
    }
    val List: ImageVector by lazy { stroked("list", "M4 6h16M4 12h16M4 18h10") }
    val Size: ImageVector by lazy { stroked("size", "M4 20V4h16v16zM8 16h8M8 12h5") }
    val More: ImageVector by lazy {
        stroked(
            "more",
            circle(6f, 12f, 1.5f),
            circle(12f, 12f, 1.5f),
            circle(18f, 12f, 1.5f),
        )
    }
    val Photo: ImageVector by lazy { stroked("photo", "M2 16l6-7 4 5 3-3 7 5", circle(18f, 5f, 2f)) }
    val Stop: ImageVector by lazy { stroked("stop", roundRect(6f, 6f, 12f, 12f, 2f)) }

    private fun circle(
        cx: Float,
        cy: Float,
        r: Float,
    ): String = "M${cx - r} $cy a$r $r 0 1 0 ${2 * r} 0 a$r $r 0 1 0 ${-2 * r} 0"

    private fun roundRect(
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        r: Float,
    ): String =
        "M${x + r} $y h${w - 2 * r} a$r $r 0 0 1 $r $r v${h - 2 * r} a$r $r 0 0 1 ${-r} $r h${-(w - 2 * r)} " +
            "a$r $r 0 0 1 ${-r} ${-r} v${-(h - 2 * r)} a$r $r 0 0 1 $r ${-r} z"

    private fun stroked(
        name: String,
        vararg paths: String,
    ): ImageVector =
        ImageVector
            .Builder(
                name = name,
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            ).apply {
                paths.forEach { d ->
                    addPath(
                        pathData = addPathNodes(d),
                        fill = null,
                        stroke = SolidColor(Color.Black),
                        strokeLineWidth = 1.7f,
                        strokeLineCap = StrokeCap.Round,
                        strokeLineJoin = StrokeJoin.Round,
                    )
                }
            }.build()
}
