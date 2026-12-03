package com.jsos.core.openclaw

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Gateway model metadata and display order for the current agent. */
object ModelCatalog {
    /** Public defaults shown before the gateway answers or when it lists nothing usable. */
    val DEFAULT_OPTIONS: List<ModelOption> =
        listOf(
            ModelOption("GPT-5.5", "/model openai/gpt-5.5", "openai"),
            ModelOption("Qwen 397B", "/model ollama/qwen3.5:397b-cloud", "ollama / cloud"),
        )

    data class Parsed(
        val options: List<ModelOption>,
        val currentRef: String?,
        val currentLabel: String?,
        val modelThinkingLevels: Map<String, List<String>> = emptyMap(),
    )

    internal data class SessionModelSettings(
        val ref: String? = null,
        val thinkingLevel: String? = null,
        val fastMode: String? = null,
        val effectiveFastMode: String? = null,
        val thinkingLevels: List<String> = emptyList(),
        val reportedAgent: String? = null,
    )

    fun parse(payload: JsonObject?): Parsed {
        val models =
            payload.arrayOrNull("models") ?: return Parsed(emptyList(), payload.currentRef(), payload.currentLabel())
        val seen = linkedSetOf<String>()
        val options = mutableListOf<ModelOption>()
        val thinking = mutableMapOf<String, List<String>>()
        var flaggedRef: String? = null
        var flaggedLabel: String? = null
        for (element in models) {
            val model = element as? JsonObject ?: continue
            val fullRef =
                sequenceOf(model.string("key"), model.string("ref"), model.string("model"), model.string("id"))
                    .filterNotNull().map(String::trim).firstOrNull { it.isFullModelRef() }
            val provider = fullRef?.substringBefore('/') ?: model.string("provider") ?: continue
            val id =
                fullRef?.substringAfter('/')
                    ?: model.string("id")
                    ?: model.string("model")?.takeUnless { '/' in it }
                    ?: model.string("ref")?.takeUnless { '/' in it }
                    ?: model.string("key")?.takeUnless { '/' in it }
                    ?: continue
            val available =
                (model["available"] as? JsonPrimitive)?.let { it.contentOrNull?.toBooleanStrictOrNull() } ?: true
            if (!available || model.boolean("missing")) continue
            val ref = fullRef ?: "$provider/$id"
            if (!seen.add(ref.lowercase())) continue
            val label = model.string("name") ?: model.string("label") ?: id
            options += ModelOption(
                label = label,
                command = "/model $ref",
                description = sourceLabel(provider, id),
                contextWindow = (model.long("contextTokens") ?: model.long("contextWindow"))?.takeIf { it > 0 },
                supportsFastMode = model.string("supportsFastMode")?.toBooleanStrictOrNull(),
                selectable = model.string("manualSelectionAllowed")?.toBooleanStrictOrNull() != false,
                effectiveFastMode = model["effectiveFastMode"].asFastMode(),
            )
            model.thinkingLevels().takeIf { it.isNotEmpty() }?.let { thinking[ref.lowercase()] = it }
            if (model.boolean("current") || model.boolean("active") || model.boolean("selected")) {
                flaggedRef = ref
                flaggedLabel = label
            }
        }
        return Parsed(
            options.sortedBy(ModelOption::provider),
            payload.currentRef() ?: flaggedRef,
            payload.currentLabel() ?: flaggedLabel,
            thinking,
        )
    }

    internal fun sessionModelSettings(
        payload: JsonObject?,
        sessionKey: String,
        allowScopedDefaults: Boolean = false,
        requestedAgent: String? = null,
    ): SessionModelSettings {
        val session = payload.arrayOrNull("sessions")
            ?.filterIsInstance<JsonObject>()
            ?.firstOrNull { (it.string("key") ?: it.string("sessionKey")) == sessionKey }
        if (session == null && !allowScopedDefaults) return SessionModelSettings()
        val reportedAgent = session.string("agentId")?.trim()?.takeIf(String::isNotEmpty)
        val defaults = payload.objectOrNull("defaults")?.takeUnless {
            reportedAgent != null && requestedAgent != null && !reportedAgent.equals(requestedAgent, ignoreCase = true)
        }
        return SessionModelSettings(
            reportedAgent = reportedAgent,
            ref = session.modelRef() ?: defaults.modelRef(),
            thinkingLevel = session.string("thinkingLevel").asThinkingLevel()
                ?: defaults.string("thinkingLevel").asThinkingLevel()
                ?: defaults.string("thinkingDefault").asThinkingLevel(),
            fastMode =
                if (session != null && "fastMode" in session) session["fastMode"].asFastMode()
                else defaults?.get("fastMode").asFastMode(),
            effectiveFastMode = session?.get("effectiveFastMode").asFastMode(),
            thinkingLevels = session?.thinkingLevels().orEmpty(),
        )
    }

    private fun JsonObject?.modelRef(): String? {
        val reportedRef = string("modelRef")?.trim()?.takeIf(String::isNotBlank)
        val model = string("model")?.trim()?.takeIf(String::isNotBlank)
        val fullRef = sequenceOf(reportedRef, model).filterNotNull().firstOrNull { it.isFullModelRef() }
        if (fullRef != null) return fullRef
        val id = (reportedRef ?: model)?.takeUnless { '/' in it } ?: return null
        val provider = string("modelProvider")?.trim()?.takeIf(String::isNotBlank)
        return if (provider == null) id else "$provider/$id"
    }

