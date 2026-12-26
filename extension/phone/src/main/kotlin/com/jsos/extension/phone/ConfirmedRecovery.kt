package com.jsos.extension.phone

import android.content.SharedPreferences
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.jsos.design.localization.uiString
import kotlinx.coroutines.launch

/** Keeps the old value in the same private preferences file. Never called during normal startup. */
class ConfirmedRecovery(private val prefs: SharedPreferences, private val key: String) {
    private val prefix = "$key.isolated."
    private var observed: Any? = null
    val hasOriginal: Boolean get() = prefs.all.keys.any { it.startsWith(prefix) }

    fun observeFailure() {
        if (observed == null) observed = prefs.all[key]
    }

    private fun store(editor: SharedPreferences.Editor, name: String, raw: Any) {
        when (raw) {
            is String -> editor.putString(name, raw)
            is Boolean -> editor.putBoolean(name, raw)
            is Float -> editor.putFloat(name, raw)
            is Int -> editor.putInt(name, raw)
            is Long -> editor.putLong(name, raw)
            is Set<*> -> editor.putStringSet(name, raw.map { it as String }.toSet())
            else -> error("Unsupported value")
        }
    }

    fun isolateAfterConfirmation(unreadable: () -> Boolean): Boolean = synchronized(prefs) {
        val raw = observed ?: return false
        if (raw != prefs.all[key] || !unreadable() || raw != prefs.all[key]) return false
        val archive = prefix + java.util.UUID.randomUUID().toString()
        val editor = prefs.edit()
        store(editor, archive, raw)
        if (!editor.commit() || prefs.all[archive] != raw || prefs.all[key] != raw) return false
        if (!prefs.edit().remove(key).commit() || prefs.contains(key)) {
            if (!prefs.contains(key)) prefs.edit().also { store(it, key, raw) }.commit()
            return false
        }
        observed = null
        true
    }
}

@Composable
fun RecoveryAction(owner: Any, recover: suspend () -> Boolean) {
    var confirmation by remember(owner) { mutableStateOf(false) }
    var busy by remember(owner) { mutableStateOf(false) }
    var failed by remember(owner) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Text(uiString(if (failed) R.string.storage_retry else R.string.storage_unreadable))
    TextButton(onClick = { confirmation = true }, enabled = !busy) {
        Text(uiString(R.string.storage_start))
    }
    if (confirmation) AlertDialog(
        onDismissRequest = { confirmation = false },
        title = { Text(uiString(R.string.storage_start)) },
        text = { Text(uiString(R.string.storage_keep)) },
        confirmButton = {
            TextButton(onClick = {
                if (!busy) {
                    busy = true
                    confirmation = false
                    scope.launch {
                        try { failed = !recover() } finally { busy = false }
                    }
                }
            }) { Text(uiString(R.string.storage_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = { confirmation = false }) { Text(uiString(android.R.string.cancel)) }
        },
    )
}
