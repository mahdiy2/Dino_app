package com.dino.message.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.ComposeUIViewController
import com.dino.message.chatfeature.data.IosAttachmentStageStorage
import com.dino.message.chatfeature.data.db.RoomConversationHistoryCache
import com.dino.message.chatfeature.presentation.component.ChatVoiceBubble
import com.dino.message.chatfeature.presentation.component.LocalChatVoiceBubble
import com.dino.message.chatfeature.presentation.component.IosAudioRecorder
import com.dino.message.chatfeature.presentation.component.LocalMobileConversationPlatform
import com.dino.message.chatfeature.presentation.screen.iosConversationPlatform
import com.dino.message.chatfeature.presentation.screen.iosConversationListPlatform
import com.dino.message.chatfeature.presentation.component.conversationDayLabels
import com.dino.message.corefeature.data.crypto.createPlatformMessageCrypto
import com.dino.message.corefeature.data.db.buildMessageDatabase
import com.dino.message.corefeature.data.remote.createAppHttpClient
import com.dino.message.corefeature.data.remote.CommonNetworkExceptionClassifier
import com.dino.message.corefeature.data.remote.util.HttpAPIUtil
import com.dino.message.corefeature.data.socket.RoomSocketOutboundQueueStore
import com.dino.message.corefeature.data.spref.IosAppSettingsStore
import com.dino.message.corefeature.data.spref.IosKeychainSecureKeyValueStore
import com.dino.message.corefeature.data.spref.SPrefManager
import com.dino.message.corefeature.data.upload.IosUploadMediaPicker
import com.dino.message.corefeature.data.upload.loadIosLocalImage
import com.dino.message.corefeature.data.upload.loadIosVideoThumbnail
import com.dino.message.corefeature.presentation.navigation.AccountKeyWorkflow
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.navigation.AuthenticatedApp
import com.dino.message.corefeature.presentation.navigation.FeatureLogger
import com.dino.message.corefeature.presentation.navigation.MobileStartup
import com.dino.message.corefeature.presentation.navigation.ShellRegistrationApi
import com.dino.message.corefeature.presentation.navigation.acceptsMobileNotification
import com.dino.message.corefeature.presentation.platform.IosVideoSurface
import com.dino.message.corefeature.domain.config.AppConfig
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.domain.model.AppTheme
import com.dino.message.corefeature.domain.model.toBoolean
import com.dino.message.corefeature.domain.network.NetworkStatusProvider
import com.dino.message.corefeature.domain.upload.UploadMediaCategory
import com.dino.message.corefeature.presentation.ui.dino.DinoBackdropMode
import com.dino.message.corefeature.presentation.ui.dino.DinoGlassRim
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoBackdropMode
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoGlassContext
import com.dino.message.corefeature.presentation.ui.dino.IosGlassContext
import com.dino.message.corefeature.presentation.ui.dino.DinoGlassFactory
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoReduceMotion
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoGlassRim
import com.dino.message.corefeature.presentation.ui.theme.appTypography
import com.dino.message.corefeature.presentation.ui.theme.secMessageColorScheme
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.crashfeature.data.remote.CrashLogApiService
import com.dino.message.crashfeature.presentation.screen.CrashReportScreen
import com.dino.message.profilefeature.domain.share.ReferralShareLauncher
import com.dino.message.corefeature.presentation.platform.createHttpImageRenderer
import com.dino.message.threadfeature.presentation.component.StoryImageCodec
import com.dino.message.threadfeature.presentation.component.LocalMobileVideoSurface
import com.dino.message.threadfeature.presentation.component.LocalThreadPostMedia
import com.dino.message.threadfeature.presentation.component.MobileThreadPostMedia
import com.dino.message.threadfeature.presentation.component.IosPostGallerySaver
import com.dino.message.threadfeature.presentation.component.IosStoryExporter
import com.dino.message.threadfeature.presentation.component.LocalStoryExporter
import com.dino.message.threadfeature.presentation.component.LocalPostGallerySaver
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController
import com.dino.message.threadfeature.presentation.music.IosMediaPlaybackEngine
import com.dino.message.threadfeature.presentation.music.IosNowPlayingControls
import com.dino.message.threadfeature.presentation.music.IosPlaylistTrackSaver
import com.dino.message.threadfeature.presentation.music.LocalPlaylistTrackSaver
import com.dino.message.threadfeature.presentation.screen.PostMediaPicker
import com.dino.message.threadfeature.presentation.viewmodel.CreatePostViewModel
import com.dino.message.spashscreen.data.remote.SplashApiServiceImpl
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.defaultTimeZone
import platform.UIKit.UIViewController
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIAccessibilityReduceMotionStatusDidChangeNotification
import platform.UIKit.UIAccessibilityIsReduceTransparencyEnabled
import platform.UIKit.UIAccessibilityReduceTransparencyStatusDidChangeNotification
import platform.UIKit.popoverPresentationController
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference

