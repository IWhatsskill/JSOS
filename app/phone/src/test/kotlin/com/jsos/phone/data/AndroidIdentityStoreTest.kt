package com.jsos.phone.data

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.openclaw.DeviceIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidIdentityStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val cipher = FakeSecretCipher()
    private val prefs = context.getSharedPreferences(AndroidIdentityStore.PREFS_NAME, Context.MODE_PRIVATE)
    private val store = AndroidIdentityStore(context, cipher)

    @Before
    fun clearPrefs() {
        prefs.edit { clear() }
    }

    @Test
    fun `values round trip and are encrypted at rest`() {
        store.write("seed", "secret-seed")

        assertEquals("secret-seed", store.read("seed"))
        val raw = prefs.getString("seed", null)
        assertNotEquals("secret-seed", raw)
        assertTrue(raw.orEmpty().startsWith(FakeSecretCipher.PREFIX))
    }

    @Test
    fun `null removes the value`() {
        store.write("token", "t")

        store.write("token", null)

        assertNull(store.read("token"))
        assertFalse(prefs.contains("token"))
    }

    @Test
    fun `an unreadable value reads as absent and is dropped`() {
        prefs.edit { putString("seed", "garbage-from-another-keystore") }

        assertNull(store.read("seed"))
        assertFalse(prefs.contains("seed"))
    }

    @Test
    fun `the device identity survives a restart`() {
        val first = DeviceIdentity.load(AndroidIdentityStore(context, cipher))

        val second = DeviceIdentity.load(AndroidIdentityStore(context, cipher))

        assertEquals(first.deviceId, second.deviceId)
        assertEquals(first.publicKeyBase64Url, second.publicKeyBase64Url)
    }
}
