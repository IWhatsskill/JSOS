package com.jsos.design.phone.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.uiString
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.R
import com.jsos.design.phone.components.PendingPhotoRow
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class ComposerMenu { Plus, Access, Model, Effort }

@Composable
internal fun ConversationComposer(
    state: ChatUiState,
    actions: ChatActions,
    field: TextFieldValue,
    onField: (TextFieldValue) -> Unit,
    insert: (String) -> Unit,
    onTalk: () -> Unit,
    onBrowser: () -> Unit,
    attachments: @Composable (dismiss: () -> Unit) -> Unit,
    activity: @Composable () -> Unit,
) {
    val c = JsosPhoneTheme.colors
    val context = LocalContext.current
    val modelDescription = uiString(R.string.jsos_phone_model)
    val effortDescription = uiString(R.string.jsos_phone_reasoning_and_fast)
    val emptyClipboardMessage = uiString(R.string.jsos_phone_empty_clipboard)
    var menu by remember(state.gatewayFingerprint, state.sessionKey) { mutableStateOf<ComposerMenu?>(null) }
    var editorFocused by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val ownsKeyboard = editorFocused && imeOpen && menu == null && LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(ownsKeyboard, field.text, field.composition, state.gatewayFingerprint, state.sessionKey) {
        if (ownsKeyboard) {
            delay(5_000)
            keyboard?.hide()
        }
    }
    val shape = RoundedCornerShape(27.dp)
    Column(Modifier.fillMaxWidth().padding(start = 9.dp, end = 9.dp, bottom = 8.dp)) {
        activity()
        if (!state.offline && !state.sessionReady) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = actions.onSteer, enabled = field.text.isNotBlank() && !state.sendPending) {
                    Text(uiString(R.string.jsos_phone_steer_reply))
                }
                IconButton(onClick = actions.onStopReply) {
                    Icon(JsosIcons.Stop, uiString(R.string.jsos_phone_stop_reply), tint = c.accent)
                }
            }
        }
        state.sendProblem?.let { Text(it, color = c.warnInk, style = JsosPhoneTheme.typography.bodySmall) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier
                        .heightIn(min = 44.dp)
                        .semantics { contentDescription = modelDescription }
                        .clickable {
                            actions.onOpenModels()
                            menu = ComposerMenu.Model
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        state.model.ifBlank {
                            uiString(R.string.jsos_phone_default)
                        },
                        Modifier.weight(
                            1f,
                            fill = false,
                        ),
                        color = c.text,
                        style = JsosPhoneTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(JsosIcons.ChevronDown, null, Modifier.size(15.dp), tint = c.muted)
                }
                ModelDropdown(menu == ComposerMenu.Model, state, actions) { menu = null }
            }
            Box {
                Row(
                    Modifier
                        .heightIn(min = 48.dp)
                        .widthIn(min = 48.dp)
                        .clickable {
                            actions.onOpenModels()
                            menu = ComposerMenu.Effort
                        }.semantics { contentDescription = effortDescription }
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val index = state.thinkingLevels.indexOf(state.thinkingLevel ?: "default")
                    val fraction =
                        if (index >= 0 &&
                            state.thinkingLevels.size > 1
                        ) {
                            index.toFloat() / state.thinkingLevels.lastIndex
                        } else {
                            0.5f
                        }
                    Canvas(Modifier.size(20.dp)) {
                        val radius = size.width * .38f
                        val center = Offset(size.width / 2f, size.height * .72f)
                        drawArc(
                            c.muted,
                            180f,
                            180f,
                            false,
                            topLeft = Offset(center.x - radius, center.y - radius),
                            size =
                                androidx.compose.ui.geometry.Size(
                                    radius * 2,
                                    radius * 2,
                                ),
                            style = Stroke(2.dp.toPx()),
                        )
                        val a = PI * (1.0 - fraction)
                        drawLine(
                            c.accent,
                            center,
                            Offset(
                                center.x + radius * cos(a).toFloat(),
                                center.y - radius * sin(a).toFloat(),
                            ),
                            2.dp.toPx(),
                        )
                    }
                    Text(
                        state.thinkingLevel?.takeUnless { it == "default" }?.replaceFirstChar { it.uppercase() }
                            ?: "THINK",
                        Modifier.widthIn(max = 68.dp),
                        color = c.mutedStrong,
                        style = JsosPhoneTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                EffortDropdown(menu == ComposerMenu.Effort, state, actions) { menu = null }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .background(composerSurface, shape)
                .padding(5.dp),
        ) {
            if (state.pendingPhotos > 0) PendingPhotoRow(count = state.pendingPhotos, onDrop = actions.onDropPhoto)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    IconButton(onClick = {
                        menu = ComposerMenu.Plus
                        actions.onOpenAccess()
                    }) { Icon(JsosIcons.Plus, uiString(R.string.jsos_phone_chat_tools), tint = c.mutedStrong) }
                    CoreSheet(menu == ComposerMenu.Plus, uiString(R.string.jsos_phone_chat_tools), { menu = null }) {
                        DropdownMenuItem(leadingIcon = {
                            Icon(JsosIcons.Hud, null)
                        }, text = { Text(uiString(R.string.jsos_phone_photo_glasses)) }, onClick = {
                            menu =
                                null
                            ; actions.onCamera()
                        })
                        attachments { menu = null }
                        DropdownMenuItem(leadingIcon = {
                            Icon(JsosIcons.CopyText, null)
                        }, text = { Text(uiString(R.string.jsos_phone_paste)) }, onClick = {
                            menu = null
                            pasteChatText(context, emptyClipboardMessage, insert)
                        })
                        DropdownMenuItem(leadingIcon = {
                            Icon(JsosIcons.Link, null)
                        }, text = { Text(uiString(R.string.jsos_phone_chat_browser)) }, onClick = {
                            menu =
                                null
                            ; onBrowser()
                        })
                        HorizontalDivider()
                        DropdownMenuItem(
                            leadingIcon = { Icon(JsosIcons.Gear, null) },
                            text = {
                                Column {
                                    Text(uiString(R.string.jsos_phone_access))
                                    Text(
                                        state.access.composerLabel(),
                                        style = JsosPhoneTheme.typography.bodySmall,
                                        color = c.mutedStrong,
                                    )
                                }
                            },
                            trailingIcon = { Icon(JsosIcons.ChevronRight, null) },
                            onClick = { menu = ComposerMenu.Access },
                        )
                    }
                    if (menu == ComposerMenu.Access) {
                        ChatAccessMenu(state.access, actions.onOpenAccess, actions.onSelectAccess) { menu = null }
                    }
                }
                Box(
                    Modifier.weight(1f).heightIn(min = 44.dp).padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (field.text.isEmpty()) {
                        Text(
                            uiString(R.string.jsos_phone_type_message),
                            color = c.muted,
                            fontFamily = ChatFont,
                        )
                    }
                    BasicTextField(
                        value = field,
                        onValueChange = onField,
                        modifier = Modifier.fillMaxWidth().onFocusChanged { editorFocused = it.isFocused },
                        textStyle = JsosPhoneTheme.typography.body.copy(color = c.text, fontFamily = ChatFont),
                        maxLines = 4,
                        cursorBrush = SolidColor(c.accent),
                    )
                }
                IconButton(
                    onClick = actions.onMic,
                ) { Icon(JsosIcons.Mic, uiString(R.string.jsos_phone_dictate), tint = c.mutedStrong) }
                if (field.text.isNotBlank() || state.pendingPhotos > 0 || state.sendPending) {
                    val enabled = !state.offline && !state.sendPending
                    val ink = if (enabled) c.accentInk else c.muted
                    OutlinedIconButton(
                        onClick = actions.onSend,
                        enabled = enabled,
                        border = BorderStroke(1.5.dp, ink),
                    ) {
                        Icon(JsosIcons.ArrowUp, uiString(R.string.jsos_phone_send), Modifier.size(22.dp), tint = ink)
                    }
                } else {
                    FilledIconButton(
                        onClick = onTalk,
                        colors =
                            IconButtonDefaults.filledIconButtonColors(
                                containerColor = c.accent,
                                contentColor = c.onAccent,
                            ),
                    ) { Icon(JsosIcons.Voice, "Live Talk") }
                }
            }
        }
    }
}

