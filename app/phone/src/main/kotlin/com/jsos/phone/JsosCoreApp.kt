package com.jsos.phone

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.ProvideUiLanguage
import com.jsos.design.localization.UiResources
import com.jsos.design.localization.uiString
import com.jsos.design.phone.components.JsosTab
import com.jsos.design.phone.components.SettingsRow
import com.jsos.design.phone.screens.ChatActions
import com.jsos.design.phone.screens.ChatScreen
import com.jsos.design.phone.screens.ChatWorkPage
import com.jsos.design.phone.screens.HomeActions
import com.jsos.design.phone.screens.HomeScreen
import com.jsos.design.phone.screens.PhoneSettingsLink
import com.jsos.design.phone.screens.PhoneSettingsPage
import com.jsos.design.phone.screens.RecognitionCardActions
import com.jsos.design.phone.screens.SettingsActions
import com.jsos.design.phone.screens.SettingsRowState
import com.jsos.design.phone.screens.SettingsScreen
import com.jsos.design.phone.screens.VoiceActions
import com.jsos.design.phone.screens.VoiceCardActions
import com.jsos.design.phone.screens.VoiceScreen
import com.jsos.extension.phone.ExtensionNavigation
import com.jsos.phone.core.CoreRuntime
import com.jsos.phone.data.hasApproximateLocation
import com.jsos.phone.hud.MapsNavigationListener
import com.jsos.phone.ui.ChatViewModel
import com.jsos.phone.ui.CoreDiagnostics
import com.jsos.phone.ui.CoreMenuShell
import com.jsos.phone.ui.HomeViewModel
import com.jsos.phone.ui.HudNotificationPreferences
import com.jsos.phone.ui.RecognitionSettingsViewModel
import com.jsos.phone.ui.SessionDiffPanel
import com.jsos.phone.ui.SettingsViewModel
import com.jsos.phone.ui.SharedBrowserDialog
import com.jsos.phone.ui.ToolActivityRow
import com.jsos.phone.ui.VoiceSettingsViewModel
import com.jsos.phone.ui.VoiceViewModel
import com.jsos.phone.ui.rememberPhoneChatAttachments
import com.jsos.transport.rokid.HiRokidAuthorization

/**
 * The Core app shell: four tabs over the design-system screens, every screen on the live Core
 * state through its view model. Live Talk asks for the microphone permission on first use.
 */
@Composable
fun JsosCoreApp(runtime: CoreRuntime) {
    val uiLanguage by runtime.uiLanguage.collectAsStateWithLifecycle()
    ProvideUiLanguage(uiLanguage, mirrorLayout = true) {
        JsosCoreAppContent(runtime, uiLanguage)
        runtime.approvals?.let { PhoneApprovalCard(it) }
    }
}

