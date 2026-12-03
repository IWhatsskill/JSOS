package com.jsos.glasses.ring

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Switches only the JSOS ring bridge back on after Android or the Rokid firmware dropped it (JSOS
 * 2.x `R08AccessibilityRecovery`). Needs `WRITE_SECURE_SETTINGS`, granted once over ADB; without
 * that grant it only reads. Every other enabled accessibility service is kept.
 */
object RingAccessibilityRecovery {
    enum class Result { ALREADY_ENABLED, ENABLED, MISSING_SECURE_SETTINGS_PERMISSION, WRITE_FAILED }

    fun isEnabled(context: Context): Boolean {
        val resolver = context.contentResolver
        val listed =
            contains(
                Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
                target(context),
            )
        return listed && Settings.Secure.getInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
    }

    fun ensureEnabled(context: Context): Result {
        val app = context.applicationContext
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.WRITE_SECURE_SETTINGS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return Result.MISSING_SECURE_SETTINGS_PERMISSION
        }
        return runCatching {
            val resolver = app.contentResolver
            val target = target(app)
            val current = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            val listed = contains(current, target)
            if (listed && Settings.Secure.getInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1) {
                return Result.ALREADY_ENABLED
            }
            val servicesWritten =
                listed ||
                    Settings.Secure.putString(
                        resolver,
                        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                        append(current, target),
                    )
            val masterWritten = Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            if (servicesWritten && masterWritten && isEnabled(app)) Result.ENABLED else Result.WRITE_FAILED
        }.getOrDefault(Result.WRITE_FAILED)
    }

    private fun target(context: Context) = ComponentName(context, RingAccessibilityService::class.java)

    private fun entries(value: String?): List<String> =
        value
            .orEmpty()
            .split(':')
            .map {
                it.trim()
            }.filter { it.isNotEmpty() }

    private fun append(
        current: String?,
        target: ComponentName,
    ): String = (entries(current) + target.flattenToString()).joinToString(":")

    private fun contains(
        value: String?,
        target: ComponentName,
    ): Boolean =
        entries(value).mapNotNull { ComponentName.unflattenFromString(it) }.any {
            it.packageName.equals(target.packageName, ignoreCase = true) &&
                it.className.equals(target.className, ignoreCase = true)
        }
}
