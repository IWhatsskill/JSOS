package com.jsos.phone.data.migration

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.jsos.phone.JsosApplication
import com.jsos.phone.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.KeyPair
import java.security.SecureRandom

internal object SettingsMigrationIdentity {
    const val SOURCE_PACKAGE = "com.jsos.phone.v2test"
    const val TARGET_PACKAGE = "com.jsos.phone.v2"

    fun hasTrustedSource(context: Context): Boolean =
        context.packageName == TARGET_PACKAGE && sameSigner(context, SOURCE_PACKAGE)

    fun isTrustedTarget(context: Context, callingPackage: String?): Boolean =
        context.packageName == SOURCE_PACKAGE &&
            callingPackage == TARGET_PACKAGE &&
            sameSigner(context, TARGET_PACKAGE)

    private fun sameSigner(context: Context, other: String): Boolean =
        context.packageManager.checkSignatures(context.packageName, other) == PackageManager.SIGNATURE_MATCH
}

/** Android supplies callingPackage only for the activity-result request. */
class SettingsExportActivity : ComponentActivity() {
    private var dialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setResult(Activity.RESULT_CANCELED)

        if (!SettingsMigrationIdentity.isTrustedTarget(this, callingPackage)) {
            finish()
            return
        }
        val publicKey = intent.getByteArrayExtra(EXTRA_PUBLIC_KEY)
        val nonce = intent.getByteArrayExtra(EXTRA_NONCE)
        if (publicKey == null || publicKey.isEmpty() || publicKey.size > SettingsMigrationCipher.MAX_PUBLIC_KEY_BYTES ||
            nonce == null || nonce.size != SettingsMigrationCipher.REQUEST_NONCE_BYTES
        ) {
            finish()
            return
        }

        dialog =
            AlertDialog.Builder(this)
                .setTitle("JSOS-Daten übertragen")
                .setMessage(
                    "Serveradressen, Gateway-Tokens und gespeicherte API-Schlüssel " +
                        "an dein neues JSOS auf diesem Gerät übertragen?",
                )
                .setPositiveButton("Übertragen") { _, _ -> export(publicKey, nonce) }
                .setNegativeButton("Abbrechen") { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show()
                .also { it.getButton(AlertDialog.BUTTON_POSITIVE).filterTouchesWhenObscured = true }
    }

    private fun export(publicKey: ByteArray, nonce: ByteArray) {
        lifecycleScope.launch {
            try {
                val sealed =
                    withContext(Dispatchers.IO) {
                        val snapshot = CoreSettingsTransfer(applicationContext).exportSnapshot()
                        try {
                            SettingsMigrationCipher.seal(publicKey, nonce, snapshot)
                        } finally {
                            snapshot.fill(0)
                        }
                    }
                setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_ENVELOPE, sealed))
                finish()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Activity results and logs never expose the failed value.
                finish()
            }
        }
    }

    override fun onDestroy() {
        dialog?.dismiss()
        super.onDestroy()
    }
}

/** Runs before the regular app initializes its gateway and extension clients. */
class SettingsImportActivity : ComponentActivity() {
    private val app: JsosApplication get() = application as JsosApplication
    private var dialog: AlertDialog? = null
    private var request: PendingRequest? = null
    private var busy = false

    private val sourceResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val pending = request
        request = null
        busy = false
        val envelope = result.data?.getByteArrayExtra(EXTRA_ENVELOPE)
        if (
            result.resultCode != Activity.RESULT_OK ||
            pending == null ||
            envelope == null ||
            envelope.size > SettingsMigrationCipher.MAX_SEALED_BYTES ||
            SystemClock.elapsedRealtime() - pending.createdAtMs > REQUEST_TTL_MS ||
            !SettingsMigrationIdentity.hasTrustedSource(this)
        ) {
            showOffer("Die Übertragung ist abgebrochen oder abgelaufen. Du kannst sie erneut starten.")
        } else {
            importAndFinish(pending, envelope)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (packageName != SettingsMigrationIdentity.TARGET_PACKAGE) {
            finish()
            return
        }
        if (CoreSettingsTransfer(this).hasPendingImport()) {
            finishPendingImport()
        } else {
            showOffer("Übernimm deine gespeicherten Serveradressen und Zugänge aus der bisherigen JSOS-App.")
        }
    }

