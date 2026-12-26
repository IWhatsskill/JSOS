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
    val CopyText by lazy {
        stroked(
            "copy",
            roundRect(8f, 8f, 13f, 13f, 3f),
            "M5 16H4Q2 16 2 14V5Q2 2 5 2H14Q16 2 16 5",
        )
    }
    val Quiet by lazy { stroked("quiet", "M20.7 14.3A9 9 0 1 1 9.7 3.3C7.2 10.3 13.7 16.8 20.7 14.3Z") }
    val Speaker by lazy { stroked("speaker", "M3 9h4l5-4v14l-5-4H3Z", "M16 8Q20 12 16 16M19 5Q25 12 19 19") }
    val HangUp by lazy { stroked("hang-up", "M2 14C2 7 22 7 22 14L21 17L16 16L15 13H9L8 16L3 17Z") }
    val Gear by lazy {
        stroked(
            "gear",
            circle(12f, 12f, 3.3f),
            "M10 2h4l.6 2.6 2 .9 2.4-1.3 2.8 3-1.5 2.3.8 1.8 2 .6v3.2l-2.5.7-.9 1.9 1.2 2-2.7 2.4-2.3-1.3-2 .7-.5 2H10l-.6-2.2-2-.9-2.3 1.2-2.6-2.7 1.2-2.1-.9-2-2-.5v-3.5l2.4-.7.8-2-1.1-2L5.5 4l2.3 1.4 1.7-.8Z",
        )
    }
    val Terminal by lazy { stroked("terminal", roundRect(2f, 4f, 20f, 16f, 4f), "M7 9l3 3-3 3m6 0h4") }
    val Brain by lazy {
        stroked(
            "brain",
            "M12 5C11 1 5 2 5 7C1 8 1 14 4 15C3 20 9 23 12 19Z",
            "M12 5C13 1 19 2 19 7C23 8 23 14 20 15C21 20 15 23 12 19Z",
            "M5 7l2 2M19 7l-2 2M4 15l3-1M20 15l-3-1",
        )
    }
    val Spark by lazy { stroked("spark", "M12 2Q13 11 22 12Q13 13 12 22Q11 13 2 12Q11 11 12 2Z") }
    val Bolt by lazy { stroked("bolt", "M14 2L4 14H11L10 22L20 10H13Z") }
    val Link by lazy {
        stroked("link", "M10 13a5 5 0 0 0 7 0l3-3a5 5 0 0 0-7-7l-2 2M14 11a5 5 0 0 0-7 0l-3 3a5 5 0 0 0 7 7l2-2")
    }
    val Menu by lazy { stroked("menu", "M3 8h18M3 16h12") }
    val Compose by lazy {
        stroked(
            "compose",
            "M13 4H5Q3 4 3 6V19Q3 21 5 21H18Q20 21 20 19V11",
            "M9 15l1-4 9-9 3 3-9 9Z",
        )
    }
    val Layers by lazy { stroked("layers", "M2 7L12 2L22 7L12 12Z", "M2 12l10 5 10-5M2 17l10 5 10-5") }
    val Back by lazy { stroked("back", "M20 12H4M11 5l-7 7 7 7") }
    val Orbit by lazy { stroked("orbit", circle(12f, 8f, 5.4f), circle(8.5f, 14f, 5.4f), circle(15.5f, 14f, 5.4f)) }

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
