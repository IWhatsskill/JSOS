package com.jsos.phone.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsos.design.phone.screens.HudNotificationChoice
import com.jsos.design.phone.screens.HudNotificationChoices
import com.jsos.phone.data.HudNotificationStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun HudNotificationPreferences(access: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { HudNotificationStore(context) }
    val settings by store.settings.collectAsStateWithLifecycle(initialValue = remember(store) { store.read() })
    var apps by remember(store) { mutableStateOf<List<HudNotificationChoice>?>(null) }
    var failed by remember(store) { mutableStateOf(false) }
    val observed by HudNotificationStore.observedPackages.collectAsStateWithLifecycle()
    var revision by remember(store) { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        revision++
    }
    LaunchedEffect(store, revision, observed) {
        failed = false
        try {
            apps = withContext(Dispatchers.IO) { store.apps().map { HudNotificationChoice(it.packageName, it.label) } }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            failed = true
        }
    }
    HudNotificationChoices(
        apps = apps,
        selected = settings.selected,
        preview = settings.preview,
        loadFailed = failed,
        onSelect = { id, checked -> store.setSelected(id, checked) },
        onPreview = { store.setPreview(it) },
        enabled = settings.enabled,
        onEnabled = store::setEnabled,
        onRetry = { revision++ },
        access = access,
    )
}
