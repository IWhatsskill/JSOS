package com.jsos.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsos.core.openclaw.ApprovalDecisions
import com.jsos.core.openclaw.Approvals
import com.jsos.design.localization.uiString
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

/** Verbatim details live on the phone only. Neither text nor review state is saved. */
@Composable
internal fun PhoneApprovalCard(source: Approvals) {
    val waiting by source.approvals.collectAsStateWithLifecycle()
    val shown = waiting.firstOrNull() ?: return
    val review = shown.review ?: return
    key(review) {
        val scope = rememberCoroutineScope()
        var submitting by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf(false) }
        val scroll = rememberScrollState()
        var laidOut by remember { mutableStateOf(false) }
        val displayed = laidOut && scroll.maxValue != Int.MAX_VALUE && !scroll.canScrollForward
        fun choose(decision: String) {
            if (submitting) return
            submitting = true
            scope.launch {
                error = source.decideShown(shown, decision, displayed) != null
                submitting = false
            }
        }
        val parts = listOfNotNull(
            review.title,
            review.warning?.let { "! $it" },
            review.description,
            review.detail,
            review.command,
            review.cwd?.let { uiString(R.string.review_folder) + "\n" + it },
            review.host?.let { uiString(R.string.review_host) + "\n" + it },
            review.agent?.let { uiString(R.string.review_agent) + "\n" + it },
            shown.expiresAtMs?.let { uiString(R.string.review_until) + "\n" + DateFormat.getDateTimeInstance().format(Date(it)) },
        )
        AlertDialog(
            onDismissRequest = {},
            title = { Text(uiString(R.string.review_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = parts.joinToString("\n\n"),
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).weight(1f, fill = false).verticalScroll(scroll),
                        onTextLayout = { result -> laidOut = !result.hasVisualOverflow && parts.isNotEmpty() },
                    )
                    if (!review.allowOnce) Text(uiString(R.string.review_disabled))
                    else if (!displayed) Text(uiString(R.string.review_scroll))
                    if (error) Text(uiString(R.string.review_error))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = displayed && review.allowOnce && !submitting,
                    onClick = { choose(ApprovalDecisions.ALLOW_ONCE) },
                ) { Text(uiString(R.string.hud_prompt_once)) }
            },
            dismissButton = {
                TextButton(enabled = !submitting, onClick = { choose(ApprovalDecisions.DENY) }) {
                    Text(uiString(R.string.hud_prompt_deny))
                }
            },
        )
    }
}