@Composable
private fun JsosCoreAppContent(
    runtime: CoreRuntime,
    uiLanguage: String,
) {
    val connectionSettings by runtime.settings.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(if (connectionSettings.isConfigured) JsosTab.Chat else JsosTab.Home) }
    var chatEntry by remember { mutableIntStateOf(0) }
    // A screen a private overlay added (docs/decisions/0004), open over the tabs; none in the public app.
    var extensionScreen by rememberSaveable { mutableStateOf<String?>(null) }
    var returnToTool by rememberSaveable { mutableStateOf(false) }
    var configuring by rememberSaveable { mutableStateOf(false) }
    var settingsPage by rememberSaveable { mutableStateOf(PhoneSettingsPage.Overview) }
    var settingsOrigin by rememberSaveable { mutableStateOf<JsosTab?>(null) }
    var originTool by rememberSaveable { mutableStateOf<String?>(null) }
    var originPage by rememberSaveable { mutableStateOf(PhoneSettingsPage.Overview) }
    var settingsReturnPage by rememberSaveable { mutableStateOf<PhoneSettingsPage?>(null) }
    val onTab: (JsosTab) -> Unit = {
        if (it == JsosTab.Chat && tab == JsosTab.Chat) chatEntry++
        extensionScreen = null
        tab = it
        settingsPage = PhoneSettingsPage.Overview
        settingsOrigin = null
        originTool = null
        originPage = PhoneSettingsPage.Overview
        settingsReturnPage = null
    }
    val openSettings: (PhoneSettingsPage) -> Unit = { page ->
        if (tab != JsosTab.Settings || extensionScreen != null) {
            settingsOrigin = tab
            originTool = extensionScreen
            originPage = settingsPage
        }
        extensionScreen = null
        settingsPage = page
        tab = JsosTab.Settings
    }

    fun openDiagnosticsTarget(page: PhoneSettingsPage) {
        settingsReturnPage = settingsPage
        settingsPage = page
    }
    val settingsBack: () -> Unit = {
        val returnPage = settingsReturnPage
        if (returnPage != null) {
            settingsPage = returnPage
            settingsReturnPage = null
        } else {
            settingsPage = if (originTool == null) PhoneSettingsPage.Overview else originPage
            extensionScreen = originTool
            settingsOrigin?.let { tab = it }
            settingsOrigin = null
            originTool = null
            originPage = PhoneSettingsPage.Overview
        }
    }
    BackHandler(
        enabled =
            extensionScreen != null || tab != JsosTab.Chat && (tab != JsosTab.Home || connectionSettings.isConfigured),
    ) {
        when {
            extensionScreen != null && configuring && returnToTool -> {
                configuring = false
                returnToTool = false
            }
            extensionScreen != null -> extensionScreen = null
            tab == JsosTab.Settings && settingsPage == PhoneSettingsPage.HudNotifications ->
                settingsPage =
                    PhoneSettingsPage.Hud
            tab == JsosTab.Settings && settingsPage != PhoneSettingsPage.Overview -> settingsBack()
            else -> onTab(if (connectionSettings.isConfigured) JsosTab.Chat else JsosTab.Home)
        }
    }
    val home: HomeViewModel = viewModel { HomeViewModel(runtime) }
    val chat: ChatViewModel = viewModel { ChatViewModel(runtime) }
    val voice: VoiceViewModel = viewModel { VoiceViewModel(runtime) }
    val settings: SettingsViewModel = viewModel { SettingsViewModel(runtime) }
    val voiceSettings: VoiceSettingsViewModel = viewModel { VoiceSettingsViewModel(runtime) }
    val recognitionSettings: RecognitionSettingsViewModel = viewModel { RecognitionSettingsViewModel(runtime) }
    val context = LocalContext.current
    val weatherPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
            runtime.hud.setWeatherEnabled(allowed)
            if (!allowed) {
                android.widget.Toast
                    .makeText(
                        context,
                        UiResources(context, runtime.uiLanguage.value).text(R.string.jsos_core_shell_weather_location),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
            }
        }
    val tools = runtime.extensionScreens
    LaunchedEffect(Unit) {
        voice.setMicGranted(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var pendingMic by rememberSaveable { mutableStateOf<PhoneMicAction?>(null) }
    val runMicAction: (PhoneMicAction) -> Unit = { action ->
        when (action) {
            PhoneMicAction.Live -> voice.startLiveTalk()
            PhoneMicAction.Listen -> voice.listenOnce()
            PhoneMicAction.Wake -> voice.startWake()
            PhoneMicAction.Dictate -> chat.dictate()
        }
    }
    val micPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val action = pendingMic
            pendingMic = null
            voice.setMicGranted(granted)
            if (granted && action != null) runMicAction(action)
        }
    val withMicrophone: (PhoneMicAction) -> Unit = { action ->
        val granted =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        voice.setMicGranted(granted)
        if (granted) {
            runMicAction(action)
        } else if (pendingMic == null) {
            pendingMic = action
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val startLiveTalk = {
        tab = JsosTab.Voice
        withMicrophone(PhoneMicAction.Live)
    }
    val phoneAttachments = rememberPhoneChatAttachments(chat)
    val blePermissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted.values.all { it }) settings.scan()
        }
    val hiRokid =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            settings.hiRokidResult(result.resultCode, result.data)
        }
    val pickApk =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let(settings::installHud)
        }
    CoreMenuShell(
        runtime = runtime,
        chat = chat,
        onTab = onTab,
        onExtension = {
            configuring = false
            returnToTool = false
            extensionScreen = it
        },
        onNewSession = home::newSession,
    ) {
        val screen = tools.firstOrNull { it.id == extensionScreen }
        if (screen != null) {
            key(screen.id, configuring) {
                screen.content(
                    ExtensionNavigation(
                        settings = configuring,
                        onTab = onTab,
                        openSettings = {
                            returnToTool = true
                            configuring = true
                        },
                        close = {
                            if (configuring && returnToTool) {
                                configuring = false
                                returnToTool = false
                            } else {
                                extensionScreen = null
                            }
                        },
                    ),
                )
            }
        } else {
            when (tab) {
                JsosTab.Home -> {
                    val state by home.state.collectAsStateWithLifecycle()
                    HomeScreen(
                        state = state,
                        onTab = onTab,
                        actions =
                            HomeActions(
                                onDisconnect = home::disconnect,
                                onGlassesMode = home::setGlassesMode,
                                onQuickAction = { id ->
                                    when (id) {
                                        HomeActions.CHAT -> onTab(JsosTab.Chat)
                                        HomeActions.HUD -> openSettings(PhoneSettingsPage.Hud)
                                        HomeActions.GATEWAY -> openSettings(PhoneSettingsPage.Gateway)
                                        else -> Unit
                                    }
                                },
                                onSelectSession = home::selectSession,
                                onNewSession = home::newSession,
                            ),
                    )
                }
                JsosTab.Chat ->
                    key(chatEntry) {
                        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { runtime.client.chatVisible() }
                    val state by chat.state.collectAsStateWithLifecycle()
                        val route = state.gatewayFingerprint
                        val session = state.sessionKey
                        val connection by runtime.hudLink.collectAsStateWithLifecycle()
                        val quietUntil by runtime.hud.quietUntil.collectAsStateWithLifecycle()
                        ChatScreen(
                            quietUntil = quietUntil,
                            onQuiet = runtime.hud::setQuiet,
                            hudOnline = connection is com.jsos.transport.rokid.HudLinkState.Ready,
                            openHud = { openSettings(PhoneSettingsPage.Hud) },
                            state = state,
                            onTalk = startLiveTalk,
                            onRefresh = chat::refreshConversation,
                            onContext = chat::refreshContext,
                            activityRow = { messageId -> ToolActivityRow(runtime.client, route, session, messageId) },
                            replyImages = { id ->
                                if (route != null && session != null) {
                                    com.jsos.phone.ui.ReplyImageStrip(runtime.client, route, session, id)
                                }
                            },
                            workPanel = { page, dismiss, insert ->
                                if (session == null || route == null) {
                                    androidx.compose.material3.AlertDialog(
                                        onDismissRequest = dismiss,
                                        title = {
                                            androidx.compose.material3.Text(
                                                uiString(R.string.jsos_core_shell_no_active_session),
                                            )
                                        },
                                        text = {
                                            androidx.compose.material3.Text(
                                                uiString(R.string.jsos_core_shell_connect_and_open),
                                            )
                                        },
                                        confirmButton = {
                                            androidx.compose.material3.TextButton(onClick = dismiss) {
                                                androidx.compose.material3.Text(
                                                    uiString(R.string.jsos_core_shell_close),
                                                )
                                            }
                                        },
                                    )
                                } else {
                                    val insertForOwner: (String) -> Unit = {
                                        if (runtime.client.currentGatewayFingerprint == route &&
                                            runtime.client.currentSessionKey.value == session
                                        ) {
                                            insert(it)
                                        }
                                    }
                                    when (page) {
                                        ChatWorkPage.Diff ->
                                            SessionDiffPanel(
                                                runtime.client,
                                                route,
                                                session,
                                                state.agents
                                                    .firstOrNull {
                                                        it.selected
                                                    }?.id,
                                                dismiss,
                                                insertForOwner,
                                            )
                                        ChatWorkPage.Browser ->
                                            SharedBrowserDialog(
                                                runtime.client,
                                                session,
                                                insertForOwner,
                                                dismiss,
                                            )
                                    }
                                }
                            },
                            attachments = { dismiss ->
                                val choices =
                                    listOf(
                                        Triple(
                                            uiString(R.string.jsos_core_shell_phone_camera),
                                            JsosIcons.Camera,
                                            phoneAttachments.camera,
                                        ),
                                        Triple(
                                            uiString(R.string.jsos_core_shell_gallery),
                                            JsosIcons.Photo,
                                            phoneAttachments.gallery,
                                        ),
                                        Triple(
                                            uiString(R.string.jsos_core_shell_insert_file),
                                            JsosIcons.Layers,
                                            phoneAttachments.textFile,
                                        ),
                                        Triple(
                                            uiString(R.string.jsos_core_shell_insert_location),
                                            JsosIcons.Spark,
                                            phoneAttachments.location,
                                        ),
                                    )
                                choices.forEach { (label, icon, action) ->
                                    androidx.compose.material3
                                        .DropdownMenuItem(leadingIcon = {
                                            androidx.compose.material3.Icon(
                                                icon,
                                                null,
                                            )
                                        }, text = {
                                            androidx.compose.material3.Text(
                                                label,
                                            )
                                        }, onClick = {
                                            dismiss()
                                            action()
                                        })
                                }
                            },
                            onTab = onTab,
                            actions =
                                ChatActions(
                                    onComposerChange = { chat.setComposer(it, route, session) },
                                    latestComposerText = { chat.composerText(route, session) },
                                    onSend = { chat.send(route, session) },
                                    onSteer = { chat.send(route, session, steer = true) },
                                    onStopReply = { chat.stopReply(route, session) },
                                    onLoadOlder = chat::loadOlder,
                                    onCamera = chat::takePhoto,
                                    onToggleSpeak = chat::toggleSpeak,
                                    onSelectModel = chat::selectModel,
                                    onHideModel = chat::hideModel,
                                    onShowModel = chat::showModel,
                                    onOpenModels = chat::refreshModels,
                                    onOpenAgents = chat::refreshAgents,
                                    onSelectAgent = chat::selectAgent,
                                    onSelectThinking = chat::selectThinking,
                                    onSelectFastMode = chat::selectFastMode,
                                    onOpenAccess = { chat.openAccess(route, session) },
                                    onSelectAccess = { shown, mode -> chat.selectAccess(route, session, shown, mode) },
                                    onSelectSession = chat::selectSession,
                                    onHideSession = chat::hideSession,
                                    onShowSession = chat::showSession,
                                    onDropPhoto = chat::dropPhoto,
                                    onMic = { withMicrophone(PhoneMicAction.Dictate) },
                                ),
                        )
                    }
                JsosTab.Voice -> {
                    val state by voice.state.collectAsStateWithLifecycle()
                    val visualLink by runtime.hudLink.collectAsStateWithLifecycle()
                    val visualEnabled by runtime.hud.talkVisualEnabled.collectAsStateWithLifecycle(initialValue = false)
                    VoiceScreen(
                        muted =
                            runtime.talk.inputMuted
                                .collectAsStateWithLifecycle()
                                .value,
                        onMute = runtime.talk::setInputMuted,
                        stopPlayback = runtime.talk::stopSpeaking,
                        state = state,
                        visualLabel = (visualLink as? com.jsos.transport.rokid.HudLinkState.Ready)?.talkVisual,
                        visualEnabled = visualEnabled,
                        onVisualChange = runtime.hud::setTalkVisualEnabled,
                        onTab = onTab,
                        actions =
                            VoiceActions(
                                onOpenPlayback = { openSettings(PhoneSettingsPage.Tts) },
                                onOpenRecognition = { openSettings(PhoneSettingsPage.Recognition) },
                                onListenOnce = { withMicrophone(PhoneMicAction.Listen) },
                                onStartLive = startLiveTalk,
                                onStopLive = voice::stopLiveTalk,
                                onGlassesMode = voice::setGlassesMode,
                                onStartWake = { withMicrophone(PhoneMicAction.Wake) },
                                onStopWake = voice::stopWake,
                                onToggleTts = voice::toggleTts,
                            ),
                    )
                }
                JsosTab.Settings ->
                    key(settingsPage) {
                        val state by settings.state.collectAsStateWithLifecycle()
                        val voiceForm by voiceSettings.state.collectAsStateWithLifecycle()
                        val recognitionForm by recognitionSettings.state.collectAsStateWithLifecycle()
                        val weatherEnabled by runtime.hud.weatherEnabled.collectAsStateWithLifecycle()
                        val hudLayout by runtime.hud.hudLayout.collectAsStateWithLifecycle()
                        val hudMenuStyle by runtime.hud.hudMenuStyle.collectAsStateWithLifecycle()
                        SettingsScreen(
                            state = state,
                            uiLanguageTag = uiLanguage,
                            onUiLanguageChange = runtime::setUiLanguage,
                            hudLayout = hudLayout,
                            onHudLayoutChange = runtime.hud::setHudLayout,
                            weatherEnabled = weatherEnabled,
                            onWeatherChange = { on ->
                                if (!on || hasApproximateLocation(context)) {
                                    runtime.hud.setWeatherEnabled(on)
                                } else {
                                    weatherPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                                }
                            },
                            hudMenuStyle = hudMenuStyle,
                            onHudMenuStyleChange = runtime.hud::setHudMenuStyle,
                            mapsAccess = { NotificationAccessRow(forMaps = true) },
                            measurementAccess = {
                                com.jsos.phone.ui
                                    .MeasurementPermissions()
                            },
                            hudNotifications = {
                                HudNotificationPreferences {
                                    NotificationAccessRow(
                                        forMaps = false,
                                    )
                                }
                            },
                            diagnostics = {
                                CoreDiagnostics(
                                    runtime = runtime,
                                    onOpenGateway = { openDiagnosticsTarget(PhoneSettingsPage.Gateway) },
                                    onOpenHud = { openDiagnosticsTarget(PhoneSettingsPage.Hud) },
                                    notificationAccess = { NotificationAccessRow(forMaps = false) },
                                )
                            },
                            audioOptions = { query ->
                                val term = query.trim()
                                val audio by voice.state.collectAsStateWithLifecycle()
                                if ("Agent Wake".contains(term, true)) {
                                    com.jsos.design.phone.components.OptionRow(
                                        "Agent Wake",
                                        JsosIcons.Voice,
                                        checked = audio.wakeOn,
                                    ) {
                                        if (audio.wakeOn) voice.stopWake() else withMicrophone(PhoneMicAction.Wake)
                                    }
                                }
                            },
                            readingOptions =
                                if (settingsPage == PhoneSettingsPage.Overview) {
                                    runtime.voiceOptions.map { option ->
                                        val enabled by option.enabled.collectAsStateWithLifecycle()
                                        PhoneSettingsLink(option.title, icon = JsosIcons.Wave, checked = enabled) {
                                            option.update(!enabled)
                                        }
                                    }
                                } else {
                                    emptyList()
                                },
                            toolSettings =
                                if (settingsPage == PhoneSettingsPage.Overview) {
                                    tools.sortedBy { it.priority }.mapNotNull { tool ->
                                        if (tool.settingsLabel == null && !tool.showInTools) return@mapNotNull null
                                        PhoneSettingsLink(
                                            title = tool.settingsLabel?.invoke() ?: tool.label,
                                            detail = tool.summary?.invoke(),
                                            icon = tool.icon,
                                        ) {
                                            returnToTool = false
                                            configuring = true
                                            extensionScreen = tool.id
                                        }
                                    }
                                } else {
                                    emptyList()
                                },
                            page = settingsPage,
                            onPage = { if (it == PhoneSettingsPage.Overview) settingsBack() else settingsPage = it },
                            onTab = onTab,
                            actions =
                                SettingsActions(
                                    onRow = settings::onRow,
                                    onLanguage = settings::setLanguage,
                                    onRetryNow = settings::retryNow,
                                    onRecoverDevice = settings::recoverDevice,
                                    onWakeOnStream = settings::setWakeOnStream,
                                onQuiet = runtime.hud::setQuiet,
                                    onDarkHudVoice = settings::setDarkHudVoice,
                                    onBrightness = settings::setBrightness,
                                    onForget = settings::forget,
                                    onHostChange = settings::editHost,
                                    onChatAlias = settings::setChatAlias,
                                    onTokenChange = settings::editToken,
                                    onSave = settings::save,
                                    onDisconnect = settings::disconnect,
                                    onReplyMode = settings::setReplyMode,
                                    onAccessKeyChange = settings::editAccessKey,
                                    onClientSecretChange = settings::editClientSecret,
                                    onSaveCredentials = settings::saveKeys,
                                    onEditKeys = settings::editKeys,
                                    onCancelKeys = settings::cancelKeys,
                                    onToggleKeysVisible = settings::toggleKeysVisible,
                                    onCarrier = settings::chooseCarrier,
                                    onScan = {
                                        if (!settings.scan()) {
                                            blePermissions.launch(
                                                runtime.hud.scanPermissions.toTypedArray(),
                                            )
                                        }
                                    },
                                    onStopScan = settings::stopScan,
                                    onPair = settings::pair,
                                    onReconnect = settings::reconnect,
                                    onHiRokid = { hiRokid.launch(HiRokidAuthorization.intent()) },
                                    onHudDisconnect = settings::hudDisconnect,
                                    onStartHud = settings::startHud,
                                    onInstallHud = { pickApk.launch(APK_MIME) },
                                    onCancelInstallHud = settings::cancelInstallHud,
                                ),
                            voice = voiceForm,
                            voiceActions =
                                VoiceCardActions(
                                    onProvider = voiceSettings::selectProvider,
                                    onKeyChange = voiceSettings::editKey,
                                    onModel = voiceSettings::selectModel,
                                    onVoice = voiceSettings::selectVoice,
                                    onLoadVoices = voiceSettings::loadVoices,
                                    onSave = voiceSettings::save,
                                    onOutput = voiceSettings::selectOutput,
                                    onSpeed = voiceSettings::selectSpeed,
                                ),
                            recognition = recognitionForm,
                            recognitionActions =
                                RecognitionCardActions(
                                    onChoice = recognitionSettings::choose,
                                    onKeyChange = recognitionSettings::editKey,
                                    onWordsChange = recognitionSettings::editWords,
                                    onSave = recognitionSettings::save,
                                ),
                        )
                    }
            }
        }
    }
}

