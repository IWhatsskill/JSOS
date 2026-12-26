package com.jsos.design.phone.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.uiString
import com.jsos.design.phone.JsosPhoneSpacing
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.R
import com.jsos.design.phone.screens.Author
import com.jsos.design.phone.screens.ChatMessage
import com.jsos.design.phone.screens.MessageKind
import com.jsos.design.phone.screens.ModelChoice
import com.jsos.design.phone.screens.SessionChoice

/** Header-like row for the active session or model with a mono label and a trailing control. */
@Composable
fun ContextRow(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    value: String,
    trailing: @Composable () -> Unit = {},
    onClick: () -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    val shape = RoundedCornerShape(JsosPhoneSpacing.panelRadius)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .background(c.card, shape)
                .border(1.dp, c.border, shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
        Text(label, style = t.monoLabel.copy(fontSize = t.monoMeta.fontSize), color = c.muted)
        Text(
            value,
            style = t.monoTitle.copy(fontSize = t.primaryButton.fontSize),
            color = c.text,
            modifier = Modifier.weight(1f),
        )
        trailing()
        Icon(JsosIcons.ChevronDown, contentDescription = null, tint = c.muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun ReadyChip(
    label: String = uiString(R.string.jsos_phone_ready),
    tone: StatusTone = StatusTone.Ok,
) {
    val c = JsosPhoneTheme.colors
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier =
            Modifier
                .softFill(tone.soft(c), c.card, shape)
                .border(1.dp, tone.dot(c), shape)
                .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            label,
            style =
                JsosPhoneTheme.typography.monoMeta.copy(
                    letterSpacing = JsosPhoneTheme.typography.button.letterSpacing,
                ),
            color = tone.ink(c),
        )
    }
}

@Composable
fun MessageBubble(
    message: ChatMessage,
    conversation: Boolean = false,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    val shape = RoundedCornerShape(JsosPhoneSpacing.bubbleRadius)
    val inset = 26.dp
    val outer =
        when {
            conversation && message.author == Author.Assistant -> Modifier.padding(end = 14.dp)
            conversation -> Modifier.padding(start = 36.dp).background(c.accentSoft, shape)
            message.streaming ->
                Modifier
                    .padding(end = inset)
                    .background(c.accentSoft, RoundedCornerShape(JsosPhoneSpacing.bubbleRadius + 3.dp))
                    .padding(3.dp)
                    .background(c.card, shape)
                    .border(1.dp, c.accent, shape)
            message.author == Author.You ->
                Modifier
                    .padding(
                        start = inset,
                    ).background(c.cardAlt, shape)
                    .border(1.dp, c.border, shape)
            else -> Modifier.padding(end = inset).background(c.card, shape).border(1.dp, c.borderSubtle, shape)
        }
    Column(
        modifier = outer.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!conversation ||
                message.author == Author.Assistant
            ) {
                Text(message.label, style = t.monoLabel, color = c.accentInk)
            }
            if (message.streaming) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Dot(c.accent, 7.dp)
                    Text(uiString(R.string.jsos_phone_streaming), style = t.monoLabel, color = c.accentInk)
                }
            }
        }
        // Long-press selects and copies, as in 2.x.
        SelectionContainer {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (message.kind == MessageKind.Confirmation) {
                    Icon(JsosIcons.Check, contentDescription = null, tint = c.ok, modifier = Modifier.size(16.dp))
                }
                if (message.kind == MessageKind.Command) {
                    Text(message.text, style = t.monoBody, color = c.text, modifier = Modifier.weight(1f, fill = false))
                } else {
                    Text(
                        MarkdownLite.render(message.text, mono = t.monoBody.fontFamily ?: FontFamily.Monospace),
                        style = if (conversation) t.body else t.bodySmall,
                        color = c.text,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (message.streaming) {
                    Box(modifier = Modifier.width(7.dp).height(14.dp).background(c.accent))
                }
            }
        }
    }
}

@Composable
fun FeedLabel(text: String = uiString(R.string.jsos_phone_live_feed)) {
    Text(
        text,
        style =
            JsosPhoneTheme.typography.monoChip.copy(
                letterSpacing = JsosPhoneTheme.typography.sectionLabel.letterSpacing,
            ),
        color = JsosPhoneTheme.colors.accentInk,
    )
}

/** "Load older" hint above the feed; [count] is shown when Core knows it. 44 dp tap target. */
@Composable
fun OlderMessagesHint(
    count: Int? = null,
    onClick: () -> Unit = {},
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 44.dp)
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (count !=
                null
            ) {
                uiString(R.string.jsos_phone_older_count, count)
            } else {
                uiString(R.string.jsos_phone_older_messages)
            },
            style = JsosPhoneTheme.typography.monoHint,
            color = JsosPhoneTheme.colors.disabled,
            textAlign = TextAlign.Center,
        )
    }
}