    private fun String.isFullModelRef(): Boolean =
        '/' in this && substringBefore('/').isNotBlank() && substringAfter('/').isNotBlank()

    private fun String?.asThinkingLevel(): String? =
        this?.trim()?.lowercase()?.takeIf { thinkingLevelPattern.matches(it) }

    private val thinkingLevelPattern = Regex("[a-z0-9_-]{1,32}")

    private fun JsonObject.thinkingLevels(): List<String> =
        arrayOrNull("thinkingLevels").orEmpty().mapNotNull {
            when (it) {
                is JsonPrimitive -> it.contentOrNull
                is JsonObject -> it.string("id") ?: it.string("value") ?: it.string("level")
                else -> null
            }.asThinkingLevel()
        }.distinct()

    private fun JsonElement?.asFastMode(): String? =
        when ((this as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase()) {
            "true", "on" -> "on"
            "false", "off" -> "off"
            "auto", "automatic" -> "auto"
            "ultra", "ultrafast" -> "ultrafast"
            "default", "inherit" -> "default"
            else -> null
        }

    /** Gateway options plus the public OpenAI fallback, without duplicates. */
    fun mergeWithFallback(options: List<ModelOption>): List<ModelOption> {
        val seen = linkedSetOf<String>()
        val merged = mutableListOf<ModelOption>()
        val fallback = DEFAULT_OPTIONS.filter { it.ref.startsWith("openai/", ignoreCase = true) }
        for (option in options + fallback) {
            val ref = option.ref.trim()
            if (ref.isNotBlank() && seen.add(ref.lowercase())) merged += option
        }
        return merged
    }

    /** A full ref is authoritative. A bare id is usable only if unique in the scoped catalog. */
    fun resolveCurrent(
        options: List<ModelOption>,
        currentRef: String?,
        currentLabel: String?,
    ): Pair<String, String>? {
        val ref = currentRef?.trim()?.takeIf(String::isNotBlank) ?: return null
        if ('/' in ref) {
            if (ref.substringBefore('/').isBlank() || ref.substringAfter('/').isBlank()) return null
            val option = options.firstOrNull { it.ref.equals(ref, ignoreCase = true) }
            if (option != null) return option.label to option.ref
            val label = currentLabel?.trim()?.takeIf(String::isNotBlank) ?: ref.substringAfter('/')
            return label to ref
        }
        val option = options.filter { it.ref.substringAfter('/').equals(ref, ignoreCase = true) }.singleOrNull()
            ?: return null
        return option.label to option.ref
    }

    fun refFromSlashCommand(command: String): String? {
        if (!command.startsWith("/model")) return null
        return command.removePrefix("/model").trim().takeIf { it.isNotBlank() }
    }

    fun ModelOption.matches(
        ref: String?,
        label: String?,
    ): Boolean {
        val optionRef = this.ref
        val refMatches =
            ref != null &&
                (
                    optionRef.equals(ref, ignoreCase = true) ||
                        optionRef.substringAfter('/').equals(ref, ignoreCase = true) ||
                        ref.substringAfter('/').equals(optionRef.substringAfter('/'), ignoreCase = true)
                )
        val labelMatches =
            label != null &&
                (
                    this.label.equals(label, ignoreCase = true) ||
                        optionRef.equals(label, ignoreCase = true) ||
                        optionRef.substringAfter('/').equals(label, ignoreCase = true)
                )
        return refMatches || labelMatches
    }

    private fun sourceLabel(
        provider: String,
        id: String,
    ): String {
        val source =
            if (id.endsWith(":cloud", ignoreCase = true) ||
                id.endsWith("-cloud", ignoreCase = true)
            ) {
                "cloud"
            } else {
                ""
            }
        return listOf(provider, source).filter { it.isNotBlank() }.joinToString(" / ").ifBlank { provider }
    }

    private val pointerFields =
        listOf(
            "currentModelRef",
            "current_model_ref",
            "modelRef",
            "currentModel",
            "current_model",
            "current",
            "activeModel",
            "active",
            "selectedModel",
            "model",
        )

    private fun JsonObject?.currentRef(): String? {
        if (this == null) return null
        for (field in pointerFields) {
            val parsed = get(field).modelPointer()
            if (parsed?.first != null) return parsed.first
        }
        return null
    }

    private fun JsonObject?.currentLabel(): String? {
        if (this == null) return null
        string("currentModelLabel")?.let { return it }
        string("current_model_label")?.let { return it }
        string("modelLabel")?.let { return it }
        for (field in pointerFields.drop(3)) {
            val parsed = get(field).modelPointer()
            if (parsed?.second != null) return parsed.second
        }
        return null
    }

    private fun JsonElement?.modelPointer(): Pair<String?, String?>? {
        if (this == null || this is JsonNull) return null
        if (this is JsonPrimitive) {
            val value = contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return null
            return if (value.contains("/")) value to value.substringAfter('/') else null to value
        }
        val obj = this as? JsonObject ?: return null
        val provider = obj.string("provider")
        val idOrModel =
            obj.string("key") ?: obj.string("ref") ?: obj.string("id") ?: obj.string("model") ?: obj.string("name")
        val ref =
            when {
                provider != null && idOrModel != null && !idOrModel.contains("/") -> "$provider/$idOrModel"
                idOrModel != null && idOrModel.contains("/") -> idOrModel
                else -> null
            }
        val label = obj.string("label") ?: obj.string("name") ?: idOrModel?.substringAfter('/')
        return if (ref != null || label != null) ref to label else null
    }
}