    private fun showOffer(message: String) {
        dialog?.dismiss()
        dialog =
            AlertDialog.Builder(this)
                .setTitle("JSOS-Daten übernehmen")
                .setMessage(message)
                .setPositiveButton("Übernehmen") { _, _ -> requestExport() }
                .setNegativeButton("Neu einrichten") { _, _ ->
                    if (CoreSettingsTransfer(this).hasPendingImport()) {
                        finishPendingImport()
                    } else {
                        openJsos()
                    }
                }
                .setOnCancelListener { finish() }
                .show()
                .also { it.getButton(AlertDialog.BUTTON_POSITIVE).filterTouchesWhenObscured = true }
    }

    private fun requestExport() {
        if (busy) return
        if (!SettingsMigrationIdentity.hasTrustedSource(this)) {
            showOffer("Die bisherige JSOS-App mit passender Signatur ist für die Übernahme nicht erreichbar.")
            return
        }
        busy = true
        showProgress()
        lifecycleScope.launch {
            try {
                val pending =
                    withContext(Dispatchers.IO) {
                        PendingRequest(
                            keys = SettingsMigrationCipher.generateKeyPair(),
                            nonce = ByteArray(SettingsMigrationCipher.REQUEST_NONCE_BYTES).also(SecureRandom()::nextBytes),
                            createdAtMs = SystemClock.elapsedRealtime(),
                        )
                    }
                request = pending
                dialog?.dismiss()
                sourceResult.launch(
                    Intent()
                        .setClassName(SettingsMigrationIdentity.SOURCE_PACKAGE, SettingsExportActivity::class.java.name)
                        .putExtra(EXTRA_PUBLIC_KEY, pending.keys.public.encoded)
                        .putExtra(EXTRA_NONCE, pending.nonce),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                request = null
                busy = false
                showOffer("Die Übernahmefunktion der bisherigen App war nicht erreichbar.")
            }
        }
    }

    private fun importAndFinish(pending: PendingRequest, envelope: ByteArray) {
        applyImport { transfer ->
            val snapshot = SettingsMigrationCipher.open(pending.keys.private, pending.nonce, envelope)
            try {
                transfer.stageImport(snapshot)
            } finally {
                snapshot.fill(0)
            }
        }
    }

    private fun finishPendingImport() = applyImport { }

    private fun applyImport(stage: (CoreSettingsTransfer) -> Unit) {
        if (busy) return
        busy = true
        showProgress()
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    app.migrateBeforeCoreStarts { transfer ->
                        stage(transfer)
                        transfer.completePendingImport()
                    }
                }
                dialog?.dismiss()
                dialog =
                    AlertDialog.Builder(this@SettingsImportActivity)
                        .setTitle("Daten übernommen")
                        .setMessage("Prüfe deine Serververbindungen im neuen JSOS.")
                        .setPositiveButton("Weiter") { _, _ -> openJsos() }
                        .setOnCancelListener { finish() }
                        .show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (CoreSettingsTransfer(this@SettingsImportActivity).hasPendingImport()) {
                    dialog?.dismiss()
                    dialog =
                        AlertDialog.Builder(this@SettingsImportActivity)
                            .setTitle("Übernahme wartet")
                            .setMessage("Die Daten konnten noch nicht vollständig gespeichert werden.")
                            .setPositiveButton("Erneut versuchen") { _, _ -> finishPendingImport() }
                             .setNegativeButton("Ohne Import starten") { _, _ ->
                                 app.skipPendingOnce()
                                 openJsos()
                             }
                            .setOnCancelListener { finish() }
                            .show()
                } else {
                    showOffer("Die Einstellungen konnten nicht sicher übernommen werden.")
                }
            } finally {
                busy = false
            }
        }
    }

    private fun showProgress() {
        dialog?.dismiss()
        dialog =
            AlertDialog.Builder(this)
                .setTitle("JSOS-Daten übernehmen")
                .setMessage("Übernahme wird vorbereitet.")
                .setCancelable(false)
                .show()
    }

    private fun openJsos() {
        app.markSettingsMigrationHandled()
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    override fun onDestroy() {
        request = null
        dialog?.dismiss()
        super.onDestroy()
    }

    private class PendingRequest(
        val keys: KeyPair,
        val nonce: ByteArray,
        val createdAtMs: Long,
    )
}

private const val EXTRA_PUBLIC_KEY = "com.jsos.phone.migration.public_key"
private const val EXTRA_NONCE = "com.jsos.phone.migration.nonce"
private const val EXTRA_ENVELOPE = "com.jsos.phone.migration.envelope"
private const val REQUEST_TTL_MS = 5 * 60_000L
