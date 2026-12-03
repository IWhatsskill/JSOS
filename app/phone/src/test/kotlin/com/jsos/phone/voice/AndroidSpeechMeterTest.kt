package com.jsos.phone.voice

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.os.Looper
import android.speech.RecognitionService
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSpeechRecognizer

@RunWith(AndroidJUnit4::class)
@Config(sdk = [32])
class AndroidSpeechMeterTest {
    @Suppress("DEPRECATION")
    @Test fun rmsNeedsNoWordsAndEndsAtCaptureEndOrReplacement() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val service = ServiceInfo().apply {
            packageName = context.packageName
            name = "TestRecognitionService"
            applicationInfo = context.applicationInfo
        }
        shadowOf(context.packageManager).addResolveInfoForIntent(
            Intent(RecognitionService.SERVICE_INTERFACE), ResolveInfo().apply { serviceInfo = service },
        )
        val engine = AndroidSpeechRecognizer(context)
        assertTrue(engine.available)
        val levels = mutableListOf<Float?>()
        val words = mutableListOf<String>()
        fun listen(): ShadowSpeechRecognizer {
            engine.listenWithLevel("de-DE", { levels += it }, { words += it }) {}
            shadowOf(Looper.getMainLooper()).idle()
            return shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
        }
        val first = listen()
        first.triggerOnRmsChanged(0f)
        first.triggerOnRmsChanged(6f)
        first.triggerOnEndOfSpeech()
        first.triggerOnRmsChanged(12f)
        assertEquals(listOf(0f, .5f, null), levels)
        val second = listen()
        first.triggerOnRmsChanged(12f)
        second.triggerOnRmsChanged(12f)
        engine.stop()
        shadowOf(Looper.getMainLooper()).idle()
        second.triggerOnRmsChanged(6f)
        assertEquals(listOf(0f, .5f, null, 1f, null), levels)
        assertTrue(words.isEmpty())
    }
}