@Composable
private fun ModelDropdown(
    expanded: Boolean,
    state: ChatUiState,
    actions: ChatActions,
    dismiss: () -> Unit,
) {
    if (!expanded) return
    var search by remember { mutableStateOf("") }
    val selectedGroup =
        state.models
            .firstOrNull {
                it.selected
            }?.let { it.provider.ifBlank { it.ref.substringBefore('/', "Gateway") } }
    var provider by remember(selectedGroup) { mutableStateOf(selectedGroup) }
    var showHidden by remember { mutableStateOf(false) }
    val c = JsosPhoneTheme.colors
    val filtered =
        state.models.filter {
            (showHidden || !it.hidden) &&
                (
                    search.isBlank() ||
                        listOf(it.label, it.provider, it.ref).any { value -> value.contains(search.trim(), true) }
                )
        }
    CoreSheet(true, uiString(R.string.jsos_phone_choose_model), dismiss) {
        Box(Modifier.padding(10.dp)) {
            com.jsos.design.phone.components.CoreSearch(search, uiString(R.string.jsos_phone_search_models)) {
                search =
                    it
            }
        }
        val groups = filtered.groupBy { it.provider.ifBlank { it.ref.substringBefore('/', "Gateway") } }
        if (groups.isEmpty()) {
            Text(
                uiString(R.string.jsos_phone_no_models),
                color = c.muted,
                modifier = Modifier.padding(12.dp),
            )
        }
        groups.forEach { (group, rows) ->
            DropdownMenuItem(text = {
                Text(group + " · " + rows.size)
            }, trailingIcon = { Icon(JsosIcons.ChevronDown, null) }, onClick = {
                provider =
                    if (provider == group) null else group
            })
            if (search.isNotBlank() || provider == group) {
                rows.forEach { model ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            Modifier
                                .weight(1f)
                                .clickable(enabled = model.selectable && !model.hidden) {
                                    dismiss()
                                    actions.onSelectModel(model.ref)
                                }.padding(start = 20.dp, top = 7.dp, bottom = 7.dp),
                        ) {
                            Text(model.label, color = if (model.selectable && !model.hidden) c.text else c.muted)
                            if (model.detail.isNotBlank()) {
                                Text(
                                    model.detail,
                                    style = JsosPhoneTheme.typography.monoMeta,
                                    color = c.muted,
                                )
                            }
                        }
                        if (model.selected) {
                            Icon(
                                JsosIcons.Check,
                                uiString(R.string.jsos_phone_selected),
                                Modifier.size(17.dp),
                                tint = c.accentInk,
                            )
                        }
                        if (!model.selected ||
                            model.hidden
                        ) {
                            IconButton(
                                onClick = {
                                    if (model.hidden) {
                                        actions.onShowModel(
                                            model.ref,
                                        )
                                    } else {
                                        actions.onHideModel(model.ref)
                                    }
                                },
                            ) {
                                Icon(
                                    if (model.hidden) JsosIcons.EyeOff else JsosIcons.Eye,
                                    if (model.hidden) {
                                        uiString(
                                            R.string.jsos_phone_show_model,
                                        )
                                    } else {
                                        uiString(R.string.jsos_phone_hide_model)
                                    },
                                    Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        if (showHidden || state.models.any { it.hidden }) {
            DropdownMenuItem(text = {
                Text(
                    if (showHidden) {
                        uiString(
                            R.string.jsos_phone_hide_hidden,
                        )
                    } else {
                        uiString(R.string.jsos_phone_show_hidden)
                    },
                )
            }, onClick = {
                showHidden =
                    !showHidden
            })
        }
        HorizontalDivider(color = c.borderSubtle)
        EffortOptions(state, actions)
        DropdownMenuItem(text = { Text(uiString(R.string.jsos_phone_close)) }, onClick = dismiss)
    }
}

@Composable
private fun EffortDropdown(
    expanded: Boolean,
    state: ChatUiState,
    actions: ChatActions,
    dismiss: () -> Unit,
) {
    if (!expanded) return
    CoreSheet(true, uiString(R.string.jsos_phone_reasoning_and_fast), dismiss) {
        EffortOptions(state, actions)
    }
}

@Composable
private fun EffortOptions(
    state: ChatUiState,
    actions: ChatActions,
) {
    val c = JsosPhoneTheme.colors
    val levels = state.thinkingLevels
    val reasoningDescription = uiString(R.string.jsos_phone_choose_reasoning)
    val confirmed = state.thinkingLevel ?: "default"
    var requested by remember { mutableStateOf<Float?>(null) }
    var showFast by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(uiString(R.string.jsos_phone_reasoning), color = c.text)
                Text(
                    requested?.roundToInt()?.let { levels.getOrNull(it) }?.uppercase() ?: confirmed.uppercase(),
                    color = c.accentInk,
                )
            }
            if (levels.size in 2..4 && levels.all { it.length <= 8 }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    levels.forEach { option ->
                        com.jsos.design.phone.components.PillButton(
                            option.replaceFirstChar { it.uppercase() },
                            modifier = Modifier.weight(1f),
                            selected =
                                option == confirmed,
                        ) {
                            actions.onSelectThinking(option)
                        }
                    }
                }
            } else if (levels.size > 1) {
                val index = levels.indexOf(confirmed)
                Slider(
                    value = requested ?: index.coerceAtLeast(0).toFloat(),
                    onValueChange = { requested = it },
                    valueRange = 0f..levels.lastIndex.toFloat(),
                    steps = levels.size - 2,
                    onValueChangeFinished = {
                        requested?.roundToInt()?.let { levels.getOrNull(it) }?.let(actions.onSelectThinking)
                        requested =
                            null
                    },
                    modifier = Modifier.semantics { contentDescription = reasoningDescription },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        uiString(R.string.jsos_phone_faster),
                        style = JsosPhoneTheme.typography.bodySmall,
                        color = c.muted,
                    )
                    Text(
                        uiString(R.string.jsos_phone_deeper),
                        style = JsosPhoneTheme.typography.bodySmall,
                        color = c.muted,
                    )
                }
            }
        }
        DropdownMenuItem(
            enabled = state.supportsFastMode != false,
            text = { Text("FAST") },
            trailingIcon = {
                Text(
                    if (state.supportsFastMode ==
                        false
                    ) {
                        uiString(R.string.jsos_phone_unsupported)
                    } else {
                        (state.fastMode ?: "default").uppercase()
                    },
                    color = c.accentInk,
                )
            },
            onClick = { showFast = !showFast },
        )
        state.effectiveFastMode?.takeIf { state.supportsFastMode != false && it != state.fastMode }?.let {
            Text(
                uiString(R.string.jsos_phone_effective_fast, it.uppercase()),
                Modifier.padding(horizontal = 14.dp),
                style = JsosPhoneTheme.typography.bodySmall,
                color = c.muted,
            )
        }
        if (showFast && state.supportsFastMode != false) {
            ChatUiState.FAST_MODES.forEach { mode ->
                DropdownMenuItem(text = { Text(mode.uppercase()) }, trailingIcon = {
                    if (mode ==
                        (state.fastMode ?: "default")
                    ) {
                        Icon(JsosIcons.Check, uiString(R.string.jsos_phone_selected))
                    }
                }, onClick = {
                    actions.onSelectFastMode(mode)
                    showFast =
                        false
                })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CoreSheet(
    visible: Boolean,
    title: String,
    dismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!visible) return
    val c = JsosPhoneTheme.colors
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.card,
        contentColor = c.text,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(
                    rememberScrollState(),
                ).padding(horizontal = 12.dp)
                .padding(bottom = 20.dp),
        ) {
            Text(title, style = JsosPhoneTheme.typography.cardTitle, color = c.text, modifier = Modifier.padding(12.dp))
            content()
        }
    }
}
