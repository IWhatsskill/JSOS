package com.jsos.phone.data.migration

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import com.jsos.extension.phone.CoreExtension
import com.jsos.extension.phone.CoreExtensions
import com.jsos.phone.core.GatewaySettings
import com.jsos.phone.data.GatewaySettingsStore
import com.jsos.phone.data.KeystoreSecretCipher
import com.jsos.phone.data.RokidCredentialStore
import com.jsos.phone.data.SecretCipher
import com.jsos.phone.data.TtsSettingsStore
import com.jsos.phone.tts.TtsCatalog
import com.jsos.phone.tts.TtsOutput
import com.jsos.phone.tts.TtsProvider
import java.security.KeyStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull

/** App-local snapshots and a crash-replay journal. The caller authenticates the cross-app transport. */
internal class CoreSettingsTransfer(
    context: Context,
    private val cipherOverride: SecretCipher? = null,
    private val loadExtensions: () -> List<CoreExtension> = { CoreExtensions.load() },
) {
    private val app = context.applicationContext
    private val cipher by lazy { cipherOverride ?: KeystoreSecretCipher() }
    private val keystore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }
    private val journal = prefs(JOURNAL_PREFS)

    private val gateway = Store(
        prefs(GatewaySettingsStore.PREFS_NAME),
        mapOf(
            GatewaySettingsStore.KEY_HOST to Field(Kind.STRING, JsonPrimitive("")),
            GatewaySettingsStore.KEY_LOCALE to Field(Kind.STRING, JsonPrimitive(GatewaySettings.DEFAULT_LOCALE)),
            GatewaySettingsStore.KEY_CHAT_ALIAS to Field(Kind.BOOLEAN, JsonPrimitive(false)),
            GatewaySettingsStore.KEY_TOKEN to Field(Kind.SECRET, JsonPrimitive("")),
        ),
    )
    private val tts = Store(
        prefs(TtsSettingsStore.PREFS_NAME),
        mapOf(
            TtsSettingsStore.KEY_PROVIDER to Field(Kind.STRING, JsonPrimitive(TtsProvider.DEVICE.name)),
            TtsSettingsStore.KEY_SPEED to Field(Kind.FLOAT, JsonPrimitive(TtsCatalog.DEFAULT_SPEED)),
            TtsSettingsStore.KEY_OUTPUT to Field(Kind.STRING, JsonPrimitive(TtsOutput.GLASSES.name)),
            TtsSettingsStore.KEY_ELEVENLABS_KEY to Field(Kind.SECRET, JsonPrimitive("")),
            TtsSettingsStore.KEY_ELEVENLABS_VOICE_ID to Field(Kind.STRING, JsonPrimitive("")),
            TtsSettingsStore.KEY_ELEVENLABS_VOICE_NAME to Field(Kind.STRING, JsonPrimitive("")),
            TtsSettingsStore.KEY_OPENAI_KEY to Field(Kind.SECRET, JsonPrimitive("")),
            TtsSettingsStore.KEY_OPENAI_MODEL to Field(Kind.STRING, JsonPrimitive(TtsCatalog.DEFAULT_OPENAI_MODEL)),
            TtsSettingsStore.KEY_OPENAI_VOICE to Field(
                Kind.STRING,
                JsonPrimitive(TtsCatalog.defaultOpenAiVoice(TtsCatalog.DEFAULT_OPENAI_MODEL)),
            ),
        ),
    )
    private val rokid = Store(
        prefs(RokidCredentialStore.PREFS_NAME),
        mapOf(
            RokidCredentialStore.KEY_ACCESS to Field(Kind.SECRET, JsonPrimitive("")),
            RokidCredentialStore.KEY_SECRET to Field(Kind.SECRET, JsonPrimitive("")),
        ),
    )

    fun exportSnapshot(): ByteArray = transaction {
        check(app.packageName == SOURCE_PACKAGE)
        val snapshot = Snapshot(
            gateway = readFields(gateway),
            tts = readFields(tts),
            rokid = readFields(rokid),
            extensions = contributors().mapNotNull { (id, extension) ->
                extension.exportSettingsForMigration(app)?.let { id to it }
            }.toMap(),
        )
        validateTts(snapshot.tts)
        encode(snapshot)
    }

    fun canStageImport(): Boolean =
        try {
            transaction {
                app.packageName == DESTINATION_PACKAGE && !journal.contains(KEY_PENDING) && isEmpty(contributors())
            }
        } catch (_: IllegalStateException) {
            false
        }

    fun hasPendingImport(): Boolean = transaction { journal.contains(KEY_PENDING) }

    fun stageImport(payload: ByteArray) {
        transaction {
            check(app.packageName == DESTINATION_PACKAGE && !journal.contains(KEY_PENDING))
            val extensions = contributors()
            check(isEmpty(extensions))
            val serialized = encode(decode(payload, extensions))
            try {
                val encrypted = cipher.encrypt(serialized)
                check(commitSettings(journal) { putString(KEY_PENDING, encrypted) })
                check(journal.getString(KEY_PENDING, null) == encrypted)
            } finally {
                serialized.fill(0)
            }
        }
    }

    fun completePendingImport() {
        transaction {
            if (!journal.contains(KEY_PENDING)) return@transaction
            check(app.packageName == DESTINATION_PACKAGE)
            val encrypted = checkNotNull(journal.getString(KEY_PENDING, null))
            val extensions = contributors()
            val plaintext = decrypt(encrypted)
            val snapshot = try {
                decode(plaintext, extensions)
            } finally {
                plaintext.fill(0)
            }

            // Replaying is safe even if a previous attempt wrote some stores before it stopped.
            check(commitSettings(journal) { putString(KEY_PENDING, encrypted) })
            snapshot.extensions.forEach { (id, payload) ->
                val extension = extensions.getValue(id)
                extension.importSettingsFromMigration(app, payload)
                check(extension.exportSettingsForMigration(app) == payload)
            }
            applyFields(tts, snapshot.tts)
            applyFields(rokid, snapshot.rokid)
            applyFields(gateway, snapshot.gateway)

            if (!commitSettings(journal) { remove(KEY_PENDING) }) {
                // SharedPreferences can change its in-memory map even if the disk write fails.
                check(commitSettings(journal) { putString(KEY_PENDING, encrypted) })
                error("Could not clear migration journal")
            }
            check(!journal.contains(KEY_PENDING))
        }
    }

    private fun contributors(): Map<String, CoreExtension> {
        val entries = loadExtensions().mapNotNull { extension ->
            extension.settingsMigrationId?.let { it to extension }
        }
        val byId = entries.toMap()
        check(byId.size == entries.size && byId.keys.none(String::isBlank))
        return byId
    }

    private fun isEmpty(extensions: Map<String, CoreExtension>): Boolean =
        listOf(gateway, tts, rokid).none { store ->
            readFields(store).any { (key, value) ->
                val primitive = value as JsonPrimitive
                value != store.fields.getValue(key).default && !(primitive.isString && primitive.content.isBlank())
            }
        } && extensions.values.none { it.hasSettingsForMigration(app) }

    private fun encode(snapshot: Snapshot): ByteArray {
        val document = buildJsonObject {
            put("version", JsonPrimitive(VERSION))
            put("sourcePackage", JsonPrimitive(SOURCE_PACKAGE))
            put("gateway", snapshot.gateway)
            put("tts", snapshot.tts)
            put("rokid", snapshot.rokid)
            put("extensions", JsonObject(snapshot.extensions.mapValues { (_, value) -> JsonPrimitive(value) }))
        }
        val bytes = document.toString().encodeToByteArray()
        if (bytes.size > SettingsMigrationCipher.MAX_PLAINTEXT_BYTES) {
            bytes.fill(0)
            error("Migration snapshot takes too much space")
        }
        return bytes
    }

    private fun decode(
        payload: ByteArray,
        extensions: Map<String, CoreExtension>,
    ): Snapshot {
        check(payload.size in 1..SettingsMigrationCipher.MAX_PLAINTEXT_BYTES)
        val data = Json.parseToJsonElement(payload.decodeToString(throwOnInvalidSequence = true)) as? JsonObject
        checkNotNull(data)
        check(data.keys == setOf("version", "sourcePackage", "gateway", "tts", "rokid", "extensions"))
        val version = data.getValue("version") as? JsonPrimitive
        check(version != null && !version.isString && version.intOrNull == VERSION)
        check(data.getValue("sourcePackage") == JsonPrimitive(SOURCE_PACKAGE))
        val ttsFields = decodeFields(data.getValue("tts") as? JsonObject ?: error("Invalid TTS section"), tts)
        validateTts(ttsFields)
        val imported = data.getValue("extensions") as? JsonObject ?: error("Invalid extension section")
        check(extensions.keys.containsAll(imported.keys))

        return Snapshot(
            gateway = decodeFields(
                data.getValue("gateway") as? JsonObject ?: error("Invalid gateway section"),
                gateway,
            ),
            tts = ttsFields,
            rokid = decodeFields(data.getValue("rokid") as? JsonObject ?: error("Invalid Rokid section"), rokid),
            extensions = imported.mapValues { (_, value) ->
                check(value is JsonPrimitive && value.isString)
                value.content
            },
        )
    }

    private fun decodeFields(
        incoming: JsonObject,
        store: Store,
    ): JsonObject =
        buildJsonObject {
            check(store.fields.keys.containsAll(incoming.keys))
            incoming.forEach { (key, value) ->
                val primitive = value as? JsonPrimitive ?: error("Invalid settings value")
                val normalized = when (store.fields.getValue(key).kind) {
                    Kind.STRING, Kind.SECRET -> primitive.also { check(it.isString) }
                    Kind.BOOLEAN -> JsonPrimitive(checkNotNull(primitive.takeUnless { it.isString }?.booleanOrNull))
                    Kind.FLOAT -> {
                        val number = checkNotNull(primitive.takeUnless { it.isString }?.floatOrNull)
                        check(number.isFinite() && number > 0)
                        JsonPrimitive(number)
                    }
                }
                put(key, normalized)
            }
        }

    private fun validateTts(fields: JsonObject) {
        fields[TtsSettingsStore.KEY_PROVIDER]?.let { value ->
            check(TtsProvider.entries.any { JsonPrimitive(it.name) == value })
        }
        fields[TtsSettingsStore.KEY_OUTPUT]?.let { value ->
            check(TtsOutput.entries.any { JsonPrimitive(it.name) == value })
        }
    }

    private fun readFields(store: Store): JsonObject =
        buildJsonObject {
            store.fields.forEach { (key, field) ->
                if (!store.prefs.contains(key)) return@forEach
                val value = when (field.kind) {
                    Kind.STRING -> JsonPrimitive(checkNotNull(store.prefs.getString(key, null)))
                    Kind.BOOLEAN -> JsonPrimitive(store.prefs.getBoolean(key, false))
                    Kind.FLOAT -> {
                        val number = store.prefs.getFloat(key, 0f)
                        check(number.isFinite() && number > 0)
                        JsonPrimitive(number)
                    }
                    Kind.SECRET -> {
                        val bytes = decrypt(checkNotNull(store.prefs.getString(key, null)))
                        try {
                            JsonPrimitive(bytes.decodeToString(throwOnInvalidSequence = true))
                        } finally {
                            bytes.fill(0)
                        }
                    }
                }
                put(key, value)
            }
        }

    private fun applyFields(
        store: Store,
        values: JsonObject,
    ) {
        val saved = commitSettings(store.prefs) {
            store.fields.forEach { (key, field) ->
                val value = values[key] as? JsonPrimitive
                if (value == null) {
                    remove(key)
                } else {
                    when (field.kind) {
                        Kind.STRING -> putString(key, value.content)
                        Kind.BOOLEAN -> putBoolean(key, checkNotNull(value.booleanOrNull))
                        Kind.FLOAT -> putFloat(key, checkNotNull(value.floatOrNull))
                        Kind.SECRET -> {
                            val bytes = value.content.encodeToByteArray()
                            try {
                                putString(key, cipher.encrypt(bytes))
                            } finally {
                                bytes.fill(0)
                            }
                        }
                    }
                }
            }
        }
        check(saved)
        check(readFields(store) == values)
    }

    private fun decrypt(encrypted: String): ByteArray {
        // Do not create a replacement key while inspecting a source value that has lost its key.
        if (cipherOverride == null) check(keystore.containsAlias(KeystoreSecretCipher.DEFAULT_ALIAS))
        return cipher.decrypt(encrypted)
    }

    // KTX edit(commit = true) returns Unit and hides whether the disk write succeeded.
    @SuppressLint("UseKtx")
    private inline fun commitSettings(
        prefs: SharedPreferences,
        changes: SharedPreferences.Editor.() -> Unit,
    ): Boolean = prefs.edit().apply(changes).commit()

    private fun prefs(name: String): SharedPreferences = app.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun <T> transaction(action: () -> T): T = synchronized(LOCK) {
        try {
            action()
        } catch (_: Exception) {
            throw IllegalStateException("Settings transfer failed")
        }
    }

    private class Snapshot(
        val gateway: JsonObject,
        val tts: JsonObject,
        val rokid: JsonObject,
        val extensions: Map<String, String>,
    )

    private class Store(val prefs: SharedPreferences, val fields: Map<String, Field>)

    private class Field(val kind: Kind, val default: JsonPrimitive)

    private enum class Kind { STRING, BOOLEAN, FLOAT, SECRET }

    private companion object {
        val LOCK = Any()
        const val VERSION = 1
        const val SOURCE_PACKAGE = "com.jsos.phone.v2test"
        const val DESTINATION_PACKAGE = "com.jsos.phone.v2"
        const val JOURNAL_PREFS = "jsos_core_settings_transfer"
        const val KEY_PENDING = "pending"
    }
}
