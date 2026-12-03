package com.jsos.phone.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.phone.tts.TtsProvider
import com.jsos.phone.tts.TtsSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TtsSettingsStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = context.getSharedPreferences(TtsSettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
    private val cipher = FakeSecretCipher()

    @Before
    fun clear() {
        prefs.edit().clear().commit()
    }

    @Test
    fun `the voice survives a restart and the keys are encrypted at rest`() {
        val chosen =
            TtsSettings(
                provider = TtsProvider.ELEVENLABS,
                elevenLabsKey = " el-secret ",
                elevenLabsVoiceId = "v1",
                elevenLabsVoiceName = "Rachel",
                openAiKey = "oa-secret",
            )
        TtsSettingsStore(context, cipher).save(chosen)

        val loaded = TtsSettingsStore(context, cipher).settings.value
        assertEquals("el-secret", loaded.elevenLabsKey)
        assertEquals("oa-secret", loaded.openAiKey)
        assertEquals("Rachel", loaded.elevenLabsVoiceName)
        assertEquals(TtsProvider.ELEVENLABS, loaded.provider)
        val stored = prefs.all.values.joinToString(" ")
        assertFalse(stored.contains("el-secret"))
        assertFalse(stored.contains("oa-secret"))
        assertNotNull(prefs.getString(TtsSettingsStore.KEY_OPENAI_KEY, null))
    }

    @Test
    fun `a voice the model lacks falls back like 2x`() {
        TtsSettingsStore(context, cipher).save(TtsSettings(openAiModel = "tts-1", openAiVoice = "cedar"))

        val loaded = TtsSettingsStore(context, cipher).settings.value
        assertEquals("tts-1", loaded.openAiModel)
        assertEquals("coral", loaded.openAiVoice)
    }
}
