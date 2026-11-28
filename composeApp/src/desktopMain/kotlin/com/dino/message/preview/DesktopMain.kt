package com.dino.message.preview

import com.dino.message.chatfeature.presentation.component.DesktopAudioRecorder
import com.dino.message.chatfeature.data.DesktopAttachmentStageStorage
import com.dino.message.chatfeature.data.db.RoomConversationHistoryCache
import com.dino.message.corefeature.data.db.buildMessageDatabase
import com.dino.message.corefeature.data.socket.RoomSocketOutboundQueueStore
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.dino.message.corefeature.data.remote.createAppHttpClient
import com.dino.message.corefeature.presentation.platform.DesktopVideoSurface
import com.dino.message.corefeature.presentation.platform.createHttpImageRenderer
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.dino.message.threadfeature.presentation.component.StoryImageCodec
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import com.dino.message.corefeature.data.spref.DesktopEncryptedSecureKeyValueStore
import com.dino.message.corefeature.data.spref.DesktopAppSettingsStore
import com.dino.message.corefeature.data.upload.DesktopUploadMediaPicker
import com.dino.message.threadfeature.presentation.music.DesktopMediaPlaybackEngine
import com.dino.message.corefeature.presentation.navigation.AuthenticatedApp
import com.dino.message.corefeature.presentation.navigation.AccountKeyWorkflow
import com.dino.message.corefeature.presentation.navigation.ShellRegistrationApi
import com.dino.message.corefeature.data.crypto.createPlatformMessageCrypto
import io.ktor.client.engine.cio.CIO
import java.nio.file.Files
import java.nio.file.Path

fun main() {
    val baseUrl = System.getenv("APP_BASE_URL")?.takeIf { it.isNotBlank() }
        ?: "http://127.0.0.1:5000/"
    val http = createAppHttpClient(CIO, baseUrl.trimEnd('/') + "/")
    val dataDirectory = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }
        ?: Path.of(System.getProperty("user.home"), ".local", "share").toString()
    val store = DesktopEncryptedSecureKeyValueStore(Path.of(dataDirectory, "secmessage", "session"))
    val session = DesktopShellSession(http, store)
    val images = createHttpImageRenderer(http, video = { source, modifier, zoom, buffering, completed, failed ->
        DesktopVideoSurface(source, modifier, zoom, buffering, completed, failed)
    }) { Image.makeFromEncoded(it).toComposeImageBitmap() }
    val settings = DesktopAppSettingsStore()
    val picker = DesktopUploadMediaPicker()
    val keys = AccountKeyWorkflow(DesktopAccountKeyVault(store), session, ShellRegistrationApi(http), createPlatformMessageCrypto(), false)
    val messagingDirectory = Files.createDirectories(Path.of(dataDirectory, "secmessage"))
    val database = buildMessageDatabase(messagingDirectory.resolve("messages.db").toString())
    val outboundQueue = RoomSocketOutboundQueueStore(database.socketOutboundQueueDao())
    val historyCache = RoomConversationHistoryCache(database.conversationHistoryDao())
    val attachmentStage = DesktopAttachmentStageStorage(messagingDirectory.resolve("attachment-outbox"))
    try {
        application {
            Window(onCloseRequest = ::exitApplication, title = "SecMessage") {
                AuthenticatedApp(
                    session, keys, http, baseUrl, settings, picker, images,
                    currentTimeMillis = System::currentTimeMillis,
                    outboundQueue = outboundQueue,
                    historyCache = historyCache,
                    attachmentStage = attachmentStage,
                    createPlaybackEngine = { runCatching { DesktopMediaPlaybackEngine() }.getOrNull() },
                    audioRecorderFactory = { DesktopAudioRecorder() },
                    storyImageCodec = StoryImageCodec(
                        decode = { Image.makeFromEncoded(it).toComposeImageBitmap() },
                        encodeJpeg = { bitmap ->
                            Image.makeFromBitmap(bitmap.asSkiaBitmap()).use { image ->
                                checkNotNull(image.encodeToData(EncodedImageFormat.JPEG, 92)).use { it.bytes }
                            }
                        },
                    ),
                )
            }
        }
    } finally {
        database.close()
        http.close()
    }
}
