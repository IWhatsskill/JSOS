package com.jsos.core.openclaw

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Only verified ingress may establish a personal session. Bind the issued grant to
 * the server recovery scope (principal and device) even when no viewer ID is exposed.
 * AndroidIdentityStore encrypts the record as a single value.
 */
internal class PersonalLogin(
    private val store: IdentityStore,
    private val key: String,
) {
    private val original = store.read(key)
    private val previous = original?.let { GatewayFrames.json.parseToJsonElement(it) as? JsonObject }
    val token = previous.string("grant")

    fun accept(auth: JsonObject?): Boolean {
        if (original != null && previous.string("scope") == null) return false
        if (auth.string("role") != "operator" || auth.boolean("recoveryMigrationAllowed")) return false
        val expected = if (token == null) "tailscale" else "device-token"
        if (auth.string("method") != expected) return false
        val scope = auth.text("recoveryScope") ?: return false
        val viewer = auth.text("profileActivityViewerId")
        if (previous != null && previous.string("scope") != scope) return false
        if (previous.string("viewer")?.let { it != viewer } == true) return false
        val issued = auth.text("deviceToken")
        if (auth?.containsKey("deviceToken") == true && issued == null) return false
        return save(scope, viewer, issued ?: token)
    }

    /** Keep the bound principal when a revoked grant needs fresh ingress authentication. */
    fun invalidateGrant() {
        val scope = previous.string("scope") ?: return
        save(scope, previous.string("viewer"), null)
    }

    private fun save(scope: String, viewer: String?, grant: String?): Boolean {
        val record = buildJsonObject {
            put("scope", scope)
            viewer?.let { put("viewer", it) }
            grant?.let { put("grant", it) }
        }.toString()
        synchronized(store) {
            if (store.read(key) != original) return false
            if (record != original) store.write(key, record)
        }
        return true
    }

    private fun JsonObject?.text(name: String): String? =
        (this?.get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
}
