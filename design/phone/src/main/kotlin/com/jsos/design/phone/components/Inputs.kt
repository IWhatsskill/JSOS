package com.jsos.design.phone.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.jsos.design.phone.JsosPhoneTheme

/** Single-line mono text field with a small label; [secret] masks the value (tokens). */
@Composable
fun JsosTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    secret: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    val shape = RoundedCornerShape(12.dp)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = t.monoLabel, color = c.muted)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(c.cardAlt, shape)
                    .border(1.dp, c.border, shape),
            textStyle = t.monoValue.copy(color = c.text),
            cursorBrush = SolidColor(c.accent),
            singleLine = true,
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, autoCorrectEnabled = false),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) Text(placeholder, style = t.monoValue, color = c.disabled)
                    inner()
                }
            },
        )
    }
}

@Composable
fun CoreSearch(
    value: String,
    hint: String,
    change: (String) -> Unit,
) {
    val c = JsosPhoneTheme.colors
    val style = JsosPhoneTheme.typography.body
    BasicTextField(
        value = value,
        onValueChange = change,
        singleLine = true,
        textStyle = style.copy(color = c.text),
        cursorBrush = SolidColor(c.accent),
        modifier =
            Modifier
                .fillMaxWidth()
                .background(c.cardAlt, RoundedCornerShape(28.dp))
                .semantics { contentDescription = hint },
        decorationBox = { inner ->
            androidx.compose.foundation.layout.Row(
                Modifier.defaultMinSize(minHeight = 48.dp).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.Icon(com.jsos.design.icons.JsosIcons.Search, null, tint = c.mutedStrong)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(hint, color = c.muted, style = style)
                    inner()
                }
                if (value.isNotEmpty()) androidx.compose.material3.TextButton(onClick = { change("") }) { Text("×") }
            }
        },
    )
}
