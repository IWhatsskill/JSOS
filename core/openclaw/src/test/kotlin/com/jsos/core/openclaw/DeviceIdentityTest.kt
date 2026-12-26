package com.jsos.core.openclaw

import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.junit.jupiter.api.Test
import java.security.MessageDigest
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceIdentityTest {
    private val seed = ByteArray(32) { (it * 7).toByte() }

    @Test
    fun `device id is the sha256 of the raw public key`() {
        val identity = DeviceIdentity.fromSeed(seed)
        val publicKey = Base64.getUrlDecoder().decode(identity.publicKeyBase64Url)
        val expected = MessageDigest.getInstance("SHA-256").digest(publicKey).joinToString("") { "%02x".format(it) }

        assertEquals(32, publicKey.size)
        assertEquals(expected, identity.deviceId)
    }

    @Test
    fun `auth signature verifies over the v2 payload`() {
        val identity = DeviceIdentity.fromSeed(seed)
        val scopes = listOf("operator.admin", "operator.read")
        val signature =
            identity.signAuthPayload(
                "openclaw-control-ui",
                "ui",
                "operator",
                scopes,
                1234L,
                "tok",
                "nonce-9",
            )
        val payload =
            "v2|${identity.deviceId}|openclaw-control-ui|ui|operator|operator.admin,operator.read|1234|tok|nonce-9"

        val key = Ed25519PublicKeyParameters(Base64.getUrlDecoder().decode(identity.publicKeyBase64Url), 0)
        val verifier = Ed25519Signer().apply { init(false, key) }
        val bytes = payload.toByteArray()
        verifier.update(bytes, 0, bytes.size)
        assertTrue(verifier.verifySignature(Base64.getUrlDecoder().decode(signature)))
    }

    @Test
    fun `load restores the same identity from the store and a fresh key drops the token`() {
        val store = InMemoryIdentityStore()
        val first = DeviceIdentity.load(store)
        val config = GatewayConfig("wss://example.test", token = "shared", personalLoginSlot = "first")
        fun login(id: DeviceIdentity, cfg: GatewayConfig = config) = requireNotNull(id.personalLogin(cfg, "operator"))
        val hello = kotlinx.serialization.json.buildJsonObject {
            put("role", kotlinx.serialization.json.JsonPrimitive("operator"))
            put("method", kotlinx.serialization.json.JsonPrimitive("tailscale"))
            put("recoveryScope", kotlinx.serialization.json.JsonPrimitive("owner"))
            put("deviceToken", kotlinx.serialization.json.JsonPrimitive("paired"))
        }
        check(login(first).accept(hello))

        val restored = DeviceIdentity.load(store)
        assertEquals(first.deviceId, restored.deviceId)
        assertEquals("paired", login(restored).token)
        assertNull(login(restored, config.copy(host = "wss://elsewhere.test")).token)
        assertNull(login(restored, config.copy(personalLoginSlot = "second")).token)
        assertNull(login(restored, config.copy(token = "changed")).token)
        assertNull(restored.personalLogin(config.copy(personalLoginSlot = null), "operator"))

        store.write(DeviceIdentity.KEY_PRIVATE_SEED, null)
        val fresh = DeviceIdentity.load(store)
        assertNotEquals(first.deviceId, fresh.deviceId)
        assertNull(login(fresh).token)
    }
}
