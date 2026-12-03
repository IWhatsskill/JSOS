package com.jsos.design.phone.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.compose.ui.unit.sp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.components.JsosTextField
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
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().padding(start = 9.dp, end = 9.dp, bottom = 8.dp)) {
        activity()
        state.sendProblem?.let { Text(it, color = c.warnInk, style = JsosPhoneTheme.typography.bodySmall) }
        Column(Modifier.fillMaxWidth().background(composerSurface, shape).border(1.dp, c.borderSubtle, shape).padding(5.dp)) {
            if (state.pendingPhotos > 0) PendingPhotoRow(count = state.pendingPhotos, onDrop = actions.onDropPhoto)
            Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                if (field.text.isEmpty()) Text("Nachricht an " + state.agentName.ifBlank { state.sessionName }, color = c.muted, fontFamily = ChatFont)
                BasicTextField(
                    value = field, onValueChange = onField,
                    modifier = Modifier.fillMaxWidth().onFocusChanged { editorFocused = it.isFocused },
                    textStyle = JsosPhoneTheme.typography.body.copy(color = c.text, fontFamily = ChatFont),
                    maxLines = 4, cursorBrush = SolidColor(c.accent),
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    IconButton(onClick = { menu = ComposerMenu.Plus; actions.onOpenAccess() }) { Icon(JsosIcons.Plus, "Chat-Werkzeuge", tint = c.mutedStrong) }
                    DropdownMenu(expanded = menu == ComposerMenu.Plus, onDismissRequest = { menu = null }) {
                        DropdownMenuItem(text = { Text("Foto mit der Brille") }, onClick = { menu = null; actions.onCamera() })
                        attachments { menu = null }
                        DropdownMenuItem(text = { Text("Einfügen") }, onClick = { menu = null; pasteChatText(context, insert) })
                        DropdownMenuItem(text = { Text("Chat-Browser") }, onClick = { menu = null; onBrowser() })
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text("Zugriff")
                                    Text(state.access.composerLabel(), style = JsosPhoneTheme.typography.bodySmall, color = c.mutedStrong)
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
                Box(Modifier.weight(1f)) {
                    Row(
                        Modifier.heightIn(min = 44.dp).semantics { contentDescription = "Modell" }
                            .clickable { actions.onOpenModels(); menu = ComposerMenu.Model },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(state.model.ifBlank { "Standard" }, Modifier.weight(1f, fill = false), color = c.text, style = JsosPhoneTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(JsosIcons.ChevronDown, null, Modifier.size(15.dp), tint = c.muted)
                    }
                    ModelDropdown(menu == ComposerMenu.Model, state, actions) { menu = null }
                }
                Box {
                    Row(
                        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
                            .clickable { actions.onOpenModels(); menu = ComposerMenu.Effort }
                            .semantics { contentDescription = "THINK und FAST" }
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        val index = state.thinkingLevels.indexOf(state.thinkingLevel ?: "default")
                        val fraction = if (index >= 0 && state.thinkingLevels.size > 1) index.toFloat() / state.thinkingLevels.lastIndex else 0.5f
                        Canvas(Modifier.size(20.dp)) {
                            val radius = size.width * .38f
                            val center = Offset(size.width / 2f, size.height * .72f)
                            drawArc(c.muted, 180f, 180f, false, topLeft = Offset(center.x-radius,center.y-radius), size = androidx.compose.ui.geometry.Size(radius*2,radius*2), style = Stroke(2.dp.toPx()))
                            val a = PI * (1.0-fraction)
                            drawLine(c.accent,center,Offset(center.x+radius*cos(a).toFloat(),center.y-radius*sin(a).toFloat()),2.dp.toPx())
                        }
                        Text(
                            state.thinkingLevel?.takeUnless { it == "default" }?.replaceFirstChar { it.uppercase() } ?: "THINK",
                            Modifier.widthIn(max = 68.dp), color = c.mutedStrong, style = JsosPhoneTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    EffortDropdown(menu == ComposerMenu.Effort, state, actions) { menu = null }
                }
                IconButton(onClick = actions.onMic) { Icon(JsosIcons.Mic, "Diktieren", tint = c.mutedStrong) }
                if (field.text.isNotBlank() || state.pendingPhotos > 0 || state.sendPending) {
                    val enabled = state.sessionReady && !state.offline && !state.sendPending
                    val ink = if (enabled) c.accentInk else c.muted
                    OutlinedIconButton(
                        onClick = actions.onSend,
                        enabled = enabled,
                        border = BorderStroke(1.5.dp, ink),
                    ) {
                        Icon(JsosIcons.ArrowUp, "Senden", Modifier.size(22.dp), tint = ink)
                    }
                } else {
                    FilledIconButton(
                        onClick = onTalk,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.accent, contentColor = c.onAccent),
                    ) { Icon(JsosIcons.Voice, "Live Talk") }
                }
            }
        }
    }
}

@Composable
private fun ModelDropdown(expanded: Boolean, state: ChatUiState, actions: ChatActions, dismiss: () -> Unit) {
    if (!expanded) return
    var search by remember { mutableStateOf("") }
    var provider by remember { mutableStateOf<String?>(null) }
    var showHidden by remember { mutableStateOf(false) }
    val c = JsosPhoneTheme.colors
    val filtered = state.models.filter { (showHidden || !it.hidden) && (search.isBlank() || listOf(it.label,it.provider,it.ref).any { value -> value.contains(search.trim(),true) }) }
    DropdownMenu(expanded = true, onDismissRequest = dismiss, modifier = Modifier.widthIn(min = 235.dp, max = 360.dp).heightIn(max = 420.dp), containerColor = composerSurface) {
        Text("Modell wählen", style = JsosPhoneTheme.typography.cardTitle, color = c.text, modifier = Modifier.padding(horizontal = 12.dp))
        Box(Modifier.padding(10.dp)) { JsosTextField(search,{ search = it },label = "Modelle suchen") }
        val groups = filtered.groupBy { it.provider.ifBlank { it.ref.substringBefore('/', "Gateway") } }
        if (groups.isEmpty()) Text("Keine passenden Modelle", color = c.muted, modifier = Modifier.padding(12.dp))
        groups.forEach { (group, rows) ->
            DropdownMenuItem(text = { Text(group + " · " + rows.size) }, trailingIcon = { Icon(JsosIcons.ChevronDown,null) }, onClick = { provider = if (provider == group) null else group })
            if (search.isNotBlank() || provider == group) rows.forEach { model ->
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable(enabled = model.selectable && !model.hidden) { dismiss(); actions.onSelectModel(model.ref) }.padding(start = 20.dp, top = 7.dp, bottom = 7.dp)) {
                        Text(model.label,color=if (model.selectable && !model.hidden) c.text else c.muted)
                        if (model.detail.isNotBlank()) Text(model.detail,style=JsosPhoneTheme.typography.monoMeta,color=c.muted)
                    }
                    if (model.selected) Icon(JsosIcons.Check,"Ausgewählt",Modifier.size(17.dp),tint=c.accentInk)
                    if (!model.selected || model.hidden) IconButton(onClick = { if(model.hidden) actions.onShowModel(model.ref) else actions.onHideModel(model.ref) }) {
                        Icon(if(model.hidden) JsosIcons.EyeOff else JsosIcons.Eye,if(model.hidden) "Modell einblenden" else "Modell ausblenden",Modifier.size(18.dp))
                    }
                }
            }
        }
        if (showHidden || state.models.any { it.hidden }) {
            DropdownMenuItem(text={Text(if(showHidden) "Ausgeblendete verbergen" else "Ausgeblendete zeigen")},onClick={ showHidden=!showHidden })
        }
        DropdownMenuItem(text={Text("Schließen")},onClick=dismiss)
    }
}

