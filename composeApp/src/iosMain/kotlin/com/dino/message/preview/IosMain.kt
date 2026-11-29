package com.dino.message.preview

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.ComposeUIViewController
import androidx.navigation.NavDestination.Companion.hasRoute
import com.dino.message.chatfeature.data.IosAttachmentStageStorage
import com.dino.message.chatfeature.data.db.RoomConversationHistoryCache
import com.dino.message.chatfeature.presentation.component.IosAudioRecorder
import com.dino.message.corefeature.data.crypto.createPlatformMessageCrypto
import com.dino.message.corefeature.data.db.buildMessageDatabase
import com.dino.message.corefeature.data.remote.createAppHttpClient
import com.dino.message.corefeature.data.socket.RoomSocketOutboundQueueStore
import com.dino.message.corefeature.data.spref.IosAppSettingsStore
import com.dino.message.corefeature.data.spref.IosKeychainSecureKeyValueStore
import com.dino.message.corefeature.data.upload.IosUploadMediaPicker
import com.dino.message.corefeature.presentation.navigation.AccountKeyWorkflow
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.navigation.AuthenticatedApp
import com.dino.message.corefeature.presentation.navigation.ShellRegistrationApi
import com.dino.message.corefeature.presentation.platform.IosVideoSurface
import com.dino.message.crashfeature.data.remote.CrashLogApiService
import com.dino.message.corefeature.presentation.platform.createHttpImageRenderer
import com.dino.message.threadfeature.presentation.component.StoryImageCodec
import com.dino.message.threadfeature.presentation.music.IosMediaPlaybackEngine
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIViewController
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference

@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
class IosLauncher(backendUrl: String) {
    private val baseUrl = backendUrl.trimEnd('/') + "/"
    private val runtime = IosRuntime(baseUrl)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val pendingDestination = MutableStateFlow<IosNotificationDestination?>(null)
    private var backgroundRetry: Job? = null

    fun viewController(requestNotifications: () -> Unit): UIViewController {
        var presenter: WeakReference<UIViewController>? = null
        val controller = ComposeUIViewController {
            val picker = remember { IosUploadMediaPicker { presenter?.get() } }
            val playbackScope = rememberCoroutineScope()
            val destination by pendingDestination.collectAsState()

            AuthenticatedApp(
                runtime.session, runtime.keys, runtime.http, baseUrl, runtime.settings, picker, runtime.images,
                canPickProfileVideo = true,
                currentTimeMillis = { (NSDate().timeIntervalSince1970 * 1000).toLong() },
                outboundQueue = runtime.outbound,
                historyCache = runtime.history,
                attachmentStage = runtime.attachmentStage,
                createPlaybackEngine = { IosMediaPlaybackEngine(playbackScope) },
                audioRecorderFactory = { IosAudioRecorder() },
                storyImageCodec = runtime.storyCodec,
            ) { navigator, signedIn ->
                LaunchedEffect(signedIn) {
                    if (signedIn) {
                        requestNotifications()
                        runtime.notifications.sync(runtime.session)
                    }
                }
                LaunchedEffect(navigator, signedIn, destination) {
                    val target = destination ?: return@LaunchedEffect
                    if (!signedIn) return@LaunchedEffect
                    navigator.currentBackStackEntryFlow.first { entry ->
                        !entry.destination.hasRoute<AppRoute.Splash>() &&
                            !entry.destination.hasRoute<AppRoute.Login>() &&
                            !entry.destination.hasRoute<AppRoute.Register>()
                    }
                    if (pendingDestination.compareAndSet(target, null) && runtime.session.currentAccount == target.account) {
                        navigator.navigate(target.route) { launchSingleTop = true }
                    }
                }
            }
        }
        presenter = WeakReference(controller)
        return controller
    }

    fun updateDeviceToken(token: String) {
        runtime.notifications.deviceToken = token
        scope.launch { runtime.notifications.sync(runtime.session) }
    }

    fun receiveNotification(account: String, kind: String, sender: String?, groupId: Int) {
        IosNotificationDestination.parse(account, kind, sender, groupId)?.let { pendingDestination.value = it }
    }

    fun recordCrash(eventId: String, timestamp: Double, version: String, osVersion: String, signal: Int) {
        scope.launch {
            runtime.crashes.record(eventId, timestamp, version, osVersion, signal)
            retryCrashes()
        }
    }

    fun foregroundActivated() {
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
                succeeded = retryCrashes()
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
}

@OptIn(ExperimentalForeignApi::class)
private class IosRuntime(baseUrl: String) {
    private val dataDirectory = applicationSupportPath()
    private val database = buildMessageDatabase("$dataDirectory/messages.db")
    val attachmentStage = IosAttachmentStageStorage("$dataDirectory/attachment-outbox")
    val http = createAppHttpClient(Darwin, baseUrl)
    private val store = IosKeychainSecureKeyValueStore()
    val notifications = IosNotificationRegistration(http, store)
    val session = NativeShellSession(
        http, store, sessionKey = "ios_auth_session", revokeInstallation = notifications::revoke,
    )
    val crashes = IosCrashQueue(database.crashLogDao(), CrashLogApiService(http)::uploadCrashLog)
    val keys = AccountKeyWorkflow(
        SecureStoreAccountKeyVault(store), session, ShellRegistrationApi(http),
        createPlatformMessageCrypto(), needsPassphrase = false,
    )
    val images = createHttpImageRenderer(http, video = { source, modifier, zoom, buffering, completed, failed ->
        IosVideoSurface(source, modifier, zoom, buffering, completed, failed)
    }) { Image.makeFromEncoded(it).toComposeImageBitmap() }
    val settings = IosAppSettingsStore()
    val outbound = RoomSocketOutboundQueueStore(database.socketOutboundQueueDao())
    val history = RoomConversationHistoryCache(database.conversationHistoryDao())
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
