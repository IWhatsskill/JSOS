package com.jsos.extension.phone

import org.junit.Assert.assertEquals
import org.junit.Test

class CoreExtensionsTest {
    @Test
    fun `extensions registered as services are found, in a stable order`() {
        assertEquals(listOf("a-test", "b-test"), CoreExtensions.load().map { it.id })
    }
}

class FirstTestExtension : CoreExtension {
    override val id = "b-test"

    override fun start(host: ExtensionHost) = Unit
}

class SecondTestExtension : CoreExtension {
    override val id = "a-test"

    override fun start(host: ExtensionHost) = Unit
}
