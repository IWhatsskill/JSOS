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
    fun `an unreadable value is never treated as a missing credential`() {
        prefs.edit { putString("seed", "garbage-from-another-keystore") }

        assertTrue(runCatching { store.read("seed") }.isFailure)
        assertEquals("garbage-from-another-keystore", prefs.getString("seed", null))
    }

    @Test
    fun onlyRepeatedUnlockedFailuresPermitExplicitRepairAndNothingElseIsReset() {
        var unlocked = false
        val subject = AndroidIdentityStore(context, cipher, unlocked = { unlocked })
        val key = DeviceIdentity.KEY_PRIVATE_SEED
        prefs.edit { putString(key, "unreadable"); putString("unrelated", "untouched") }
        repeat(4) { assertNull(subject.loadDevice()) }
        assertTrue(subject.unreadableAttempts.value < 1)
        unlocked = true
        assertNull(subject.loadDevice())
        assertNull(subject.recoverAfterConfirmation())
        assertNull(subject.loadDevice())
        assertEquals("unreadable", prefs.getString(key, null))
        unlocked = false
        assertNull(subject.recoverAfterConfirmation())
        unlocked = true
        val replacement = checkNotNull(subject.recoverAfterConfirmation())
        assertEquals(replacement.deviceId, DeviceIdentity.load(AndroidIdentityStore(context, cipher)).deviceId)
        assertTrue(prefs.all.any { it.key.startsWith("isolated_") && it.value == "unreadable" })
        assertEquals("untouched", prefs.getString("unrelated", null))
        assertEquals(0, subject.unreadableAttempts.value)
        assertNull(subject.recoverAfterConfirmation())
    }

    @Test
    fun recoveredOriginalWinsAndEncryptionFailureLeavesCredentialsAlone() {
        val first = DeviceIdentity.load(store)
        val initial = prefs.all.toMap()
        var readable = false
        val intermittent = object : SecretCipher {
            override fun encrypt(plain: ByteArray): String = error("Keystore locked")
            override fun decrypt(stored: String): ByteArray = if (readable) cipher.decrypt(stored) else error("Locked")
        }
        val subject = AndroidIdentityStore(context, intermittent, unlocked = { true })
        repeat(2) { assertNull(subject.loadDevice()) }
        assertTrue(runCatching { subject.recoverAfterConfirmation() }.isFailure)
        assertEquals(initial, prefs.all)
        readable = true
        assertEquals(first.deviceId, subject.recoverAfterConfirmation()?.deviceId)
        assertEquals(initial, prefs.all)
    }

    @Test
    fun `the device identity survives a restart`() {
        val first = DeviceIdentity.load(AndroidIdentityStore(context, cipher))

        val second = DeviceIdentity.load(AndroidIdentityStore(context, cipher))

        assertEquals(first.deviceId, second.deviceId)
        assertEquals(first.publicKeyBase64Url, second.publicKeyBase64Url)
    }
}
