package com.jsos.phone.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.jsos.core.openclaw.IdentityStore
import com.jsos.core.openclaw.DeviceIdentity
import com.jsos.core.openclaw.InMemoryIdentityStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Private, encrypted device identity. A failed read is distinct from a missing entry.
 * Keep the original value and retry after the phone has been unlocked.
 */
class AndroidIdentityStore(
    context: Context,
    private val cipher: SecretCipher,
    private val log: (String) -> Unit = {},
    private val unlocked: () -> Boolean = {
        context.getSystemService(android.os.UserManager::class.java).isUserUnlocked &&
            !context.getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked
    },
) : IdentityStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val failures = MutableStateFlow(0)
    internal val unreadableAttempts = failures.asStateFlow()

    @Synchronized
    internal fun loadDevice(): DeviceIdentity? =
        try {
            DeviceIdentity.load(this).also { failures.value = 0 }
        } catch (_: Exception) {
            if (prefs.contains(DeviceIdentity.KEY_PRIVATE_SEED)) {
                failures.value = if (unlocked()) (failures.value.coerceAtLeast(0) + 1).coerceAtMost(2) else LOCKED
            }
            null
        }

    /** Called on IO only after the user explicitly confirms recovery in Gateway settings. */
    @Synchronized
    @android.annotation.SuppressLint("ApplySharedPref", "UseKtx")
    internal fun recoverAfterConfirmation(): DeviceIdentity? {
        if (failures.value < 2 || !unlocked()) return null
        // A key temporarily locked by Android may work again. Always prefer the original.
        loadDevice()?.let { return it }
        val keys = listOf(DeviceIdentity.KEY_PRIVATE_SEED, DeviceIdentity.KEY_PUBLIC_KEY, DeviceIdentity.KEY_DEVICE_TOKEN)
        val existing = prefs.all.filterKeys { it in keys || it.startsWith("personal_v1_") }
        if (existing[DeviceIdentity.KEY_PRIVATE_SEED] !is String || existing.values.any { it !is String }) return null
        val temp = InMemoryIdentityStore()
        val candidate = DeviceIdentity.load(temp)
        val encrypted = keys.take(2).associateWith { key ->
            val raw = checkNotNull(temp.read(key)).encodeToByteArray()
            try {
                cipher.encrypt(raw).also { check(cipher.decrypt(it).contentEquals(raw)) }
            } finally {
                raw.fill(0)
            }
        }
        if (!unlocked() || existing != prefs.all.filterKeys { it in keys || it.startsWith("personal_v1_") }) return null
        val prefix = "isolated_" + java.util.UUID.randomUUID() + "_"
        // Move the unreadable encrypted values aside in the same atomic preferences transaction.
        val edit = prefs.edit()
        existing.forEach { (k, v) -> edit.putString(prefix + k, v as String).remove(k) }
        encrypted.forEach { (k, v) -> edit.putString(k, v) }
        val restored = if (edit.commit()) runCatching { DeviceIdentity.load(this) }.getOrNull() else null
        if (restored == null || restored.deviceId != candidate.deviceId) {
            val undo = prefs.edit()
            encrypted.keys.forEach { undo.remove(it) }
            existing.forEach { (k, v) -> undo.putString(k, v as String) }
            check(undo.commit())
            return null
        }
        failures.value = 0
        return restored
    }

    @Synchronized
    override fun read(key: String): String? {
        val stored = prefs.getString(key, null) ?: return null
        return runCatching { String(cipher.decrypt(stored), Charsets.UTF_8) }.getOrElse {
            log("identity unavailable; stored value retained")
            throw IllegalStateException("Device identity is locked. Unlock the phone and retry.")
        }
    }

    @Synchronized
    override fun write(
        key: String,
        value: String?,
    ) {
        prefs.edit {
            if (value == null) {
                remove(key)
            } else {
                putString(key, cipher.encrypt(value.toByteArray(Charsets.UTF_8)))
            }
        }
    }

    companion object {
        private const val LOCKED = -1
        const val PREFS_NAME = "jsos_v2_identity"
    }
}
