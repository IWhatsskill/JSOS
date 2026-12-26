package com.jsos.design.hud.render

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.PathParser

/** Single-colour outlines, designed on a common 24-unit grid for the glasses' waveguide. */
internal object RokidLauncherGlyphs {
    private val paths = mapOf(
        "quiet" to "M20.7 14.3A9 9 0 1 1 9.7 3.3C7.2 10.3 13.7 16.8 20.7 14.3Z",
        "chat" to "M5 4h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-7l-6 4v-4H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z M7 9h10 M7 12.5h6",
        "camera" to "M3 7h4l2-3h6l2 3h4v12H3z M16 12.5a4 4 0 1 1-8 0 4 4 0 1 1 8 0z",
        "photo-analysis" to "M3 7h4l2-3h6l2 3h4v12H3z M8 13h8 M12 9v8",
        "terminal" to "M4 4h16a1.5 1.5 0 0 1 1.5 1.5v13a1.5 1.5 0 0 1-1.5 1.5H4a1.5 1.5 0 0 1-1.5-1.5v-13A1.5 1.5 0 0 1 4 4z M6 9l3 3-3 3 M12 15h5",
        "brain" to "M11.5 5c-1.5-3-5.8-2.2-6 1.3C2.4 7 2 10.6 3.8 12.3c-1.7 2.8-.3 5.7 2.4 6.1.6 3 4.5 3.4 5.3.8z M12.5 5c1.5-3 5.8-2.2 6 1.3 3.1.7 3.5 4.3 1.7 6-1.8-.3-2.6.1-3.3 1.4 M20.2 12.3c1.7 2.8.3 5.7-2.4 6.1-.6 3-4.5 3.4-5.3.8z M6 8.5c2 .2 3 1.1 3.1 3 M6.2 18.3l1.4-2.6 M16.4 7.7l-1.5 2",
        "sparkle" to "M10 3c1.1 5.6 3.4 7.9 8.5 9-5.1 1.2-7.4 3.5-8.5 9-1.2-5.5-3.5-7.8-8.5-9 5-1.1 7.3-3.4 8.5-9z M19 2l1 3 2.7 1-2.7 1-1 2.8L18 7l-2.6-1L18 5z",
        "vision" to "M2 12c2.4-4.2 6-6.5 10-6.5s7.6 2.3 10 6.5c-2.4 4.2-6 6.5-10 6.5S4.4 16.2 2 12z M15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0z",
        "mic" to "M9 6a3 3 0 1 1 6 0v5a3 3 0 1 1-6 0z M5.5 10.5v.7a6.5 6.5 0 0 0 13 0v-.7 M12 18v3 M8.5 21h7",
        "ar-tools" to "M3 9l2-3h14l2 3 .5 7a2 2 0 0 1-2 2h-4l-2.5-3h-2l-2.5 3h-4a2 2 0 0 1-2-2z M6 10h3 M15 10h3",
        "text-size" to "M2.5 6.5h12 M8.5 6.5V19 M5.5 19h6 M14.5 11h7 M18 11v8",
        "ring" to "M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0z M16.5 12a4.5 4.5 0 1 1-9 0 4.5 4.5 0 1 1 9 0z",
        "settings" to "M3 7h7 M14 7h7 M3 17h12 M19 17h2 M14 7a2 2 0 1 1-4 0 2 2 0 1 1 4 0z M19 17a2 2 0 1 1-4 0 2 2 0 1 1 4 0z",
        "commands" to "M8 3H6a3 3 0 0 0 0 6h12a3 3 0 1 0-3-3v12a3 3 0 1 0 3-3H6a3 3 0 1 0 3 3V6a3 3 0 0 0-1-3z",
        "sessions" to "M4 5h.3 M9 5h11 M4 12h.3 M9 12h11 M4 19h.3 M9 19h11",
        "exit" to "M12 3H5v18h7 M10 12h11 M17 8l4 4-4 4",
        "metrics" to "M2 13h5l3-7 4 13 3-8 2 2h3",
        "pin" to "M9 3h6 M10 3v7l-3 3v2h10v-2l-3-3V3 M12 15v6",
        "home" to "M2.5 11l9.5-8 9.5 8 M5 10v10h5v-6h4v6h5V10",
        "apps" to "M8 6.5a1.5 1.5 0 1 1-3 0 1.5 1.5 0 1 1 3 0z M19 6.5a1.5 1.5 0 1 1-3 0 1.5 1.5 0 1 1 3 0z M8 17.5a1.5 1.5 0 1 1-3 0 1.5 1.5 0 1 1 3 0z M19 17.5a1.5 1.5 0 1 1-3 0 1.5 1.5 0 1 1 3 0z",
        "stop" to "M5 5h14v14H5z",
        "photo" to "M3 4h18v16H3z M4 17l5-6 4 4 3-3 5 5 M17 8a1 1 0 1 1-2 0 1 1 0 1 1 2 0z",
        "voice" to "M2 10v4 M7 6v12 M12 3v18 M17 8v8 M22 10v4",
        "back" to "M10 4l-8 8 8 8 M3 12h17",
        "more" to "M3 12h1 M11.5 12h1 M20 12h1",
        "generic" to "M12 2.5l8.4 4.8V17l-8.4 4.6L3.6 17V7.3z M3.8 7.3L12 12l8.2-4.7 M12 12v9.1",
    ).mapValues { (_, data) -> PathParser().parsePathString(data).toPath() }

    fun path(icon: String): Path {
        val key = when (icon) {
            "code" -> "terminal"
            "box" -> "brain"
            "eye" -> "vision"
            "sparkles" -> "sparkle"
            "size" -> "text-size"
            "list" -> "sessions"
            "hud" -> "ar-tools"
            "tts", "wave" -> "voice"
            else -> icon
        }
        return paths[key] ?: paths.getValue("generic")
    }
}
