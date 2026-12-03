package com.jsos.phone.data

import android.content.Context
import androidx.core.content.edit

/**
 * Per-device visibility for session keys and full model references.
 * The gateway keeps the sessions and models; these preferences control the pickers.
 */
class SessionVisibilityStore(
    context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE)

    var hidden: Set<String>
        get() = prefs.getStringSet(KEY_HIDDEN, emptySet()).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet(KEY_HIDDEN, value.toSet()) }

    fun lastOpened(gateway: String): String? =
        prefs.getString("last_opened_$gateway", null)?.takeUnless { it in hidden }

    fun rememberOpened(gateway: String, key: String) {
        prefs.edit { putString("last_opened_$gateway", key) }
    }

    fun pinned(gateway: String): Set<String> =
        prefs.getStringSet("pinned_$gateway", emptySet()).orEmpty().toSet()

    fun setPinned(gateway: String, keys: Set<String>) {
        prefs.edit { putStringSet("pinned_$gateway", keys.toSet()) }
    }

    var hiddenModels: Set<String>
        get() = prefs.getStringSet(KEY_HIDDEN_MODELS, emptySet()).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet(KEY_HIDDEN_MODELS, value.toSet()) }

    private companion object {
        const val KEY_HIDDEN = "hidden_session_keys"
        const val KEY_HIDDEN_MODELS = "hidden_model_refs"
    }
}

internal const val SESSION_PREFS = "jsos_sessions"
