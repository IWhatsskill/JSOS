package com.jsos.phone.data.migration

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.extension.phone.CoreExtension
import com.jsos.extension.phone.ExtensionHost
import com.jsos.phone.core.GatewaySettings
import com.jsos.phone.data.GatewaySettingsStore
import com.jsos.phone.data.RokidCredentialStore
import com.jsos.phone.data.SecretCipher
import com.jsos.phone.data.TtsSettingsStore
import com.jsos.phone.tts.TtsOutput
import com.jsos.phone.tts.TtsProvider
import com.jsos.phone.tts.TtsSettings
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class CoreSettingsTransferTest {
    private val source = PackageFixture(ApplicationProvider.getApplicationContext(), "com.jsos.phone.v2test")
    private val destination = PackageFixture(ApplicationProvider.getApplicationContext(), "com.jsos.phone.v2")
    private val sourceCipher = FixtureCipher("source-key")
    private val destinationCipher = FixtureCipher("destination-key")
    private val contributors = mutableListOf<CoreExtension>()

    @Test
    fun transfersOnlyAllowlistedValuesAndProtectsSecretsWithTheDestinationCipher() {
        val gateway =
            GatewaySettings(
                host = "https://gateway.example.test",
                token = "dummy-gateway",
                locale = "en-US",
                useChatAlias = true,
            )
        val voice =
            TtsSettings(
                provider = TtsProvider.OPENAI,
                elevenLabsKey = "dummy-elevenlabs",
                elevenLabsVoiceId = "fixture-voice",
                elevenLabsVoiceName = "Fixture Voice",
                openAiKey = "dummy-openai",
                openAiModel = "gpt-realtime-2.1-mini",
                openAiVoice = "cedar",
                speed = 1.1f,
                output = TtsOutput.PHONE,
            )
        GatewaySettingsStore(source, sourceCipher).save(gateway)
        TtsSettingsStore(source, sourceCipher).save(voice)
        RokidCredentialStore(source, sourceCipher).apply {
            save("dummy-rokid-key", "dummy-rokid-secret")
            hiRokidToken = "dummy-source-hypothetical-authorization"
        }
        RokidCredentialStore(destination, destinationCipher).hiRokidToken = "dummy-existing-destination-authorization"

        val sourceBefore = stores.map { source.prefs(it).all.toMap() }
        val destinationTransfer = transfer(destination, destinationCipher)
        assertTrue(destinationTransfer.canStageImport())
        destinationTransfer.stageImport(transfer(source, sourceCipher).exportSnapshot())
        assertTrue(destinationTransfer.hasPendingImport())
        assertTrue(destination.prefs(GatewaySettingsStore.PREFS_NAME).all.isEmpty())
        val pending = checkNotNull(destination.prefs(JOURNAL_PREFS).getString(JOURNAL_KEY, null))
        assertTrue(pending.startsWith(destinationCipher.prefix))
        assertFalse(pending.contains("dummy-gateway"))

        destinationTransfer.completePendingImport()

        assertFalse(destinationTransfer.hasPendingImport())
        assertEquals(gateway, GatewaySettingsStore(destination, destinationCipher).settings.value)
        assertEquals(voice, TtsSettingsStore(destination, destinationCipher).settings.value)
        val rokid = RokidCredentialStore(destination, destinationCipher)
        assertEquals("dummy-rokid-key", rokid.accessKey)
        assertEquals("dummy-rokid-secret", rokid.clientSecret)
        assertEquals("dummy-existing-destination-authorization", rokid.hiRokidToken)
        assertReencrypted(GatewaySettingsStore.PREFS_NAME, GatewaySettingsStore.KEY_TOKEN)
        assertReencrypted(TtsSettingsStore.PREFS_NAME, TtsSettingsStore.KEY_OPENAI_KEY)
        assertReencrypted(TtsSettingsStore.PREFS_NAME, TtsSettingsStore.KEY_ELEVENLABS_KEY)
        assertReencrypted(RokidCredentialStore.PREFS_NAME, RokidCredentialStore.KEY_ACCESS)
        assertReencrypted(RokidCredentialStore.PREFS_NAME, RokidCredentialStore.KEY_SECRET)
        assertEquals(sourceBefore, stores.map { source.prefs(it).all.toMap() })
    }

    @Test
    fun configuredDestinationRejectsStagingWithoutReplacingItsSettings() {
        val original = GatewaySettings(host = "https://existing.example.test", token = "dummy-existing")
        GatewaySettingsStore(destination, destinationCipher).save(original)
        GatewaySettingsStore(source, sourceCipher).save(
            GatewaySettings(host = "https://another.example.test", token = "dummy-source"),
        )
        val before = destination.prefs(GatewaySettingsStore.PREFS_NAME).all.toMap()
        val destinationTransfer = transfer(destination, destinationCipher)

        assertFalse(destinationTransfer.canStageImport())
        assertThrows(IllegalStateException::class.java) {
            destinationTransfer.stageImport(transfer(source, sourceCipher).exportSnapshot())
        }

        assertFalse(destinationTransfer.hasPendingImport())
        assertEquals(before, destination.prefs(GatewaySettingsStore.PREFS_NAME).all)
        assertEquals(original, GatewaySettingsStore(destination, destinationCipher).settings.value)
    }

    @Test
    fun aContributorFailureKeepsTheJournalAndReplaysBeforeActivatingTheGateway() {
        val firstContributor = FixtureContributor("fixture-one")
        val secondContributor = FixtureContributor("fixture-two")
        contributors += firstContributor
        contributors += secondContributor
        firstContributor.importSettingsFromMigration(source, "first-placeholder")
        secondContributor.importSettingsFromMigration(source, "second-placeholder")
        secondContributor.rejectImport = true
        val gateway = GatewaySettings(host = "https://replay.example.test", token = "dummy-replay")
        GatewaySettingsStore(source, sourceCipher).save(gateway)
        val destinationTransfer = transfer(destination, destinationCipher)
        destinationTransfer.stageImport(transfer(source, sourceCipher).exportSnapshot())
        val staged = destination.prefs(JOURNAL_PREFS).getString(JOURNAL_KEY, null)

        assertThrows(IllegalStateException::class.java) { destinationTransfer.completePendingImport() }

        assertEquals(staged, destination.prefs(JOURNAL_PREFS).getString(JOURNAL_KEY, null))
        assertTrue(destinationTransfer.hasPendingImport())
        assertFalse(destinationTransfer.canStageImport())
        assertEquals("first-placeholder", firstContributor.exportSettingsForMigration(destination))
        assertNull(secondContributor.exportSettingsForMigration(destination))
        assertTrue(destination.prefs(GatewaySettingsStore.PREFS_NAME).all.isEmpty())

        secondContributor.rejectImport = false
        val replay = transfer(destination, destinationCipher)
        replay.completePendingImport()
        replay.completePendingImport()

        assertFalse(replay.hasPendingImport())
        assertEquals("first-placeholder", firstContributor.exportSettingsForMigration(destination))
        assertEquals("second-placeholder", secondContributor.exportSettingsForMigration(destination))
        assertEquals(gateway, GatewaySettingsStore(destination, destinationCipher).settings.value)
    }

    private fun transfer(context: Context, cipher: SecretCipher): CoreSettingsTransfer =
        CoreSettingsTransfer(context, cipherOverride = cipher, loadExtensions = { contributors.toList() })

    private fun assertReencrypted(store: String, key: String) {
        val oldCiphertext = checkNotNull(source.prefs(store).getString(key, null))
        val newCiphertext = checkNotNull(destination.prefs(store).getString(key, null))
        assertTrue(oldCiphertext.startsWith(sourceCipher.prefix))
        assertTrue(newCiphertext.startsWith(destinationCipher.prefix))
        assertNotEquals(oldCiphertext, newCiphertext)
        assertEquals(
            sourceCipher.decrypt(oldCiphertext).decodeToString(),
            destinationCipher.decrypt(newCiphertext).decodeToString(),
        )
    }

    private class PackageFixture(base: Context, private val applicationId: String) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this

        override fun getPackageName(): String = applicationId

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("$applicationId.$name", mode)

        fun prefs(name: String): SharedPreferences = getSharedPreferences(name, Context.MODE_PRIVATE)
    }

    private class FixtureCipher(marker: String) : SecretCipher {
        val prefix = "$marker:"

        override fun encrypt(plain: ByteArray): String = prefix + Base64.getEncoder().encodeToString(plain)

        override fun decrypt(stored: String): ByteArray {
            check(stored.startsWith(prefix))
            return Base64.getDecoder().decode(stored.removePrefix(prefix))
        }
    }

    private class FixtureContributor(override val id: String) : CoreExtension {
        override val settingsMigrationId: String = id
        var rejectImport = false

        override fun start(host: ExtensionHost) = Unit

        override fun exportSettingsForMigration(context: Context): String? =
            context.getSharedPreferences(id, Context.MODE_PRIVATE).getString("fixture", null)

        override fun hasSettingsForMigration(context: Context): Boolean = exportSettingsForMigration(context) != null

        override fun importSettingsFromMigration(context: Context, payload: String) {
            check(!rejectImport)
            check(context.getSharedPreferences(id, Context.MODE_PRIVATE).edit().putString("fixture", payload).commit())
        }
    }

    private companion object {
        const val JOURNAL_PREFS = "jsos_core_settings_transfer"
        const val JOURNAL_KEY = "pending"
        val stores =
            listOf(
                GatewaySettingsStore.PREFS_NAME,
                TtsSettingsStore.PREFS_NAME,
                RokidCredentialStore.PREFS_NAME,
            )
    }
}