@Composable
private fun EffortDropdown(expanded: Boolean, state: ChatUiState, actions: ChatActions, dismiss: () -> Unit) {
    if(!expanded)return
    val c=JsosPhoneTheme.colors
    val levels=state.thinkingLevels
    val confirmed=state.thinkingLevel ?: "default"
    var requested by remember { mutableStateOf<Float?>(null) }
    var showFast by remember { mutableStateOf(false) }
    DropdownMenu(expanded=true,onDismissRequest=dismiss,modifier=Modifier.widthIn(min=255.dp,max=340.dp).heightIn(max=400.dp),containerColor=composerSurface) {
        Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text("Denkstufe",color=c.text); Text(requested?.roundToInt()?.let { levels.getOrNull(it) }?.uppercase() ?: confirmed.uppercase(),color=c.accentInk)
            }
            if(levels.size>1) {
                val index=levels.indexOf(confirmed)
                Slider(
                    value=requested ?: index.coerceAtLeast(0).toFloat(),
                    onValueChange={requested=it}, valueRange=0f..levels.lastIndex.toFloat(), steps=levels.size-2,
                    onValueChangeFinished={requested?.roundToInt()?.let { levels.getOrNull(it) }?.let(actions.onSelectThinking); requested=null},
                    modifier=Modifier.semantics { contentDescription="Denkstufe wählen" },
                )
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text("Schneller",style=JsosPhoneTheme.typography.bodySmall,color=c.muted)
                    Text("Gründlicher",style=JsosPhoneTheme.typography.bodySmall,color=c.muted)
                }
            }
        }
        DropdownMenuItem(
            enabled = state.supportsFastMode != false,
            text = { Text("FAST") },
            trailingIcon = { Text(if (state.supportsFastMode == false) "Nicht unterstützt" else (state.fastMode ?: "default").uppercase(), color = c.accentInk) },
            onClick = { showFast = !showFast },
        )
        state.effectiveFastMode?.takeIf { state.supportsFastMode != false && it != state.fastMode }?.let {
            Text("Wirksam laut Gateway: " + it.uppercase(), Modifier.padding(horizontal = 14.dp), style = JsosPhoneTheme.typography.bodySmall, color = c.muted)
        }
        if(showFast && state.supportsFastMode != false) ChatUiState.FAST_MODES.forEach { mode ->
            DropdownMenuItem(text={Text(mode.uppercase())},trailingIcon={if(mode==(state.fastMode?:"default"))Icon(JsosIcons.Check,"Ausgewählt")},onClick={ actions.onSelectFastMode(mode);showFast=false })
        }
    }
}
