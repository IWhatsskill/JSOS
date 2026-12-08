package com.jsos.watch

import com.jsos.design.localization.ProvideUiLanguage
import com.jsos.design.watch.R

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.jsos.design.watch.JsosWatchTheme
import com.jsos.design.watch.screens.WatchCompanion
import com.jsos.design.watch.screens.WatchCoreColors
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

class WatchActivity : ComponentActivity() {
    private val pulseAccess = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        (application as WatchApplication).pulse.permissionResult(granted)
    }

    override fun onPause() {
        (application as WatchApplication).pulse.visible(null)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        val app = application as WatchApplication
        app.verifyPeer()
        app.pulse.visible { permission -> pulseAccess.launch(permission) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as WatchApplication
        setContent {
            val language by app.uiLanguage.collectAsStateWithLifecycle()
            val displayLanguage by app.displayLanguage.collectAsStateWithLifecycle()
            ProvideUiLanguage(displayLanguage, mirrorLayout = true) {
                val base by app.state.collectAsStateWithLifecycle()
                val measuring by app.pulse.measuring.collectAsStateWithLifecycle()
                val state = if (measuring) base.copy(notice = app.uiText(R.string.watch_pulse_measuring)) else base
                DisposableEffect(measuring) {
                    val flag = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                    if (measuring) window.addFlags(flag)
                    onDispose { if (measuring) window.clearFlags(flag) }
                }
                val read = rememberWatchReadAloud()
                val clock = remember { DateFormat.getTimeFormat(this@WatchActivity) }
                val lifecycleOwner = LocalLifecycleOwner.current
                var time by remember { mutableStateOf(clock.format(Date())) }
                LaunchedEffect(lifecycleOwner, clock) {
                    lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        while (isActive) {
                            val now = System.currentTimeMillis()
                            time = clock.format(Date(now))
                            delay(60_000L - now % 60_000L)
                        }
                    }
                }
                LaunchedEffect(state.snapshot?.context) { read.stop() }
                var ticket by rememberSaveable { mutableStateOf<String?>(null) }
                val recognizer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                    val token = ticket ?: return@rememberLauncherForActivityResult
                    ticket = null
                    if (result.resultCode == Activity.RESULT_OK) {
                        val words = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                        app.finishDictation(token, words)
                    } else app.finishDictation(token, null, app.uiText(R.string.watch_cancelled_dictation))
                }
                JsosWatchTheme(colors = WatchCoreColors) {
                    WatchCompanion(
                        uiLanguage = language, selectUiLanguage = app::chooseLanguage,
                        state = state, time = time, readAvailable = read.available, reading = read.speaking,
                        read = read::speak, stopReading = read::stop, command = app::send, discard = app::discard, reviewed = app::reviewedPreviousSend,
                        dictate = { context ->
                            if (ticket == null) app.beginDictation(context)?.let { token ->
                                ticket = token
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                                    .putExtra(RecognizerIntent.EXTRA_PROMPT, app.uiText(R.string.watch_dictate_message))
                                try {
                                    recognizer.launch(intent)
                                } catch (_: ActivityNotFoundException) {
                                    ticket = null
                                    app.finishDictation(token, null, app.uiText(R.string.watch_no_dictation))
                                } catch (_: SecurityException) {
                                    ticket = null
                                    app.finishDictation(token, null, app.uiText(R.string.watch_locked_dictation))
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}