/** Message field with camera, mic and send. Editable when [onTextChange] is wired. */
@Composable
fun ComposerBar(
    text: String,
    onTextChange: (String) -> Unit = {},
    onCamera: (() -> Unit)? = null,
    onMic: (() -> Unit)? = null,
    onSend: () -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    val field = RoundedCornerShape(26.dp)
    val button = RoundedCornerShape(24.dp)
    val style = t.primaryButton.copy(fontWeight = FontWeight.Normal, letterSpacing = t.body.letterSpacing)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 12.dp,
                    vertical = 8.dp,
                ).background(c.card, field)
                .padding(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicTextField(
            value = text,
            onValueChange = onTextChange,
            modifier =
                Modifier
                    .weight(1f)
                    .background(c.card, field),
            textStyle = style.copy(color = c.text),
            cursorBrush = SolidColor(c.accent),
            maxLines = 4,
            decorationBox = { inner ->
                Box(
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (text.isEmpty()) Text(uiString(R.string.jsos_phone_type_message), style = style, color = c.muted)
                    inner()
                }
            },
        )
        onCamera?.let { ComposerButton(JsosIcons.Plus, it) }
        onMic?.let { ComposerButton(JsosIcons.Mic, it) }
        Box(
            modifier = Modifier.size(44.dp).background(c.accent, button).clickable(onClick = onSend),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                JsosIcons.Send,
                contentDescription = uiString(R.string.jsos_phone_send),
                tint = c.onAccent,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun ComposerButton(
    icon: ImageVector,
    onClick: () -> Unit,
) {
    val c = JsosPhoneTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier.size(44.dp).softFill(c.accentSoft, c.card, shape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription =
                uiString(
                    if (icon ==
                        JsosIcons.Mic
                    ) {
                        R.string.jsos_phone_dictate
                    } else {
                        R.string.jsos_phone_chat_tools
                    },
                ),
            tint = c.accent,
            modifier = Modifier.size(22.dp),
        )
    }
}

/**
 * The MODEL row. Opening it requests an updated gateway list and shows the current model checked.
 * Choosing one hands its ref back.
 */
@Composable
fun ModelPicker(
    current: String,
    choices: List<ModelChoice>,
    onSelect: (String) -> Unit,
    onOpen: () -> Unit = {},
    onHide: ((String) -> Unit)? = null,
    onShow: ((String) -> Unit)? = null,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    var open by remember { mutableStateOf(false) }
    Box {
        ContextRow(
            icon = JsosIcons.Settings,
            iconTint = c.accent,
            label = uiString(R.string.jsos_phone_model),
            value = current.ifBlank { "—" },
            onClick = {
                open = true
                onOpen()
            },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = c.card) {
            if (choices.isEmpty()) MenuHeading(uiString(R.string.jsos_phone_no_models_loaded))
            val groups =
                choices.groupBy {
                    it.provider
                        .ifBlank {
                            it.ref.substringBefore(
                                '/',
                                "",
                            )
                        }.ifBlank { uiString(R.string.jsos_phone_other) }
                        .uppercase()
                }
            groups.forEach { (provider, options) ->
                val visible = options.filterNot { it.hidden }
                if (visible.isEmpty()) return@forEach
                MenuHeading(provider)
                visible.forEach { choice ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(choice.label, style = t.body, color = c.text)
                                if (choice.detail.isNotBlank() && !choice.detail.equals(provider, ignoreCase = true)) {
                                    Text(choice.detail, style = t.monoMeta, color = c.muted)
                                }
                            }
                        },
                        trailingIcon =
                            if (choice.selected) {
                                { Icon(JsosIcons.Check, contentDescription = null, tint = c.ok) }
                            } else if (onHide != null) {
                                { VisibilityButton(choice.label, hiding = true) { onHide(choice.ref) } }
                            } else {
                                null
                            },
                        onClick = {
                            open = false
                            if (!choice.selected) onSelect(choice.ref)
                        },
                    )
                }
            }
            if (onShow != null) {
                HiddenChoices(menuOpen = open, count = choices.count { it.hidden }) {
                    groups.forEach { (provider, options) ->
                        val hidden = options.filter { it.hidden }
                        if (hidden.isNotEmpty()) {
                            MenuHeading(provider)
                            hidden.forEach { choice ->
                                HiddenChoiceRow(choice.label) { onShow(choice.ref) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Compact chooser for a session setting, with the last confirmed value or an unknown marker. */
@Composable
internal fun ChatParameterPicker(
    label: String,
    current: String?,
    choices: List<String>,
    onSelect: (String) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        PillButton(
            label = "$label · ${current?.uppercase() ?: "—"}",
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                open = true
                onOpen()
            },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = c.card) {
            choices.forEach { choice ->
                val selected = choice.equals(current, ignoreCase = true)
                DropdownMenuItem(
                    text = { Text(choice.uppercase(), style = t.body, color = c.text) },
                    trailingIcon =
                        if (selected) {
                            { Icon(JsosIcons.Check, contentDescription = null, tint = c.ok) }
                        } else {
                            null
                        },
                    onClick = {
                        open = false
                        if (!selected) onSelect(choice)
                    },
                )
            }
        }
    }
}

@Composable
private fun MenuHeading(text: String) {
    Text(
        text,
        style = JsosPhoneTheme.typography.monoLabel,
        color = JsosPhoneTheme.colors.muted,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun HiddenChoices(
    menuOpen: Boolean,
    count: Int,
    content: @Composable () -> Unit,
) {
    if (count == 0) return
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    var revealed by remember(menuOpen) { mutableStateOf(false) }
    DropdownMenuItem(
        text = {
            val label =
                (
                    if (revealed) {
                        uiString(
                            R.string.jsos_phone_hide_hidden,
                        )
                    } else {
                        uiString(R.string.jsos_phone_show_hidden)
                    }
                ) +
                    " ($count)"
            Text(label, style = t.monoLabel, color = c.muted)
        },
        onClick = { revealed = !revealed },
    )
    if (revealed) content()
}

@Composable
private fun HiddenChoiceRow(
    label: String,
    onRestore: () -> Unit,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = t.body, color = c.muted, modifier = Modifier.weight(1f))
        VisibilityButton(label, hiding = false, onClick = onRestore)
    }
}

@Composable
private fun VisibilityButton(
    label: String,
    hiding: Boolean,
    onClick: () -> Unit,
) {
    val c = JsosPhoneTheme.colors
    IconButton(onClick = onClick) {
        Icon(
            imageVector = if (hiding) JsosIcons.EyeOff else JsosIcons.Eye,
            contentDescription =
                if (hiding) {
                    uiString(
                        R.string.jsos_phone_hide_item,
                        label,
                    )
                } else {
                    uiString(R.string.jsos_phone_show_item, label)
                },
            tint = if (hiding) c.muted else c.accent,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** The SESSION row keeps the active label and offers hidden entries through an explicit restore. */
@Composable
fun SessionPicker(
    current: String,
    iconTint: Color,
    chip: @Composable () -> Unit,
    choices: List<SessionChoice>,
    onSelect: (String) -> Unit,
    onHide: (String) -> Unit,
    onShow: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        ContextRow(
            icon = JsosIcons.Chat,
            iconTint = iconTint,
            label = uiString(R.string.jsos_phone_session),
            value = current,
            trailing = chip,
            onClick = { if (choices.isNotEmpty()) open = true },
        )
        SessionMenu(
            expanded = open,
            choices = choices,
            onDismiss = { open = false },
            onSelect = onSelect,
            onHide = onHide,
            onShow = onShow,
        )
    }
}

/** One session menu for the Home header and Chat row; visibility controls belong to Chat. */
@Composable
internal fun SessionMenu(
    expanded: Boolean,
    choices: List<SessionChoice>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    onHide: ((String) -> Unit)? = null,
    onShow: ((String) -> Unit)? = null,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = c.card) {
        val visible = choices.filterNot { it.hidden }
        if (onHide != null && visible.isNotEmpty()) MenuHeading(uiString(R.string.jsos_phone_all_sessions))
        visible.forEach { choice ->
            DropdownMenuItem(
                text = {
                    Column {
                        Text(choice.name, style = t.body, color = c.text)
                        if (choice.detail.isNotEmpty()) Text(choice.detail, style = t.monoMeta, color = c.muted)
                    }
                },
                trailingIcon =
                    if (choice.selected) {
                        { Icon(JsosIcons.Check, contentDescription = null, tint = c.ok) }
                    } else if (onHide != null) {
                        { VisibilityButton(choice.name, hiding = true) { onHide(choice.key) } }
                    } else {
                        null
                    },
                onClick = {
                    onDismiss()
                    if (!choice.selected) onSelect(choice.key)
                },
            )
        }
        if (onShow != null) {
            val hidden = choices.filter { it.hidden }
            HiddenChoices(menuOpen = expanded, count = hidden.size) {
                hidden.forEach { choice ->
                    HiddenChoiceRow(choice.name) { onShow(choice.key) }
                }
            }
        }
    }
}

/** A photo waits for the next message; DROP throws it away. */
@Composable
fun PendingPhotoRow(
    count: Int,
    onDrop: () -> Unit,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    Row(
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 36.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(JsosIcons.Photo, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
        Text(
            uiString(R.string.jsos_phone_pending_photos, count),
            style = t.monoMeta,
            color = c.mutedStrong,
            modifier = Modifier.weight(1f),
        )
        Text(
            uiString(R.string.jsos_phone_drop),
            style = t.monoChip,
            color = c.accent,
            modifier = Modifier.clickable(onClick = onDrop).padding(6.dp),
        )
    }
}