@Composable
private fun NotificationAccessRow(forMaps: Boolean) {
    val context = LocalContext.current
    val service = remember(context) { ComponentName(context, MapsNavigationListener::class.java) }
    val notifications = context.getSystemService(NotificationManager::class.java)
    var granted by remember(service) { mutableStateOf(notifications.isNotificationListenerAccessGranted(service)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        granted = notifications.isNotificationListenerAccessGranted(service)
    }
    SettingsRow(
        SettingsRowState(
            section = if (forMaps) uiString(R.string.jsos_core_shell_navigation) else "Android",
            title =
                if (forMaps) {
                    uiString(
                        R.string.jsos_core_shell_maps_on_hud,
                    )
                } else {
                    uiString(R.string.jsos_core_shell_notification_access)
                },
            detail =
                when {
                    !granted && !forMaps -> uiString(R.string.jsos_core_shell_allow_conversations)
                    !granted -> uiString(R.string.jsos_core_shell_allow_notifications)
                    forMaps -> uiString(R.string.jsos_core_shell_allowed_manage_android)
                    else -> uiString(R.string.jsos_core_shell_allowed_messenger)
                },
        ),
    ) {
        val settings =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, service.flattenToString())
            } else {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
        try {
            context.startActivity(settings)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }
}

/** Android does not register a picker for .apk under a stricter type. */
private const val APK_MIME = "application/vnd.android.package-archive"

private enum class PhoneMicAction { Live, Listen, Wake, Dictate }
