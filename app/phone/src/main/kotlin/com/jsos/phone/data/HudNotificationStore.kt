package com.jsos.phone.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.core.content.edit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.Collator

data class HudNotificationSettings(val selected: Set<String> = emptySet(), val preview: Boolean = false, val enabled: Boolean = true) {
    fun includes(packageName: String): Boolean = enabled && packageName in selected
}
data class HudNotificationApp(val packageName: String, val label: String)

/** Only display preferences and package choices are persisted, never notification content. */
class HudNotificationStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("hud_notifications", Context.MODE_PRIVATE)

    // Existing installations keep delivering to their explicitly selected apps.
    val enabled: Boolean get() = prefs.getBoolean(ENABLED, true)

    val settings: Flow<HudNotificationSettings> = callbackFlow {
        val unregister = observe { trySend(read()) }
        trySend(read())
        awaitClose(unregister)
    }.conflate()

    fun read() = HudNotificationSettings(
        prefs.getStringSet(APPS, emptySet()).orEmpty().toSet(),
        prefs.getBoolean(PREVIEW, false),
        enabled,
    )

    fun setSelected(packageName: String, enabled: Boolean): HudNotificationSettings = synchronized(lock) {
        val old = read()
        if (packageName.isBlank() || packageName == app.packageName) return@synchronized old
        val selected = if (enabled) old.selected + packageName else old.selected - packageName
        if (selected != old.selected) prefs.edit { putStringSet(APPS, selected) }
        old.copy(selected = selected)
    }

    fun setEnabled(on: Boolean) {
        if (enabled != on) prefs.edit { putBoolean(ENABLED, on) }
    }

    fun setPreview(enabled: Boolean): HudNotificationSettings = synchronized(lock) {
        prefs.edit { putBoolean(PREVIEW, enabled) }
        read()
    }

    internal fun observe(callback: () -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> callback() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** Includes launchable apps, recent senders, and saved choices, so an absent app can still be deselected. */
    fun apps(): List<HudNotificationApp> {
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val packages = app.packageManager.queryIntentActivities(query, 0)
            .mapTo(mutableSetOf()) { it.activityInfo.packageName }
        packages.addAll(read().selected)
        packages.addAll(observedPackages.value)
        packages.remove(app.packageName)
        val order = Collator.getInstance()
        return packages.map { HudNotificationApp(it, label(it)) }
            .sortedWith(compareBy(order) { choice: HudNotificationApp -> choice.label }.thenBy { it.packageName })
    }

    internal fun label(packageName: String): String = try {
        app.packageManager.getApplicationLabel(app.packageManager.getApplicationInfo(packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }

    companion object {
        private val recent = MutableStateFlow<Set<String>>(emptySet())
        val observedPackages = recent.asStateFlow()

        // Run only for newly posted personal notifications. Keep names in RAM and do not enumerate active notifications.
        internal fun observeSender(packageName: String) {
            synchronized(lock) {
                val seen = recent.value
                if (packageName !in seen) recent.value = (seen.toList().takeLast(63) + packageName).toSet()
            }
        }

        private const val APPS = "packages"
        private const val PREVIEW = "preview"
        private const val ENABLED = "enabled"
        private val lock = Any()
    }
}
