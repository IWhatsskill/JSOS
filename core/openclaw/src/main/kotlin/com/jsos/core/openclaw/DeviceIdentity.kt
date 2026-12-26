package com.jsos.core.openclaw

import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Where the identity keeps its secret seed and the gateway-issued device token. */
interface IdentityStore {
    fun read(key: String): String?

    fun write(
        key: String,
        value: String?,
    )
}

class InMemoryIdentityStore : IdentityStore {
    private val values = mutableMapOf<String, String>()

    override fun read(key: String): String? = values[key]

    override fun write(
        key: String,
        value: String?,
    ) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

/**
 * Ed25519 device identity for the gateway handshake (BouncyCastle, as in JSOS 2.x, because
 * Android's providers do not reliably offer Ed25519). The private seed lives only in the
 * [IdentityStore]; the device id is the SHA-256 of the raw public key.
 */
class DeviceIdentity private constructor(
    private val store: IdentityStore,
    private val privateKey: Ed25519PrivateKeyParameters,
    private val publicKey: Ed25519PublicKeyParameters,
) {
    val deviceId: String =
        MessageDigest.getInstance("SHA-256").digest(publicKey.encoded).joinToString("") {
            "%02x".format(it)
        }

    val publicKeyBase64Url: String = Base64.getUrlEncoder().withoutPadding().encodeToString(publicKey.encoded)

    /** The old unscoped value cannot safely be attributed to an endpoint or a person. */
    internal fun personalLogin(config: GatewayConfig, role: String): PersonalLogin? {
        val slot = config.personalLoginSlot ?: return null
        require(slot.isNotBlank())
        val scope = listOf(deviceId, role, config.webSocketUrl, slot, config.token)
        val hash = MessageDigest.getInstance("SHA-256")
        for (part in scope) {
            val bytes = part.encodeToByteArray()
            hash.update(bytes.size.toString().encodeToByteArray())
            hash.update(':'.code.toByte())
            hash.update(bytes)
        }
        val key = "personal_v1_" + Base64.getUrlEncoder().withoutPadding().encodeToString(hash.digest())
        return PersonalLogin(store, key)
    }

    /**
     * Signs the v2 auth payload: `v2|deviceId|clientId|clientMode|role|scopes|signedAtMs|token|nonce`.
     * Returns the base64url signature without padding.
     */
    fun signAuthPayload(
        clientId: String,
        clientMode: String,
        role: String,
        scopes: List<String>,
        signedAtMs: Long,
        token: String,
        nonce: String,
    ): String {
        val payload =
            listOf(
                "v2",
                deviceId,
                clientId,
                clientMode,
                role,
                scopes.joinToString(","),
                signedAtMs.toString(),
                token,
                nonce,
            ).joinToString("|")
        return sign(payload.toByteArray(Charsets.UTF_8))
    }

    fun sign(data: ByteArray): String {
        val signer = Ed25519Signer()
        signer.init(true, privateKey)
        signer.update(data, 0, data.size)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(signer.generateSignature())
    }

    companion object {
        const val KEY_PRIVATE_SEED = "ed25519_private_key_raw"
        const val KEY_PUBLIC_KEY = "ed25519_public_key_raw"
        const val KEY_DEVICE_TOKEN = "device_token"

        /** Restores the identity from the store or generates and persists a new key pair. */
        fun load(
            store: IdentityStore,
            random: SecureRandom = SecureRandom(),
        ): DeviceIdentity {
            val storedSeed = store.read(KEY_PRIVATE_SEED)?.let {
                val decoded = runCatching { Base64.getDecoder().decode(it) }.getOrNull()
                check(decoded?.size == 32) { "Stored identity is unreadable" }
                decoded
            }
            if (storedSeed != null && storedSeed.size == 32) {
                val private = Ed25519PrivateKeyParameters(storedSeed, 0)
                return DeviceIdentity(store, private, private.generatePublicKey())
            }
            val generator = Ed25519KeyPairGenerator().apply { init(Ed25519KeyGenerationParameters(random)) }
            val pair = generator.generateKeyPair()
            val private = pair.private as Ed25519PrivateKeyParameters
            val public = pair.public as Ed25519PublicKeyParameters
            store.write(KEY_PRIVATE_SEED, Base64.getEncoder().encodeToString(private.encoded))
            store.write(KEY_PUBLIC_KEY, Base64.getEncoder().encodeToString(public.encoded))
            // A new key means a new device id; a token issued to the old one is worthless.
            store.write(KEY_DEVICE_TOKEN, null)
            return DeviceIdentity(store, private, public)
        }

        /** Deterministic identity for tests. */
        fun fromSeed(
            seed: ByteArray,
            store: IdentityStore = InMemoryIdentityStore(),
        ): DeviceIdentity {
            require(seed.size == 32) { "Ed25519 seed must be 32 bytes" }
            val private = Ed25519PrivateKeyParameters(seed, 0)
            return DeviceIdentity(store, private, private.generatePublicKey())
        }
    }
}
