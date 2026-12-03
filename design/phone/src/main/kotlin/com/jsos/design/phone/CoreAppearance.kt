package com.jsos.design.phone

import android.content.Context
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.core.view.WindowCompat

@Composable
fun CoreAppearance(window: Window, content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { context.getSharedPreferences("jsos_appearance", Context.MODE_PRIVATE) }
    var world by remember(prefs) { mutableStateOf(PhoneColorWorld.fromId(prefs.getString("color_world", null))) }
    SideEffect {
        val light = world == PhoneColorWorld.Apricot
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
    JsosPhoneTheme(
        world = world,
        onSelectWorld = { chosen ->
            prefs.edit { putString("color_world", chosen.id) }
            world = chosen
        },
        content = content,
    )
}