@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
class IosLauncher(backendUrl: String) {
    var glassFactory: DinoGlassFactory? = null

    fun installAttachmentUploader(uploader: IosAttachmentUploader) {
        runtime.session.attachmentTransport = IosAttachmentTransport(baseUrl, uploader)
    }

    private val baseUrl = backendUrl.trimEnd('/') + "/"
    private val runtime = IosRuntime(baseUrl)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    init {
        runtime.vault.onChange = { scope.launch { refreshPreview() } }
        scope.launch {
            runtime.session.featureLogins.collect { refreshPreview() }
        }
    }
    private val pendingDestination = MutableStateFlow<IosNotificationDestination?>(null)
    private val defaults = NSUserDefaults.standardUserDefaults
    private val crashRecoveryId = MutableStateFlow(defaults.stringForKey(CRASH_RECOVERY_ID))
    private val resumeCount = MutableStateFlow(0)
    private var networkConnected = true
    private val networkStatus = object : NetworkStatusProvider {
        override fun isConnected() = networkConnected
    }
    private var backgroundRetry: Job? = null
    private val mediaRecovery = MutableStateFlow<(suspend () -> Boolean)?>(null)

    fun viewController(requestNotifications: () -> Unit): UIViewController {
        var presenter: WeakReference<UIViewController>? = null
        val controller = ComposeUIViewController {
            val picker = remember { IosUploadMediaPicker { presenter?.get() } }
            val conversationPlatform = remember(picker) { iosConversationPlatform(picker) }
            val postPicker = remember(picker) {
                PostMediaPicker { result ->
                    picker.pickMany(
                        setOf(UploadMediaCategory.Image, UploadMediaCategory.Video),
                        CreatePostViewModel.MAX_MEDIA_FILES_PER_POST,
                        result,
                    )
                }
            }
            val referralShare = remember {
                object : ReferralShareLauncher {
                    override fun shareInvite(text: String) {
                        val host = presenter?.get() ?: return
                        val share = UIActivityViewController(listOf(text), null)
                        share.popoverPresentationController()?.let { popover ->
                            popover.sourceView = host.view
                            popover.sourceRect = host.view.bounds
                        }
                        host.presentViewController(share, animated = true, completion = null)
                    }
                }
            }
            val playbackScope = rememberCoroutineScope()
            val playlistSaver = remember { IosPlaylistTrackSaver { presenter?.get() } }
            val destination by pendingDestination.collectAsState()
            val resume by resumeCount.collectAsState()
            val crashId by crashRecoveryId.collectAsState()
            if (crashId != null) {
                val theme by runtime.settings.getTheme().collectAsState(AppTheme.SystemSettings)
                val language by runtime.settings.getLanguage().collectAsState(AppLanguage.English)
                MaterialTheme(
                    colorScheme = secMessageColorScheme(theme.toBoolean(isSystemInDarkTheme())),
                    typography = appTypography(language),
                ) {
                    CrashReportScreen(crashId) {
                        if (defaults.stringForKey(CRASH_RECOVERY_ID) == crashId) {
                            defaults.removeObjectForKey(CRASH_RECOVERY_ID)
                        }
                        crashRecoveryId.value = null
                    }
                }
                return@ComposeUIViewController
            }

            val rim = remember {
                val name = if (kotlin.native.Platform.isDebugBinary) {
                    NSProcessInfo.processInfo.environment["DINO_GLASS_RIM"]
                } else null
                DinoGlassRim.entries.firstOrNull { it.name == name } ?: DinoGlassRim.Directional
            }
            CompositionLocalProvider(
                LocalDinoBackdropMode provides rememberIosDinoBackdropMode(),
                LocalDinoGlassContext provides remember(glassFactory) { glassFactory?.let(::IosGlassContext) },
                LocalDinoReduceMotion provides rememberIosAccessibilitySetting(
                    UIAccessibilityReduceMotionStatusDidChangeNotification,
                    ::UIAccessibilityIsReduceMotionEnabled,
                ),
                LocalDinoGlassRim provides rim,
                LocalMobileConversationPlatform provides conversationPlatform,
                LocalChatVoiceBubble provides { url, sent ->
                    val scope = rememberCoroutineScope()
                    ChatVoiceBubble(url, sent) { IosMediaPlaybackEngine(scope) }
                },
                LocalPlaylistTrackSaver provides playlistSaver,
                LocalThreadPostMedia provides MobileThreadPostMedia,
                LocalPostGallerySaver provides IosPostGallerySaver,
                LocalStoryExporter provides IosStoryExporter,
                LocalMobileVideoSurface provides { story, modifier ->
                    val music = LocalMediaPlaybackController.current
                    LaunchedEffect(story.source, story.paused, story.pauseCompetingAudio) {
                        if (story.pauseCompetingAudio && !story.paused) music?.pauseForCompetingAudio()
                    }
                    IosVideoSurface(
                        story.source, modifier, story.zoom, story.onBuffering, story.onCompleted, {},
                        story = story,
                    )
                },
            ) {
                AuthenticatedApp(
                    runtime.session, runtime.keys, runtime.http, baseUrl, runtime.settings, picker, runtime.images,
                    canPickProfileVideo = true,
                    mobileAppearance = true,
                    mobileStartup = runtime.startup,
                    networkStatus = networkStatus,
                    createConversationServices = runtime::conversationServices,
                    referralShare = referralShare,
                    postMediaPicker = postPicker,
                    observeResume = { refresh -> LaunchedEffect(resume) { refresh() } },
                    currentTimeMillis = { (NSDate().timeIntervalSince1970 * 1000).toLong() },
                    outboundQueue = runtime.outbound,
                    historyCache = runtime.history,
                    attachmentStage = runtime.attachmentStage,
                    createPlaybackEngine = { IosMediaPlaybackEngine(playbackScope, backgroundAudio = true) },
                    playbackControls = { IosNowPlayingControls(it) },
                    conversationListPlatform = {
                        val (today, yesterday) = conversationDayLabels()
                        val zone = platform.Foundation.NSTimeZone.defaultTimeZone
                        remember(today, yesterday, zone, resume) { iosConversationListPlatform(today, yesterday, zone) }
                    },
                    audioRecorderFactory = { IosAudioRecorder() },
                    storyImageCodec = runtime.storyCodec,
                    bindMediaRecovery = { mediaRecovery.value = it },
                ) { navigator, signedIn ->
                    LaunchedEffect(navigator, signedIn) {
                        navigator.currentBackStackEntryFlow.collect { entry ->
                            activeSender = if (entry.destination.hasRoute<AppRoute.Chat>())
                                entry.toRoute<AppRoute.Chat>().chatId else null
                            activeGroup = if (entry.destination.hasRoute<AppRoute.GroupChat>())
                                entry.toRoute<AppRoute.GroupChat>().groupId else 0
                            refreshPreview()
                        }
                    }
                    LaunchedEffect(signedIn) {
                        refreshPreview()
                        if (signedIn) {
                            requestNotifications()
                            runtime.notifications.sync(runtime.session)
                        }
                    }
                    LaunchedEffect(navigator, signedIn, destination) {
                        val target = destination ?: return@LaunchedEffect
                        if (!signedIn) return@LaunchedEffect
                        navigator.currentBackStackEntryFlow.first { it.destination.acceptsMobileNotification() }
                        if (pendingDestination.compareAndSet(target, null) &&
                            (target.account == null || runtime.session.currentAccount == target.account)
                        ) {
                            navigator.navigate(target.route) { launchSingleTop = true }
                        }
                    }
                }
            }
        }
        presenter = WeakReference(controller)
        return controller
    }

