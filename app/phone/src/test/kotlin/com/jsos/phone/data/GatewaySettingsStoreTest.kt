package com.jsos.phone.data

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.phone.core.GatewaySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GatewaySettingsStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val cipher = FakeSecretCipher()
    private val prefs = context.getSharedPreferences(GatewaySettingsStore.PREFS_NAME, Context.MODE_PRIVATE)

    @Before
    fun clearPrefs() {
        prefs.edit { clear() }
    }

    @Test
    fun `starts empty and unconfigured`() {
        val settings = GatewaySettingsStore(context, cipher).settings.value

        assertEquals(GatewaySettings(), settings)
        assertFalse(settings.isConfigured)
    }

    @Test
    fun `save trims, publishes, persists and encrypts the token at rest`() {
        val store = GatewaySettingsStore(context, cipher)

        store.save(GatewaySettings(host = " gateway.example ", token = " tok "))

        assertEquals(GatewaySettings(host = "gateway.example", token = "tok"), store.settings.value)
        assertTrue(store.settings.value.isConfigured)
        assertEquals("gateway.example", prefs.getString(GatewaySettingsStore.KEY_HOST, null))
        val rawToken = prefs.getString(GatewaySettingsStore.KEY_TOKEN, null).orEmpty()
        assertNotEquals("tok", rawToken)
        assertTrue(rawToken.startsWith(FakeSecretCipher.PREFIX))
        assertEquals(store.settings.value, GatewaySettingsStore(context, cipher).settings.value)
    }

    @Test
    fun `an explicit clear removes the token and a failed read preserves the stored bytes`() {
        val store = GatewaySettingsStore(context, cipher)
        store.save(GatewaySettings(host = "h", token = "tok"))

        store.save(GatewaySettings(host = "h", token = ""))
        assertFalse(prefs.contains(GatewaySettingsStore.KEY_TOKEN))

        prefs.edit { putString(GatewaySettingsStore.KEY_TOKEN, "garbage") }
        val locked = GatewaySettingsStore(context, cipher)
        assertEquals("", locked.settings.value.token)
        locked.setRecognitionLocale("de-DE")
        assertEquals("de-DE", prefs.getString(GatewaySettingsStore.KEY_LOCALE, null))
        assertEquals("garbage", prefs.getString(GatewaySettingsStore.KEY_TOKEN,null))
    }
}
