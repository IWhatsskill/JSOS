package com.jsos.phone.data.migration

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import com.jsos.core.openclaw.GatewayUrl
import com.jsos.phone.data.GatewaySettingsStore
import com.jsos.phone.data.KeystoreSecretCipher
import com.jsos.phone.data.RokidCredentialStore
import com.jsos.phone.data.SecretCipher
import com.jsos.phone.data.TtsSettingsStore
import java.net.URI
import java.util.Locale

/** In-place upgrade of the signed public V1 package. No exported component and no cross-app access. */
internal class LegacyPublicUpgrade(
    private val context: Context,
    private val destinationCipher: SecretCipher,
    private val decryptLegacy: (String) -> ByteArray,
) {
    private fun prefs(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val old = prefs("jsos")
    private val secrets = prefs("jsos_secure")

    fun importIntoEmptyStores(onError: (String) -> Unit = {}) {
        if (context.packageName != "com.jsos.phone") return
        migrate("Gateway", prefs(GatewaySettingsStore.PREFS_NAME), onError) { edit ->
            val host = old.getString("openclaw_host", null)?.trim()?.takeIf(String::isNotEmpty) ?: return@migrate false
            val port = old.getString("openclaw_port", null)?.takeIf(String::isNotBlank)?.let {
                requireNotNull(it.toIntOrNull()?.takeIf { port -> port in 1..65535 })
            } ?: GatewayUrl.DEFAULT_PORT
            val url = GatewayUrl.webSocketUrl(host, port)
            val parsed = URI(url)
            require(parsed.host != null && parsed.userInfo == null && parsed.scheme.lowercase(Locale.ROOT) in setOf("wss", "ws"))
            edit.putString(GatewaySettingsStore.KEY_HOST, url)
            copySecret(edit, "openclaw_token", GatewaySettingsStore.KEY_TOKEN)
            true
        }
        migrate("Sprache", prefs(TtsSettingsStore.PREFS_NAME), onError) { edit ->
            val eleven = copySecret(edit, "tts_api_key", TtsSettingsStore.KEY_ELEVENLABS_KEY)
            val openAi = copySecret(edit, "openai_api_key", TtsSettingsStore.KEY_OPENAI_KEY)
            if (!eleven && !openAi && listOf("tts_enabled", "tts_provider", "tts_speed", "tts_voice_id",
                    "tts_voice_name", "openai_tts_model", "openai_tts_voice").none(old::contains)) return@migrate false
            when (old.getString("tts_provider", "elevenlabs")?.lowercase(Locale.ROOT)) {
                "openai" -> edit.putString(TtsSettingsStore.KEY_PROVIDER, "OPENAI")
                "elevenlabs" -> edit.putString(TtsSettingsStore.KEY_PROVIDER, "ELEVENLABS")
            }
            mapOf("tts_voice_id" to TtsSettingsStore.KEY_ELEVENLABS_VOICE_ID,
                "tts_voice_name" to TtsSettingsStore.KEY_ELEVENLABS_VOICE_NAME, "openai_tts_model" to TtsSettingsStore.KEY_OPENAI_MODEL,
                "openai_tts_voice" to TtsSettingsStore.KEY_OPENAI_VOICE).forEach { (from, to) ->
                old.getString(from, null)?.takeIf(String::isNotBlank)?.let { edit.putString(to, it) }
            }
            if (old.contains("tts_speed")) edit.putFloat(TtsSettingsStore.KEY_SPEED, old.getFloat("tts_speed", 1f))
            val route = if (old.getBoolean("tts_enabled", false)) old.getString("watch_voice_output_route", "GLASSES") else "OFF"
            edit.putString(TtsSettingsStore.KEY_OUTPUT, route?.takeIf { it == "PHONE" || it == "GLASSES" } ?: "OFF")
            true
        }
        migrate("Brille", prefs(RokidCredentialStore.PREFS_NAME), onError) { edit ->
            val access = copySecret(edit, "rokid_runtime_access_key", RokidCredentialStore.KEY_ACCESS, allowOldPlain = false)
            val secret = copySecret(edit, "rokid_runtime_client_secret", RokidCredentialStore.KEY_SECRET, allowOldPlain = false)
            require(access == secret)
            access
        }
    }

    private fun copySecret(edit: SharedPreferences.Editor, from: String, to: String, allowOldPlain: Boolean = true): Boolean {
        val encrypted = secrets.getString(from, null)
        val plain = when {
            !encrypted.isNullOrBlank() -> decryptLegacy(encrypted)
            allowOldPlain -> old.getString(from, null)?.toByteArray(Charsets.UTF_8)
            else -> null
        } ?: return false
        try {
            if (plain.isEmpty()) return false
            edit.putString(to, destinationCipher.encrypt(plain))
            return true
        } finally {
            plain.fill(0)
        }
    }

    @SuppressLint("ApplySharedPref", "UseKtx")
    private fun migrate(label: String, target: SharedPreferences, error: (String) -> Unit,
                        prepare: (SharedPreferences.Editor) -> Boolean) {
        if (target.all.isNotEmpty()) return
        // Commit the group together, only after all of its secrets were successfully re-encrypted.
        try {
            val edit = target.edit()
            if (prepare(edit) && !edit.putBoolean("legacy_public_imported", true).commit()) error(label)
        } catch (_: Exception) {
            error(label)
        }
    }

    companion object {
        fun run(context: Context, cipher: SecretCipher, log: (String) -> Unit) {
            if (context.packageName != "com.jsos.phone") return
            val previous by lazy { KeystoreSecretCipher("jsos.runtime.secrets.v1") }
            LegacyPublicUpgrade(context, cipher) { previous.decrypt(it) }.importIntoEmptyStores { label ->
                log("V1-Einstellungen für $label konnten nicht übernommen werden.")
            }
        }
    }
}