    private var pendingOpen: Pair<String, String>? = null
    private var activeSender: String? = null
    private var activeGroup = 0
    var previewChanged: ((String?, String?, String?, Int) -> Unit)? = null

    private fun refreshPreview() {
        val account = runtime.session.currentAccount
        if (account != null) {
            val open = pendingOpen
            pendingOpen = null
            if (open?.first == account) reportPush(account, open.second, "opened")
        }
        val key = account?.let { runtime.previewKey(it) }
        previewChanged?.invoke(account, key, activeSender, activeGroup)
    }

    fun shouldPresent(account: String, kind: String, sender: String?, groupId: Int): Boolean =
        account == runtime.session.currentAccount && when (kind) {
            "private" -> sender != null && sender != activeSender
            "group" -> groupId > 0 && groupId != activeGroup
            else -> true
        }

    fun reportPush(account: String, delivery: String, stage: String) {
        if (stage == "opened" && runtime.session.currentAccount == null) {
            pendingOpen = account to delivery
            return
        }
        scope.launch { runtime.notifications.report(runtime.session, account, delivery, stage) }
    }

    fun updateDeviceToken(token: String, environment: String) {
        runtime.notifications.environment = environment
        runtime.notifications.deviceToken = token
        scope.launch { runtime.notifications.sync(runtime.session) }
    }

