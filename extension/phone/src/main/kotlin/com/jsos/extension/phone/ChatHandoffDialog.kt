package com.jsos.extension.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ChatHandoffDialog(handoff: ChatHandoff, dismiss: () -> Unit) {
    val page by handoff.page.collectAsState()
    fun close() {
        handoff.close()
        dismiss()
    }
    DisposableEffect(handoff) { onDispose { handoff.close() } }
    AlertDialog(
        onDismissRequest = { if (!handoff.back()) close() },
        title = { Text(page.title) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (page.status.isNotBlank()) Text(page.status)
                if (page.preview.isNotBlank()) Text(page.preview, style = MaterialTheme.typography.bodyMedium)
                if (!page.confirmsSend) page.choices.forEachIndexed { index, choice ->
                    TextButton(onClick = { handoff.choose(page, index) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(choice.title)
                            if (choice.detail.isNotBlank()) Text(choice.detail, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (page.sending) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            if (page.confirmsSend) TextButton(onClick = { handoff.choose(page, 1) }) { Text("Senden") }
            else if (!page.sending) TextButton(onClick = ::close) { Text("Schließen") }
        },
        dismissButton = {
            if (page.confirmsSend) TextButton(onClick = { handoff.back() }) { Text("Ziel ändern") }
        },
    )
}
