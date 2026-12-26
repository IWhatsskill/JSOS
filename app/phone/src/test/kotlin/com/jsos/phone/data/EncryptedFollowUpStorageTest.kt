package com.jsos.phone.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.openclaw.ChatQueueMode
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.DeviceIdentity
import com.jsos.core.openclaw.FakeGateway
import com.jsos.core.openclaw.FollowUpState
import com.jsos.core.openclaw.InMemoryIdentityStore
import com.jsos.core.openclaw.OpenClawClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

@RunWith(AndroidJUnit4::class)
class EncryptedFollowUpStorageTest {
    @get:Rule val folder = TemporaryFolder()
    private val bucket = "a".repeat(43)
    private val other = "b".repeat(43)
    private val text = "Private test question · Grüße ☕".encodeToByteArray()

    // A real ephemeral AES key exercises the storage boundary without a device Keystore.
    private class TestCipher : SecretCipher {
        private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun encrypt(plain: ByteArray): String {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(plain))
        }

        override fun decrypt(stored: String): ByteArray {
            val bytes = Base64.getDecoder().decode(stored)
            return Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
                doFinal(bytes, 12, bytes.size - 12)
            }
        }
    }

    @Test fun encryptedFilesSurviveReopenAndDeleteOnlyTheirOwnAccount() {
        val cipher = TestCipher()
        val first = EncryptedFollowUpStorage(folder.root, cipher)
        assertNull(first.read(bucket))
        first.replace(bucket, text)
        val file = folder.root.listFiles()!!.single()
        val encrypted = file.readText()
        assertFalse(encrypted.contains("Private test question"))
        assertFalse(encrypted.contains("Grüße"))
        assertFalse(file.name.contains("question"))
        first.replace(bucket, text)
        assertFalse(encrypted == file.readText())
        val next = EncryptedFollowUpStorage(folder.root, cipher)
        assertArrayEquals(text, next.read(bucket))
        assertNull(next.read(other))
        next.replace(other, "another".encodeToByteArray())
        next.replace(bucket, null)
        assertNull(next.read(bucket))
        assertArrayEquals("another".encodeToByteArray(), next.read(other))
        next.replace(other, null)
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test fun tamperedCiphertextOrWrongKeyNeverReturnsQuestionText() {
        val first = EncryptedFollowUpStorage(folder.root, TestCipher())
        first.replace(bucket, text)
        assertTrue(runCatching { EncryptedFollowUpStorage(folder.root, TestCipher()).read(bucket) }.isFailure)
        val file = folder.root.listFiles()!!.single()
        val bytes = Base64.getDecoder().decode(file.readText())
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        file.writeText(Base64.getEncoder().encodeToString(bytes))
        assertTrue(runCatching { first.read(bucket) }.isFailure)
        assertTrue(runCatching { first.replace("../outside", text) }.isFailure)
    }

    @Test fun isolationRetainsOnlyCiphertextAndDoesNotBlockTheNextQuestion() {
        var count = 0
        val store = EncryptedFollowUpStorage(folder.root, TestCipher()) { count++ }
        store.replace(bucket, text)
        val before = folder.root.listFiles()!!.single().readBytes()
        assertTrue(store.quarantine(bucket))
        assertEquals(1, count)
        assertArrayEquals(before, folder.root.listFiles()!!.single().readBytes())
        store.replace(bucket, byteArrayOf(1, 2))
        assertArrayEquals(byteArrayOf(1, 2), store.read(bucket))
    }

    @Test fun failedEncryptionLeavesLastCommittedSnapshotIntact() {
        val cipher = TestCipher()
        val storage = EncryptedFollowUpStorage(folder.root, cipher)
        storage.replace(bucket, text)
        val broken = object : SecretCipher by cipher {
            override fun encrypt(plain: ByteArray): String = error("Storage unavailable")
        }
        assertTrue(runCatching { EncryptedFollowUpStorage(folder.root, broken).replace(bucket, byteArrayOf(1)) }.isFailure)
        assertArrayEquals(text, storage.read(bucket))
        assertTrue(folder.root.listFiles()!!.size == 1)
    }

    @Test fun encryptedQueueAcrossTwoClientProcessesAndCompletion() = runBlocking<Unit> {
        val gateway = FakeGateway()
        val cipher = TestCipher()
        val device = InMemoryIdentityStore()
        fun create() = OpenClawClient(
            identity = DeviceIdentity.load(device),
            followUpStorage = EncryptedFollowUpStorage(folder.root, cipher),
            requestTimeoutMs = 3_000,
        )
        var client = create()
        val question = "Which planet has rings?"
        val config = gateway.start()
        suspend fun connect() {
            client.connect(config)
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            client.loadHistory()
        }
        try {
            connect()
            assertTrue(client.sendMessage("First"))
            assertTrue(client.sendMessage(question, localMessageId = null, queueMode = ChatQueueMode.FollowUp))
            val saved = folder.root.listFiles()!!.single()
            assertFalse(saved.readText().contains(question))
            assertFalse(saved.name.contains(gateway.mainSessionKey))
            assertEquals(2, gateway.chatSends.size)

            client.close()
            gateway.enqueueUpgrade()
            client = create()
            connect()
            val restored = client.messages.value.single { it.content == question }
            assertEquals(FollowUpState.Checking, restored.followUp)
            assertFalse(client.sendMessage(question))
            assertEquals(2, gateway.chatSends.size)

            gateway.pushChatEvent("run-2", "final", "Saturn")
            withTimeout(5_000) { client.messages.first { rows -> rows.any { it.content == "Saturn" } } }
            withTimeout(5_000) { while (folder.root.listFiles()!!.isNotEmpty()) delay(10) }
            assertEquals(2, gateway.chatSends.size)
            assertEquals(1, client.messages.value.count { it.content == "Saturn" })
        } finally {
            client.close()
            gateway.close()
        }
    }
}