    fun receiveNotification(account: String, kind: String, sender: String?, groupId: Int) {
        IosNotificationDestination.parse(account, kind, sender, groupId)?.let { pendingDestination.value = it }
    }

    fun openGroupLink(groupId: Int, groupName: String?) {
        if (groupId > 0) {
            pendingDestination.value = IosNotificationDestination(null, AppRoute.GroupChat(groupId, groupName))
        }
    }

    fun recordCrash(eventId: String, timestamp: Double, version: String, osVersion: String, signal: Int) {
        scope.launch {
            runtime.crashes.record(eventId, timestamp, version, osVersion, signal)
            if (timestamp > defaults.doubleForKey(CRASH_RECOVERY_TIMESTAMP)) {
                defaults.setDouble(timestamp, CRASH_RECOVERY_TIMESTAMP)
                defaults.setObject(eventId, CRASH_RECOVERY_ID)
            }
            retryCrashes()
        }
    }

    fun setNetworkConnected(connected: Boolean) {
        if (networkConnected == connected) return
        networkConnected = connected
        if (connected) {
            resumeCount.value++
            retryForegroundServices()
        }
    }

    fun foregroundActivated() {
        refreshPreview()
        resumeCount.value++
        retryForegroundServices()
    }

    private fun retryForegroundServices() {
        scope.launch {
            runtime.notifications.sync(runtime.session)
            retryCrashes()
        }
    }

    fun retryInBackground(completion: (Boolean) -> Unit) {
        if (backgroundRetry?.isActive == true) {
            completion(false)
            return
        }
        backgroundRetry = scope.launch {
            var succeeded = false
            try {
                // Give messaging the full refresh window, even if crash reporting is slow.
                succeeded = withTimeoutOrNull(25_000) {
                    coroutineScope {
                        val crashes = async { retryCrashes() }
                        val retry = withTimeoutOrNull(3_000) { mediaRecovery.first { it != null } }
                        val messaging = retry?.invoke() ?: (runtime.session.currentAccount == null)
                        crashes.await() && messaging
                    }
                } ?: false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                succeeded = false
            } finally {
                completion(succeeded)
            }
        }
    }

    fun cancelBackgroundRetry() {
        backgroundRetry?.cancel()
    }

