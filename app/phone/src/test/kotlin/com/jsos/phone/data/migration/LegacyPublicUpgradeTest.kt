package com.jsos.phone.data.migration

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.jsos.phone.data.GatewaySettingsStore
import com.jsos.phone.data.RokidCredentialStore
import com.jsos.phone.data.SecretCipher
import com.jsos.phone.data.TtsSettingsStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LegacyPublicUpgradeTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private fun asPackage(id: String) = object : ContextWrapper(app) { override fun getPackageName() = id }
    private fun prefs(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE)
    private fun cipher(seed: Int) = object : SecretCipher {
        val key = SecretKeySpec(ByteArray(32) { (it + seed).toByte() }, "AES")
        override fun encrypt(plain: ByteArray): String {
            val aes = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            return Base64.getEncoder().encodeToString(aes.iv) + ":" + Base64.getEncoder().encodeToString(aes.doFinal(plain))
        }
        override fun decrypt(stored: String): ByteArray {
            val (iv, body) = stored.split(":", limit = 2)
            return Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.getDecoder().decode(iv)))
            }.doFinal(Base64.getDecoder().decode(body))
        }
    }
    private val oldCipher = cipher(1)
    private val newCipher = cipher(2)
    private fun runUpgrade(id: String = "com.jsos.phone", decrypt: (String) -> ByteArray = oldCipher::decrypt): List<String> {
        val issues = mutableListOf<String>()
        LegacyPublicUpgrade(asPackage(id), newCipher, decrypt).importIntoEmptyStores(issues::add)
        return issues
    }

    @Test fun signedPackageUpdateImportsKnownSettingsAndPreservesLegacyBytes() {
        val legacy = prefs("jsos")
        legacy.edit().putString("openclaw_host", "gateway.example.test").putString("openclaw_port", "19100")
            .putString("tts_provider","openai").putBoolean("tts_enabled",true).putString("watch_voice_output_route","PHONE").apply()
        val entries = mapOf("openclaw_token" to "test-token", "openai_api_key" to "test-api",
            "tts_api_key" to "test-voice", "rokid_runtime_access_key" to "test-key", "rokid_runtime_client_secret" to "test-secret")
        val secrets = prefs("jsos_secure")
        for ((key,value) in entries) secrets.edit().putString(key,oldCipher.encrypt(value.toByteArray())).apply()
        val original = secrets.all.toMap()
        assertTrue(runUpgrade("com.jsos.phone.v2").isEmpty())
        assertTrue(prefs(GatewaySettingsStore.PREFS_NAME).all.isEmpty())
        assertTrue(runUpgrade().isEmpty())
        val gateway = prefs(GatewaySettingsStore.PREFS_NAME)
        assertEquals("ws://gateway.example.test:19100",gateway.getString(GatewaySettingsStore.KEY_HOST,null))
        fun recovered(store: String,key: String) = newCipher.decrypt(prefs(store).getString(key,null)!!).toString(Charsets.UTF_8)
        assertEquals("test-token",recovered(GatewaySettingsStore.PREFS_NAME,GatewaySettingsStore.KEY_TOKEN))
        assertEquals("test-key",recovered(RokidCredentialStore.PREFS_NAME,RokidCredentialStore.KEY_ACCESS))
        assertEquals("test-secret",recovered(RokidCredentialStore.PREFS_NAME,RokidCredentialStore.KEY_SECRET))
        assertEquals("test-api",recovered(TtsSettingsStore.PREFS_NAME,TtsSettingsStore.KEY_OPENAI_KEY))
        assertEquals("test-voice",recovered(TtsSettingsStore.PREFS_NAME,TtsSettingsStore.KEY_ELEVENLABS_KEY))
        assertEquals("PHONE", prefs(TtsSettingsStore.PREFS_NAME).getString(TtsSettingsStore.KEY_OUTPUT,null))
        assertEquals("OPENAI", prefs(TtsSettingsStore.PREFS_NAME).getString(TtsSettingsStore.KEY_PROVIDER,null))
        assertEquals(original,secrets.all)
        prefs(RokidCredentialStore.PREFS_NAME).edit().remove(RokidCredentialStore.KEY_ACCESS).remove(RokidCredentialStore.KEY_SECRET).apply()
        assertTrue(runUpgrade().isEmpty())
        assertFalse(prefs(RokidCredentialStore.PREFS_NAME).contains(RokidCredentialStore.KEY_ACCESS))
        gateway.edit().putString(GatewaySettingsStore.KEY_HOST,"wss://changed.example.test").apply()
        runUpgrade()
        assertEquals("wss://changed.example.test",gateway.getString(GatewaySettingsStore.KEY_HOST,null))
    }

    @Test fun freshProfileStaysEmptyAndMissingKeyDoesNotLeavePartialHost() {
        assertTrue(runUpgrade().isEmpty())
        val dest = prefs(GatewaySettingsStore.PREFS_NAME)
        assertTrue(dest.all.isEmpty())
        assertTrue(prefs(TtsSettingsStore.PREFS_NAME).all.isEmpty())
        prefs("jsos").edit().putString("openclaw_host","wss://gateway.example.test/a").apply()
        prefs("jsos_secure").edit().putString("openclaw_token",oldCipher.encrypt("test".toByteArray())).apply()
        assertEquals(listOf("Gateway"),runUpgrade { error("fixture unusable key") })
        assertTrue(dest.all.isEmpty())
        assertTrue(runUpgrade().isEmpty())
        assertEquals("wss://gateway.example.test/a",dest.getString(GatewaySettingsStore.KEY_HOST,null))
    }
}
