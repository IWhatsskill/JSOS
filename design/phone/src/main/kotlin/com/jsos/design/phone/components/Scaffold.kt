package com.jsos.design.phone.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.uiString
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.R
import com.jsos.design.phone.phoneScene

/** Supplied by the phone shell to built-in and dynamically registered screens. */
val LocalCoreMenu = staticCompositionLocalOf<(() -> Unit)?> { null }

enum class JsosTab(
    val labelRes: Int,
) {
    Home(R.string.jsos_phone_control_room),
    Chat(R.string.jsos_phone_chat),
    Voice(R.string.jsos_phone_voice),
    Settings(R.string.jsos_phone_settings),
    ;

    val icon: ImageVector
        get() =
            when (this) {
                Home -> JsosIcons.Home
                Chat -> JsosIcons.Chat
                Voice -> JsosIcons.Voice
                Settings -> JsosIcons.Gear
            }
}

/**
 * Screen frame of JSOS Core: gradient ground under the system bars, header, content column,
 * bottom tabs. The content scrolls unless a screen manages its own feed ([scroll] = false).
 */
@Composable
fun JsosScaffold(
    activeTab: JsosTab,
    onTab: (JsosTab) -> Unit,
    subtitle: String,
    headerTrailing: @Composable () -> Unit = {},
    footer: @Composable (() -> Unit)? = null,
    scroll: Boolean = true,
    headerTitle: (@Composable () -> Unit)? = null,
    showTabs: Boolean = false,
    readingBackground: androidx.compose.ui.graphics.Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .then(
                    if (readingBackground ==
                        null
                    ) {
                        Modifier.phoneScene()
                    } else {
                        Modifier.background(readingBackground)
                    },
                ).windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        JsosHeader(
            subtitle = subtitle,
            trailing = headerTrailing,
            titleContent = headerTitle,
            compact =
                readingBackground != null,
        )
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
        footer?.invoke()
        if (showTabs) JsosBottomTabs(active = activeTab, onTab = onTab)
    }
}

@Composable
fun JsosHeader(
    subtitle: String,
    trailing: @Composable () -> Unit = {},
    titleContent: (@Composable () -> Unit)? = null,
    compact: Boolean = false,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val openMenu = LocalCoreMenu.current
        if (openMenu != null) {
            androidx.compose.material3.IconButton(onClick = openMenu) {
                Icon(
                    JsosIcons.Menu,
                    uiString(R.string.jsos_phone_open_sidebar),
                    tint = c.text,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            if (titleContent != null) {
                titleContent()
            } else {
                Text(
                    subtitle.ifBlank {
                        "JSOS"
                    },
                    style = t.cardTitle,
                    color = c.text,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

/** Current session in the header; tapping it opens the session picker. */
@Composable
fun SessionPill(
    name: String,
    online: Boolean,
    onClick: () -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    Row(
        modifier =
            Modifier
                .defaultMinSize(minHeight = 44.dp)
                .background(c.card, CircleShape)
                .border(1.dp, c.border, CircleShape)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Dot(if (online) c.ok else c.warn)
        Text(name, style = JsosPhoneTheme.typography.button.copy(letterSpacing = 0.sp), color = c.accentInk)
        Icon(JsosIcons.ChevronDown, contentDescription = null, tint = c.accentInk, modifier = Modifier.size(14.dp))
    }
}

@Composable
fun HeaderIconButton(
    icon: ImageVector,
    active: Boolean = false,
    onClick: () -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier =
            Modifier
                .size(44.dp)
                .background(c.card, shape)
                .border(1.dp, if (active) c.ok else c.border, shape)
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (active) c.ok else c.accent, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun JsosBottomTabs(
    active: JsosTab,
    onTab: (JsosTab) -> Unit,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(c.screenBottom)
                .drawBehind { drawLine(c.borderSubtle, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        JsosTab.entries.forEach { tab ->
            val selected = tab == active
            Column(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = 72.dp, minHeight = 48.dp)
                        .background(
                            if (selected) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent,
                            RoundedCornerShape(14.dp),
                        ).clickable { onTab(tab) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Icon(
                    tab.icon,
                    contentDescription = uiString(tab.labelRes),
                    tint = if (selected) c.accent else c.muted,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    uiString(tab.labelRes),
                    style = if (selected) t.tab.copy(fontWeight = FontWeight.SemiBold) else t.tab,
                    color = if (selected) c.accentInk else c.muted,
                )
            }
        }
    }
}

@Composable
fun ConversationMenu(
    transferLabel: String,
    transfer: () -> Unit,
    close: () -> Unit,
) {
    val opened = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Box {
        androidx.compose.material3.IconButton(onClick = { opened.value = true }) {
            Icon(JsosIcons.More, uiString(R.string.jsos_phone_chat_actions), tint = JsosPhoneTheme.colors.text)
        }
        androidx.compose.material3.DropdownMenu(expanded = opened.value, onDismissRequest = { opened.value = false }) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(transferLabel) },
                onClick = {
                    opened.value = false
                    transfer()
                },
            )
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(uiString(R.string.jsos_phone_close)) },
                onClick = {
                    opened.value = false
                    close()
                },
            )
        }
    }
}