    private suspend fun retryCrashes(): Boolean = try {
        withTimeoutOrNull(20_000) { runtime.crashes.retry() } ?: false
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private companion object {
        const val CRASH_RECOVERY_ID = "mobile.crash.recovery.id"
        const val CRASH_RECOVERY_TIMESTAMP = "mobile.crash.recovery.timestamp"
    }
}

@OptIn(ExperimentalForeignApi::class)
private class IosRuntime(baseUrl: String) {
    private val dataDirectory = applicationSupportPath()
    private val database = buildMessageDatabase("$dataDirectory/messages.db")
    val attachmentStage = IosAttachmentStageStorage("$dataDirectory/attachment-outbox")
    val http = createAppHttpClient(Darwin, baseUrl)
    private val store = IosKeychainSecureKeyValueStore()
    private val appConfig = object : AppConfig {
        override val baseUrl = baseUrl
        override val versionName = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "0.0.0"
        override val versionCode = (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion") as? String)?.toIntOrNull() ?: 0
        override val isDebug = false
        override val buildType = ""
        override val authPasswordRequireSymbol = false
    }
    val startup = MobileStartup(
        appConfig,
        SplashApiServiceImpl(
            http,
            HttpAPIUtil(SPrefManager(store), CommonNetworkExceptionClassifier, FeatureLogger, UiEventBus(), appConfig = appConfig),
            platform = "ios",
        ),
    )
    fun previewKey(account: String): String? = runCatching {
        val raw = store.getString("account_key:${session.keyOwner(account)}") ?: return null
        kotlinx.serialization.json.Json.decodeFromString(
            com.dino.message.authfeature.domain.model.AccountKeyRecord.serializer(), raw
        ).privateKey
    }.getOrNull()
    val notifications = IosNotificationRegistration(http, store)
    val session = NativeShellSession(
        http, store, sessionKey = "ios_auth_session", revokeInstallation = notifications::revoke,
    )
    val crashes = IosCrashQueue(database.crashLogDao(), CrashLogApiService(http)::uploadCrashLog)
    val vault = SecureStoreAccountKeyVault(store)
    val keys = AccountKeyWorkflow(
        vault, session, ShellRegistrationApi(http),
        createPlatformMessageCrypto(), needsPassphrase = false, registrationCheckpoint = store,
    )
    val images = createHttpImageRenderer(
        http,
        loadLocalImage = ::loadIosLocalImage,
        video = { source, modifier, zoom, buffering, completed, failed ->
            IosVideoSurface(source, modifier, zoom, buffering, completed, failed)
        },
        loadVideoThumbnail = ::loadIosVideoThumbnail,
    ) { Image.makeFromEncoded(it).toComposeImageBitmap() }
    val settings = IosAppSettingsStore()
    val outbound = RoomSocketOutboundQueueStore(database.socketOutboundQueueDao(), session::upgradedLogins)
    val history = RoomConversationHistoryCache(database.conversationHistoryDao())
    fun conversationServices(account: String): com.dino.message.corefeature.presentation.navigation.MobileConversationServices {
        val login = session.featureLogin()
        val partition = checkNotNull(session.messagingAccount(account))
        return iosConversationServices(database, account, partition) {
            session.featureLogin() === login && session.messagingAccount(account) == partition
        }
    }
    val storyCodec = StoryImageCodec(
        decode = { Image.makeFromEncoded(it).toComposeImageBitmap() },
        encodeJpeg = { bitmap ->
            val image = Image.makeFromBitmap(bitmap.asSkiaBitmap())
            try {
                val data = checkNotNull(image.encodeToData(EncodedImageFormat.JPEG, 92))
                try {
                    data.bytes
                } finally {
                    data.close()
                }
            } finally {
                image.close()
            }
        },
    )

    private fun applicationSupportPath(): String {
        val directory = checkNotNull(NSFileManager.defaultManager.URLForDirectory(
            NSApplicationSupportDirectory, NSUserDomainMask, null, true, null,
        ))
        return checkNotNull(directory.path)
    }
}


@Composable
private fun rememberIosDinoBackdropMode(): DinoBackdropMode {
    val reduceTransparency = rememberIosAccessibilitySetting(
        UIAccessibilityReduceTransparencyStatusDidChangeNotification,
        ::UIAccessibilityIsReduceTransparencyEnabled,
    )
    return if (reduceTransparency) DinoBackdropMode.Opaque else DinoBackdropMode.Masked
}

@Composable
private fun rememberIosAccessibilitySetting(notification: String?, read: () -> Boolean): Boolean {
    if (notification == null) return read()
    var enabled by remember(notification) { mutableStateOf(read()) }
    DisposableEffect(notification) {
        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(notification, `object` = null, queue = NSOperationQueue.mainQueue) {
            enabled = read()
        }
        enabled = read()
        onDispose { center.removeObserver(observer) }
    }
    return enabled
}
