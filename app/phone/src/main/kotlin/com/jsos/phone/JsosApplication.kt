package com.jsos.phone

import android.app.Application
import android.content.res.Configuration
import androidx.core.content.edit
import com.jsos.extension.phone.ExtensionHost
import com.jsos.extension.phone.ExtensionHostProvider
import com.jsos.phone.core.CoreContainer
import com.jsos.phone.data.migration.CoreSettingsTransfer
import com.jsos.phone.data.migration.SettingsMigrationIdentity

class JsosApplication :
    Application(),
    ExtensionHostProvider {
    private val coreStartLock = Any()
    private var migrationHandledInProcess = false
    private var skipImport = false

    internal fun skipPendingOnce() = synchronized(coreStartLock) { skipImport = true }

    /** Built on first use, so JVM tests that instantiate the application never touch the Keystore. */
    private val coreDelegate = lazy {
        if (!skipImport && packageName == SettingsMigrationIdentity.TARGET_PACKAGE) {
            // A background component may start before the migration dialog. Keep the encrypted journal for retry.
            runCatching { CoreSettingsTransfer(this).completePendingImport() }
                .onFailure { android.util.Log.w("JsosMigration", "Import pending. Original journal retained.") }
        }
        CoreContainer(this, BuildConfig.VERSION_NAME).also { it.start() }
    }

    val core: CoreContainer get() =
        synchronized(coreStartLock) { coreDelegate.value }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        synchronized(coreStartLock) {
            if (coreDelegate.isInitialized()) coreDelegate.value.refreshUiLanguage()
        }
    }

    internal fun shouldOfferSettingsMigration(): Boolean =
        synchronized(coreStartLock) {
            if (skipImport || packageName != SettingsMigrationIdentity.TARGET_PACKAGE || coreDelegate.isInitialized()) {
                return@synchronized false
            }
            val transfer = CoreSettingsTransfer(this)
            transfer.hasPendingImport() ||
                (!migrationHandledInProcess &&
                    !getSharedPreferences(MIGRATION_UI_PREFS, MODE_PRIVATE).getBoolean(MIGRATION_HANDLED, false) &&
                    SettingsMigrationIdentity.hasTrustedSource(this) && transfer.canStageImport())
        }

    internal fun migrateBeforeCoreStarts(block: (CoreSettingsTransfer) -> Unit) {
        synchronized(coreStartLock) {
            check(packageName == SettingsMigrationIdentity.TARGET_PACKAGE && !coreDelegate.isInitialized())
            block(CoreSettingsTransfer(this))
        }
    }

    internal fun markSettingsMigrationHandled() {
        synchronized(coreStartLock) {
            migrationHandledInProcess = true
            getSharedPreferences(MIGRATION_UI_PREFS, MODE_PRIVATE).edit {
                putBoolean(MIGRATION_HANDLED, true)
            }
        }
    }

    override val extensionHost: ExtensionHost get() = core.extensionHost

    private companion object {
        const val MIGRATION_UI_PREFS = "jsos_migration_ui"
        const val MIGRATION_HANDLED = "handled"
    }
}
