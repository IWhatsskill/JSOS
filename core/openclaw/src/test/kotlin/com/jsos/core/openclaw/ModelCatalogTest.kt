package com.jsos.core.openclaw

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ModelCatalogTest {
    @Test
    fun `parses gateway models, skips unavailable ones and flags the current`() {
        val parsed = ModelCatalog.parse(FakeGateway.modelsPayload())

        assertEquals(listOf("anthropic/claude-opus-5", "openai/gpt-5.5"), parsed.options.map { it.ref })
        assertEquals(listOf("anthropic", "openai"), parsed.options.map { it.provider })
        assertEquals("GPT 5.5", parsed.options.last().label)
        assertEquals("/model anthropic/claude-opus-5", parsed.options.first().command)
        assertEquals("openai/gpt-5.5", parsed.currentRef)
        assertEquals("GPT 5.5", parsed.currentLabel)
    }

    @Test
    fun `merges the public fallback without duplicates`() {
        val merged = ModelCatalog.mergeWithFallback(listOf(ModelOption("Custom", "/model openai/gpt-5.5", "openai")))

        assertEquals(1, merged.size)
        assertEquals("Custom", merged.single().label)
    }

    @Test
    fun `resolves exact refs before aliases and does not infer from an ambiguous id or a label`() {
        val options = ModelCatalog.DEFAULT_OPTIONS
        val colliding = options + ModelOption("Other model", "/model vendor/gpt-5.5", "vendor")

        assertEquals("GPT-5.5" to "openai/gpt-5.5", ModelCatalog.resolveCurrent(options, "gpt-5.5", null))
        assertEquals("Other model" to "vendor/gpt-5.5", ModelCatalog.resolveCurrent(colliding, "vendor/gpt-5.5", null))
        assertNull(ModelCatalog.resolveCurrent(colliding, "gpt-5.5", null))
        assertNull(ModelCatalog.resolveCurrent(options, null, "qwen 397b"))
        assertEquals("mystery" to "vendor/mystery", ModelCatalog.resolveCurrent(options, "vendor/mystery", null))
        assertNull(ModelCatalog.resolveCurrent(options, null, null))
        assertEquals("openai/gpt-5.5", ModelCatalog.refFromSlashCommand("/model openai/gpt-5.5"))
        assertNull(ModelCatalog.refFromSlashCommand("/reset"))
    }

    @Test
    fun `normalizes automatic and ultrafast session settings`() {
        val key = "agent:main:main"
        for ((reported, mode) in listOf("auto" to "auto", "ultrafast" to "ultrafast", "ultra" to "ultrafast")) {
            val payload =
                buildJsonObject {
                    putJsonArray("sessions") {
                        add(buildJsonObject {
                            put("key", key)
                            put("fastMode", reported)
                        })
                    }
                }
            assertEquals(mode, ModelCatalog.sessionModelSettings(payload, key).fastMode)
        }
    }

    @Test
    fun `uses only the selected session with gateway defaults for omitted settings`() {
        val payload = buildJsonObject {
            putJsonObject("defaults") {
                put("modelProvider", "default")
                put("model", "shared")
                put("thinkingDefault", "medium")
                put("fastMode", false)
            }
            putJsonArray("sessions") {
                add(buildJsonObject {
                    put("key", "agent:main:main")
                    put("modelProvider", "other")
                    put("model", "shared")
                    put("thinkingLevel", "high")
                    put("fastMode", true)
                })
                add(buildJsonObject { put("key", "agent:main:other") })
                add(buildJsonObject { put("key", "agent:main:moved"); put("agentId", "other") })
            }
        }
        val moved = ModelCatalog.sessionModelSettings(payload, "agent:main:moved", allowScopedDefaults = true, requestedAgent = "main")
        assertEquals("other", moved.reportedAgent)
        assertNull(moved.ref)
        assertNull(moved.thinkingLevel)
        val active = ModelCatalog.sessionModelSettings(payload, "agent:main:main")
        assertEquals("other/shared", active.ref)
        assertEquals("high", active.thinkingLevel)
        assertEquals("on", active.fastMode)
        val defaults = ModelCatalog.sessionModelSettings(payload, "agent:main:other")
        assertEquals("default/shared", defaults.ref)
        assertEquals("medium", defaults.thinkingLevel)
        assertEquals("off", defaults.fastMode)
        assertNull(ModelCatalog.sessionModelSettings(payload, "agent:missing:main").ref)
        val scoped = ModelCatalog.sessionModelSettings(payload, "agent:missing:main", allowScopedDefaults = true)
        assertEquals("default/shared", scoped.ref)
        assertEquals("medium", scoped.thinkingLevel)
        assertEquals("off", scoped.fastMode)
    }
}
