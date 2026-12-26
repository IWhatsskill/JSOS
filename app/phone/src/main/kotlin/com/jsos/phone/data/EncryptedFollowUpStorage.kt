package com.jsos.phone.data

import android.util.AtomicFile
import com.jsos.core.openclaw.FollowUpStorage
import java.io.File
import java.io.FileNotFoundException

/** One opaque, device-local file per authenticated gateway account, excluded from Android backup. */
internal class EncryptedFollowUpStorage(
    private val directory: File,
    private val cipher: SecretCipher,
    private val onIsolated: () -> Unit = {},
) : FollowUpStorage {
    private fun file(bucket: String): AtomicFile {
        require(bucket.matches(Regex("[A-Za-z0-9_-]{43}")))
        return AtomicFile(File(directory, "follow-ups-$bucket.bin"))
    }

    override fun read(bucket: String): ByteArray? {
        val file = file(bucket)
        val encoded = try {
            file.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (missing: FileNotFoundException) {
            if (file.baseFile.exists()) throw missing
            return null
        }
        return cipher.decrypt(encoded)
    }

    override fun quarantine(bucket: String): Boolean {
        val original = file(bucket).baseFile
        if (!original.isFile || original.canonicalFile != original.absoluteFile) return false
        val isolated = File(directory, "unreadable-" + java.util.UUID.randomUUID() + ".bin")
        val moved = !isolated.exists() && original.renameTo(isolated) && isolated.isFile && !original.exists()
        if (moved) onIsolated()
        return moved
    }

    override fun replace(bucket: String, data: ByteArray?) {
        val file = file(bucket)
        if (data == null) {
            file.delete()
            check(!file.baseFile.exists())
            return
        }
        val encrypted = cipher.encrypt(data).toByteArray(Charsets.UTF_8)
        val out = file.startWrite()
        try {
            out.write(encrypted)
            file.finishWrite(out)
        } catch (failure: Exception) {
            file.failWrite(out)
            throw failure
        }
        // AtomicFile can log a failed rename without throwing. Require the exact ciphertext on disk.
        check(file.readFully().contentEquals(encrypted))
    }
}
