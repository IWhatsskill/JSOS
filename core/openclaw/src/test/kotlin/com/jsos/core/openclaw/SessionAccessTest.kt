package com.jsos.core.openclaw

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionAccessTest {
    private val gateway = FakeGateway()
    private val client = OpenClawClient(DeviceIdentity.fromSeed(ByteArray(32) { it.toByte() }, InMemoryIdentityStore()))
    private val key = "agent:lab:main"
    private val writes = mutableListOf<JsonObject>()
    @Volatile private var sessionId = "first"
    @Volatile private var selected: String? = "guarded"
    @Volatile private var pending = false
    @Volatile private var applyPatch = true
    private val fingerprint get() = checkNotNull(client.currentGatewayFingerprint)

    @AfterEach
    fun close() {
        client.close()
        gateway.close()
    }

    private suspend fun connect(admin: Boolean, cas: Boolean = true) {
        gateway.mainSessionKey = key
        gateway.helloFeatures = buildJsonObject {
            putJsonArray("methods") { add(Methods.SESSIONS_DESCRIBE); add(Methods.SESSIONS_PATCH) }
            putJsonArray("capabilities") {
                add("session-settings-contract")
                if (cas) add("session-settings-cas-v1")
            }
        }
        gateway.grantedScopes = listOf(if (admin) "operator.admin" else "operator.write")
        gateway.pluginMethods = mapOf(
            Methods.SESSIONS_DESCRIBE to { params ->
                FakeGateway.PluginAnswer.Ok(buildJsonObject {
                    putJsonObject("session") {
                        put("key", params.string("key")); put("sessionId", sessionId); put("agentId", "lab")
                        selected?.let { put("permissionMode", it) }
                        put("permissionModePending", pending)
                    }
                })
            },
        )
        gateway.onSessionPatch = { params ->
            writes.add(params)
            if (applyPatch) selected = params.string("permissionMode")
        }
        client.connect(gateway.start())
        withTimeout(5000) { client.connectionState.first { it is ConnectionState.Connected } }
    }

    @Test
    fun inheritedFullRemainsAnAgentDefaultAndAnUnknownServerModeIsNotAnInheritance() {
        val grant = SessionAccessGrant(supports = true, canWrite = true)
        val inheritedRow = buildJsonObject { put("sessionId", "known") }
        val state = assertNotNull(grant.snapshot("route", key, inheritedRow, "lab", "full", 1, 0))
        assertNull(state.selected)
        assertEquals("full", state.agentDefault)
        assertFalse(state.canSelectFull)
        val futureRow = buildJsonObject { put("sessionId", "known"); put("permissionMode", "future-mode") }
        assertNull(grant.snapshot("route", key, futureRow, "lab", "full", 1, 0))
        assertNull(SessionAccessGrant().snapshot("route", key, inheritedRow, "lab", "full", 1, 0))
    }

    @Test
    fun administratorSendsExpectedValuesAndClearsOverrideWithJsonNull() = runBlocking {
        connect(admin = true)
        val before = assertNotNull(client.readSessionAccess(fingerprint, key))
        assertTrue(before.canSelectFull)
        val full = client.setSessionAccess(before, "full")
        assertEquals("full", full.selected)
        val inherited = client.setSessionAccess(full, null)
        assertNull(inherited.selected)
        assertEquals(listOf("guarded", "full"), writes.map { it.string("expectedPermissionMode") })
        assertEquals(listOf("first", "first"), writes.map { it.string("expectedSessionId") })
        assertTrue(writes.all { it.string("agentId") == "lab" && it.string("key") == key })
        assertEquals(JsonNull, writes.last()["permissionMode"])
        client.setSessionAccess(inherited, "guarded")
        assertEquals(JsonNull, writes.last()["expectedPermissionMode"])
    }

    @Test
    fun stalePendingAndUnauthorizedSelectionsNeverDispatch() = runBlocking {
        connect(admin = false)
        val before = assertNotNull(client.readSessionAccess(fingerprint, key))
        assertFalse(before.canSelectFull)
        assertFailsWith<IllegalStateException> { client.setSessionAccess(before, "full") }
        pending = true
        assertFailsWith<IllegalStateException> { client.setSessionAccess(before, "read-only") }
        pending = false
        sessionId = "reset"
        assertFailsWith<IllegalStateException> { client.setSessionAccess(before, "read-only") }
        sessionId = "first"
        selected = "workspace"
        assertFailsWith<IllegalStateException> { client.setSessionAccess(before, "read-only") }
        selected = "guarded"
        client.switchSession("agent:lab:other", loadHistory = false)
        client.switchSession(key, loadHistory = false)
        assertFailsWith<IllegalStateException> { client.setSessionAccess(before, "read-only") }
        assertTrue(writes.isEmpty())
    }

    @Test
    fun missingCompareAndSetKeepsTheSettingReadOnly() = runBlocking {
        connect(admin = true, cas = false)
        val snapshot = assertNotNull(client.readSessionAccess(fingerprint, key))
        assertFalse(snapshot.canChange)
        assertFailsWith<IllegalStateException> { client.setSessionAccess(snapshot, "full") }
        assertTrue(writes.isEmpty())
    }

    @Test
    fun aSuccessfulWriteReplyStillNeedsConfirmationByTheSameSession() = runBlocking {
        connect(admin = false)
        val snapshot = assertNotNull(client.readSessionAccess(fingerprint, key))
        applyPatch = false
        assertFailsWith<IllegalStateException> { client.setSessionAccess(snapshot, "workspace") }
        assertEquals("guarded", client.readSessionAccess(fingerprint, key)?.selected)
        assertEquals(1, writes.size)
    }
}
