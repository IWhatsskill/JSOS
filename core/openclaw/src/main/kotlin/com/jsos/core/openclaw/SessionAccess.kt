package com.jsos.core.openclaw

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** A confirmed selection and the scope where the operator saw it. Null selection inherits the agent policy. */
@ConsistentCopyVisibility
data class SessionAccess internal constructor(
    val gatewayFingerprint: String,
    val sessionKey: String,
    val sessionId: String,
    val selected: String?,
    val agentDefault: String?,
    val canChange: Boolean,
    val canSelectFull: Boolean,
    val pending: Boolean,
    internal val agentId: String?,
    internal val connection: Long,
    internal val revision: Long,
) {
    companion object {
        internal fun isMode(value: String): Boolean = value in MODES
        private val MODES = setOf("read-only", "guarded", "workspace", "full")
    }
}

internal data class SessionAccessGrant(
    val supports: Boolean = false,
    val describe: Boolean = false,
    val canWrite: Boolean = false,
    val admin: Boolean = false,
) {
    fun snapshot(
        gateway: String, key: String, row: JsonObject, owner: String?, defaultMode: String?,
        connection: Long, revision: Long,
    ): SessionAccess? {
        val id = row.string("sessionId") ?: return null
        val manager = row.string("sharingRole") in setOf("admin", "owner")
        val invited = !manager && row.string("invitedAccess") != null
        val field = if (invited) "invitedPermission" else "permissionMode"
        // A missing value means inheritance only on a server that implements this contract.
        if (!supports && field !in row) return null
        val raw = row[field]
        val mode = when (raw) {
            null, JsonNull -> null
            else -> row.string(field)?.takeIf(SessionAccess::isMode) ?: return null
        }
        val writable = supports && canWrite && !invited && row.string("sharingRole") != "viewer"
        return SessionAccess(gateway, key, id, mode, defaultMode, writable, writable && admin,
            row.boolean("permissionModePending"), owner, connection, revision)
    }

    companion object {
        fun fromHello(hello: JsonObject?): SessionAccessGrant {
            fun strings(obj: JsonObject?, key: String) = obj.arrayOrNull(key).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            val features = hello.objectOrNull("features")
            val methods = strings(features, "methods")
            val caps = strings(features, "capabilities")
            val scopes = strings(hello.objectOrNull("auth"), "scopes")
            val admin = "operator.admin" in scopes
            return SessionAccessGrant(
                "session-settings-contract" in caps,
                "sessions.describe" in methods,
                "sessions.patch" in methods && "session-settings-cas-v1" in caps && (admin || "operator.write" in scopes), admin,
            )
        }
    }
}
