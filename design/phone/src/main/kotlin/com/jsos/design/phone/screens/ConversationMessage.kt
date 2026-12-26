package com.jsos.design.phone.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.uiString
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.PhoneColorWorld
import com.jsos.design.phone.R
import com.jsos.design.phone.components.MarkdownLite
import java.text.DateFormat
import java.util.Date

internal val ChatFont =
    FontFamily(Font(R.font.chat_manrope_regular), Font(R.font.chat_manrope_semibold, FontWeight.SemiBold))
internal val chatCanvas: Color
    @Composable get() =
        when (JsosPhoneTheme.world) {
            PhoneColorWorld.Aurora -> Color(0xff1e1e1c)
            PhoneColorWorld.Apricot -> Color(0xfffaf4ec)
            PhoneColorWorld.Cobalt -> Color(0xff191d2c)
            PhoneColorWorld.Absolutely -> JsosPhoneTheme.colors.screenTop
        }
internal val composerSurface: Color
    @Composable get() =
        when (JsosPhoneTheme.world) {
            PhoneColorWorld.Aurora -> Color(0xff282925)
            PhoneColorWorld.Apricot -> Color(0xfffff9f2)
            PhoneColorWorld.Cobalt -> Color(0xff252b3e)
            PhoneColorWorld.Absolutely -> JsosPhoneTheme.colors.cardAlt
        }

internal fun insertDraftText(
    current: TextFieldValue,
    insertion: String,
): TextFieldValue {
    val start = current.selection.min
    val end = current.selection.max
    val text = current.text.replaceRange(start, end, insertion)
    return TextFieldValue(text, TextRange(start + insertion.length))
}

internal fun copyChatText(
    context: Context,
    text: String,
) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("JSOS", text))
}

internal fun pasteChatText(
    context: Context,
    emptyMessage: String,
    insert: (String) -> Unit,
) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val clip = clipboard?.primaryClip
    val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
    if (!text.isNullOrEmpty()) insert(text) else Toast.makeText(context, emptyMessage, Toast.LENGTH_SHORT).show()
}

@Composable
internal fun ConversationMessage(
    message: ChatMessage,
    day: String?,
    onInsert: (String) -> Unit,
    activity: @Composable (String) -> Unit,
) {
    val c = JsosPhoneTheme.colors
    val user = message.author == Author.You
    val context = LocalContext.current
    var actionsOpen by remember(message.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (user) Alignment.End else Alignment.Start) {
        if (day != null) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HorizontalDivider(Modifier.weight(1f), color = c.borderSubtle)
                Text(day, fontFamily = ChatFont, fontSize = 12.sp, color = c.muted)
                HorizontalDivider(Modifier.weight(1f), color = c.borderSubtle)
            }
        }
        if (!user && message.id != null) activity(message.id)
        if (message.text.isNotBlank() || !message.hasReplyImages) BoxWithConstraints(
            Modifier.fillMaxWidth(),
            contentAlignment = if (user) Alignment.TopEnd else Alignment.TopStart,
        ) {
            val bubble =
                if (user) {
                    val fill =
                        when (JsosPhoneTheme.world) {
                            PhoneColorWorld.Aurora -> Color(0xff2b3833)
                            PhoneColorWorld.Apricot -> Color(0xffeeded7)
                            PhoneColorWorld.Cobalt -> Color(0xff2d354c)
                            PhoneColorWorld.Absolutely -> JsosPhoneTheme.colors.cardDark
                        }
                    Modifier
                        .widthIn(
                            max = maxWidth * 0.78f,
                        ).background(fill, RoundedCornerShape(24.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                } else {
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)
                }
            SelectionContainer {
                Text(
                    text = remember(message.text) { MarkdownLite.render(message.text, mono = FontFamily.Monospace) },
                    modifier = bubble,
                    style =
                        JsosPhoneTheme.typography.body.copy(
                            fontFamily = ChatFont,
                            fontSize = 16.sp,
                            lineHeight = 24.sp,
                        ),
                    color = c.text,
                )
            }
        }
        if (message.id != null) {
            Row(
                Modifier.padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                message.delivery?.let { state ->
                    val label =
                        when (state) {
                            "Queued" -> R.string.jsos_phone_follow_up_queued
                            "Processing" -> R.string.jsos_phone_follow_up_processing
                            "Checking" -> R.string.jsos_phone_follow_up_checking
                            "Failed" -> R.string.jsos_phone_follow_up_failed
                            "Answered" -> R.string.jsos_phone_follow_up_answered
                            else -> null
                        }
                    if (label != null) Text(uiString(label), fontFamily = ChatFont, fontSize = 11.sp, color = c.muted)
                }
                message.sentAtMillis?.let { time ->
                    Text(
                        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(time)),
                        fontFamily = ChatFont,
                        fontSize = 11.sp,
                        color = c.muted,
                    )
                }
                if (!user) {
                    IconButton(onClick = { copyChatText(context, message.text) }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            JsosIcons.CopyText,
                            uiString(R.string.jsos_phone_copy),
                            Modifier.size(18.dp),
                            tint = c.mutedStrong,
                        )
                    }
                }
                Box {
                    IconButton(onClick = { actionsOpen = true }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            JsosIcons.More,
                            uiString(R.string.jsos_phone_message_actions),
                            Modifier.size(16.dp),
                            tint = c.muted,
                        )
                    }
                    DropdownMenu(expanded = actionsOpen, onDismissRequest = { actionsOpen = false }) {
                        DropdownMenuItem(text = { Text(uiString(R.string.jsos_phone_copy)) }, onClick = {
                            actionsOpen =
                                false
                            ; copyChatText(context, message.text)
                        })
                        DropdownMenuItem(text = { Text(uiString(R.string.jsos_phone_insert_input)) }, onClick = {
                            actionsOpen =
                                false
                            ; onInsert(message.text)
                        })
                        DropdownMenuItem(text = { Text(uiString(R.string.jsos_phone_quote)) }, onClick = {
                            actionsOpen = false
                            onInsert(message.text.lineSequence().joinToString("\n") { "> " + it } + "\n\n")
                        })
                    }
                }
            }
        }
    }
}
