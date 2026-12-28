package com.dino.message.corefeature.presentation.activity

import androidx.compose.runtime.getValue
import androidx.navigation.compose.currentBackStackEntryAsState
import com.dino.message.corefeature.domain.config.AppConfig
import com.dino.message.reportfeature.data.remote.SafetyApi
import com.dino.message.reportfeature.presentation.screen.LocalSafetyControls
import com.dino.message.reportfeature.presentation.screen.SafetyControls
import com.dino.message.reportfeature.presentation.screen.SafetyDialogs
import com.dino.message.corefeature.presentation.platform.rememberAndroidSaveDocument
import com.dino.message.BuildConfig
import com.dino.message.corefeature.presentation.util.LocalRelativeTimeFormatter
import com.dino.message.corefeature.presentation.util.getRelativeTimeLabel
import com.dino.message.threadfeature.presentation.component.MobileThreadPostMedia
import com.dino.message.threadfeature.presentation.component.AndroidPostGallerySaver
import com.dino.message.threadfeature.presentation.component.LocalPostGallerySaver
import com.dino.message.threadfeature.presentation.component.LocalThreadPostMedia
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.dino.message.chatfeature.presentation.component.LocalMobileConversationPlatform
import com.dino.message.chatfeature.presentation.screen.rememberAndroidConversationPlatform
import com.dino.message.chatfeature.presentation.component.AndroidVoicePlaybackEngine
import com.dino.message.chatfeature.presentation.component.ChatVoiceBubble
import com.dino.message.chatfeature.presentation.component.LocalChatTextDirection
import com.dino.message.chatfeature.presentation.component.LocalChatVoiceBubble
import com.dino.message.chatfeature.presentation.component.LocalConversationListPlatform
import com.dino.message.chatfeature.presentation.component.rememberAndroidConversationListPlatform
import com.dino.message.corefeature.presentation.util.rememberLayoutDirection
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.presentation.util.toLayoutDirection
import com.dino.message.corefeature.domain.model.toLocale
import com.dino.message.corefeature.domain.notification.AppNotificationController
import com.dino.message.corefeature.domain.notification.NotificationSocketController
import com.dino.message.corefeature.domain.session.SessionProvider
import com.dino.message.corefeature.presentation.activity.theme.SecMessageTheme
import com.dino.message.corefeature.presentation.platform.LocalPlatformBackHandler
import com.dino.message.corefeature.presentation.platform.LocalPlatformMediaRenderer
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import com.dino.message.corefeature.presentation.platform.rememberAndroidPlatformBackHandler
import com.dino.message.corefeature.presentation.platform.rememberAndroidPlatformMediaRenderer
import com.dino.message.corefeature.presentation.platform.rememberAndroidPlatformUiEffect
import com.dino.message.corefeature.presentation.navigation.AndroidIntentDeepLinkHandler
import com.dino.message.corefeature.data.upload.rememberAndroidUploadMediaPicker
import com.dino.message.corefeature.presentation.navigation.MobileRouteContent
import com.dino.message.corefeature.presentation.navigation.AppShell
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.navigation.NotificationClearTarget
import com.dino.message.corefeature.presentation.navigation.acceptsMobileNotification
import com.dino.message.corefeature.presentation.util.LocaleUtils
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.KoinStateHolderFactory
import com.dino.message.corefeature.presentation.viewmodel.LocalStateHolderFactory
import com.dino.message.corefeature.presentation.viewmodel.MainActivityViewModel
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.threadfeature.presentation.music.MusicPlaybackManager
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController
import com.dino.message.threadfeature.presentation.music.LocalPlaylistTrackSaver
import com.dino.message.threadfeature.presentation.music.AndroidPlaylistTrackSaver
import com.dino.message.threadfeature.presentation.component.LocalMobileVideoSurface
import com.dino.message.threadfeature.presentation.component.AndroidStoryExporter
import com.dino.message.threadfeature.presentation.component.LocalStoryExporter
import com.dino.message.threadfeature.presentation.component.rememberAndroidStoryPicker
import com.dino.message.profilefeature.presentation.screen.AndroidMediaSubmissionsDialog
import com.dino.message.threadfeature.presentation.screen.rememberAndroidPostMediaPicker
import com.dino.message.chatfeature.presentation.component.LocalMicrophonePermission
import com.dino.message.chatfeature.presentation.component.LocalPlatformAudioRecorderFactory
import com.dino.message.chatfeature.presentation.component.PlatformAudioRecorderFactory
import com.dino.message.chatfeature.presentation.component.rememberAndroidMicrophonePermission
import com.dino.message.corefeature.presentation.platform.PlatformVideoPlayer
import com.dino.message.corefeature.presentation.platform.PlatformVideoResizeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.koin.android.ext.android.inject
import androidx.lifecycle.lifecycleScope
import com.dino.message.corefeature.data.socket.AppSocketManager
import com.dino.message.corefeature.presentation.navigation.StoredAccountKeyRecovery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val appNotificationController: AppNotificationController by inject()

    private val notificationSocketController: NotificationSocketController by inject()

    private val androidIntentDeepLinkHandler: AndroidIntentDeepLinkHandler by inject()

    private val uiEventBus: UiEventBus by inject()

    private val safetyApi: SafetyApi by inject()
    private val appConfig: AppConfig by inject()
    private val sessionProvider: SessionProvider by inject()
    private val keyRecovery: StoredAccountKeyRecovery by inject()
    private val appSocket: AppSocketManager by inject()
    private val audioRecorderFactory: PlatformAudioRecorderFactory by inject()
    private val pendingRoute = MutableStateFlow<AppRoute?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) com.dino.message.PushReceipt.record(this, intent?.getStringExtra("delivery_id"), "opened")

        pendingRoute.value = savedInstanceState?.getString(PENDING_NOTIFICATION_ROUTE)?.let { route ->
            try {
                Json.decodeFromString<AppRoute>(route)
            } catch (_: SerializationException) {
                null
            }
        }
        if (savedInstanceState == null) handleDeepLink(intent)
        connectNotificationSocket()
        appSocket.registerListener("phone-key", "account_public_key_updated") { refreshPhoneKey() }
        appSocket.registerListener("phone-key", "connect") { refreshPhoneKey() }

        requestPostNotificationsPermissionIfNeeded()

        // Determine the system theme based on the current configuration
        val systemTheme =
            when (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) {
                Configuration.UI_MODE_NIGHT_YES -> true
                Configuration.UI_MODE_NIGHT_NO -> false
                else -> false
            }

        val fixedPalette = BuildConfig.DEBUG && intent.getBooleanExtra("secmessage.qa.fixedPalette", false)
        enableEdgeToEdge()
        setContent {
            val stateHolderFactory = remember { KoinStateHolderFactory() }
            CompositionLocalProvider(LocalStateHolderFactory provides stateHolderFactory) {
                val viewModel: MainActivityViewModel = rememberStateHolder()

                // Retrieve the app theme and app language from the view model
                val theme = viewModel.getSystemTheme(systemTheme).collectAsState(initial = systemTheme)
                val appLanguage = viewModel.appLanguage.collectAsState(initial = AppLanguage.Farsi)

                val platformUiEffect = rememberAndroidPlatformUiEffect()
                val platformBackHandler = rememberAndroidPlatformBackHandler()
                val platformMediaRenderer = rememberAndroidPlatformMediaRenderer()
                val conversationListPlatform = rememberAndroidConversationListPlatform()
                val saveDocument = rememberAndroidSaveDocument()
                val playlistSaver = remember(saveDocument) { AndroidPlaylistTrackSaver(applicationContext, saveDocument) }
                val conversationPlatform = rememberAndroidConversationPlatform()
                val microphonePermission = rememberAndroidMicrophonePermission()
                val postGallerySaver = remember(saveDocument) { AndroidPostGallerySaver(applicationContext, saveDocument) }
                val storyExporter = remember { AndroidStoryExporter(applicationContext) }

                val navController = rememberNavController()
                val backStackEntry by navController.currentBackStackEntryAsState()
                val safety = remember { SafetyControls(safetyApi, appConfig.baseUrl) }
                val signedInAccount = backStackEntry?.let { safetyApi.username }
                val messagingAccount = keyRecovery.sendingAccount.collectAsState().value
                LaunchedEffect(navController) { routeNotificationIntents(navController) }

                // Set the app's locale based on the selected language
                LocaleUtils.setLocale(LocalContext.current, appLanguage.value.toLocale())

                SecMessageTheme(
                    darkTheme = theme.value,
                    appLanguage = appLanguage.value,
                    dynamicColor = !fixedPalette,
                ) {
                    CompositionLocalProvider(
                        LocalSafetyControls provides safety,
                        LocalPlatformUiEffect provides platformUiEffect,
                        LocalPlatformBackHandler provides platformBackHandler,
                        LocalPlatformMediaRenderer provides platformMediaRenderer,
                        LocalMediaPlaybackController provides MusicPlaybackManager,
                        LocalPlaylistTrackSaver provides playlistSaver,
                        LocalPlatformAudioRecorderFactory provides audioRecorderFactory,
                        LocalMicrophonePermission provides microphonePermission,
                        LocalPostGallerySaver provides postGallerySaver,
                        LocalStoryExporter provides storyExporter,
                        LocalMobileVideoSurface provides { story, modifier ->
                            PlatformVideoPlayer(
                                url = story.source,
                                modifier = modifier,
                                useController = story.controls,
                                repeat = story.repeat,
                                resizeMode = if (story.zoom) PlatformVideoResizeMode.Zoom else PlatformVideoResizeMode.Fit,
                                isPaused = story.paused,
                                playWhenReady = !story.paused,
                                pauseCompetingAudio = story.pauseCompetingAudio,
                                transparentShutter = story.transparentShutter,
                                onBufferingChanged = story.onBuffering,
                                onDurationKnown = story.onDuration,
                                onStarted = story.onStarted,
                                onProgress = story.onProgress,
                                onCompleted = story.onCompleted,
                                onPlaybackError = story.onError,
                            )
                        },
                        LocalMobileConversationPlatform provides conversationPlatform,
                        LocalConversationListPlatform provides conversationListPlatform,
                        LocalChatTextDirection provides { text -> rememberLayoutDirection(text) },
                        LocalChatVoiceBubble provides { url, sent ->
                            val scope = rememberCoroutineScope()
                            ChatVoiceBubble(url, sent) { AndroidVoicePlaybackEngine(scope) }
                        },
                        LocalRelativeTimeFormatter provides ::getRelativeTimeLabel,
                        LocalThreadPostMedia provides MobileThreadPostMedia,
                        LocalLayoutDirection provides appLanguage.value.toLayoutDirection()
                    ) {
                        AppShell(
                            navController, uiEventBus, stateHolderFactory,
                            overlay = { SafetyDialogs(safety, signedInAccount, appLanguage.value == AppLanguage.Farsi) },
                        ) { route ->
                            MobileRouteContent(
                                route,
                                encryptedMessagingReady = messagingAccount != null,
                                mediaPicker = { rememberAndroidUploadMediaPicker() },
                                storyPicker = { rememberAndroidStoryPicker() },
                                mediaSubmissions = { dismiss -> AndroidMediaSubmissionsDialog(dismiss) },
                                postPicker = { rememberAndroidPostMediaPicker() },
                                audioPicker = { rememberAndroidUploadMediaPicker(allowUnknownAudioMime = true) },
                                observeResume = { refresh ->
                                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pendingRoute.value?.let { route ->
            outState.putString(PENDING_NOTIFICATION_ROUTE, Json.encodeToString<AppRoute>(route))
        }
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        com.dino.message.PushReceipt.record(this, intent.getStringExtra("delivery_id"), "opened")
        setIntent(intent)
        handleDeepLink(intent)
    }

    override fun onResume() {
        super.onResume()
        connectNotificationSocket()
        refreshPhoneKey()
    }

    private fun refreshPhoneKey() {
        lifecycleScope.launch {
            try {
                keyRecovery.refreshMessagingKey()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed key check does not make the stored key obsolete.
            }
        }
    }

    override fun onStop() {
        super.onStop()
        notificationSocketController.disconnect()
        if (isFinishing) {
            MusicPlaybackManager.stop()
        }
    }

    override fun onDestroy() {
        appSocket.unregisterOwner("phone-key")
        notificationSocketController.disconnect()
        super.onDestroy()
    }

    private fun connectNotificationSocket() {
        notificationSocketController.connectIfAuthenticated()
    }

    private fun requestPostNotificationsPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return

        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), POST_NOTIFICATIONS_REQUEST_CODE)
    }

    private fun handleDeepLink(intent: Intent?) {
        val command = androidIntentDeepLinkHandler.consume(intent) ?: return
        when (val target = command.notificationClearTarget) {
            is NotificationClearTarget.PrivateChat -> appNotificationController.clearPrivateChat(target.username)
            is NotificationClearTarget.GroupChat -> appNotificationController.clearGroupChat(target.groupId)
            null -> Unit
        }

        pendingRoute.value = command.route
    }

    private suspend fun routeNotificationIntents(navigator: NavHostController) {
        combine(pendingRoute, navigator.currentBackStackEntryFlow) { route, entry ->
            val destination = entry.destination
            route?.takeIf {
                sessionProvider.hasActiveSession() && destination.acceptsMobileNotification()
            }
        }.collect { route ->
            if (route != null && pendingRoute.compareAndSet(route, null)) {
                try {
                    navigator.navigate(route) { launchSingleTop = true }
                } catch (error: IllegalArgumentException) {
                    Log.e("MainActivity", "Unable to open notification destination", error)
                }
            }
        }
    }

    companion object {
        private const val PENDING_NOTIFICATION_ROUTE = "pending_notification_route"
        private const val POST_NOTIFICATIONS_REQUEST_CODE = 1001
    }
}
