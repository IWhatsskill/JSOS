package com.jsos.phone.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneAttachmentContentTest {
    @Test
    fun decodesSelectedUtf8FileAndRejectsBinaryOrOversizedInput() {
        val expected = listOf("Zwei", "Zeilen").joinToString(10.toChar().toString())
        val withBom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + expected.toByteArray(Charsets.UTF_8)
        assertEquals(expected, PhoneAttachmentContent.readText(withBom.inputStream()))
        assertTrue(runCatching { PhoneAttachmentContent.readText(byteArrayOf(1, 0).inputStream()) }.isFailure)
        assertTrue(runCatching { PhoneAttachmentContent.readText(ByteArray(65537) { 65 }.inputStream()) }.isFailure)
    }
}
