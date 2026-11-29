package com.dino.message.threadfeature.presentation.music

import com.dino.message.chatfeature.presentation.component.IosAudioRecorder
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import com.dino.message.corefeature.data.upload.IosFileSource
import com.dino.message.corefeature.domain.upload.MediaFileHandle
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.UploadInputProvider
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import com.dino.message.threadfeature.presentation.component.IosStoryExporter
import com.dino.message.threadfeature.presentation.component.StoryExportRequest
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.cinterop.useContents
import kotlinx.io.buffered
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.naturalSize
import platform.AVFoundation.tracksWithMediaType
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreFoundation.CFRunLoopRunInMode
import platform.CoreFoundation.kCFRunLoopDefaultMode
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.Foundation.writeToURL
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosMediaRuntimeSmokeTest {
    @Test
    fun avFoundationExportsPortraitStory() {
        val path = NSProcessInfo.processInfo.environment["DINO_STORY_VIDEO"] as? String ?: return
        runWithMainRunLoop {
            val url = NSURL.fileURLWithPath(path)
            val media = CreatePostMedia(
                ReadableMediaFile(
                    MediaFileHandle(url.absoluteString.orEmpty(), "fixture.mp4", "video/mp4"),
                    UploadInputProvider { IosFileSource(url).buffered() },
                ),
            )
            val result = assertNotNull(
                IosStoryExporter.export(
                    StoryExportRequest(
                        media, IntSize(270, 480), 1.2f, Offset(15f, -10f),
                        emptyList(), emptyList(), emptyList(), onProgress = {},
                        capture = { ImageBitmap(270, 480) },
                    ),
                ),
            )
            try {
                val output = AVURLAsset(assertNotNull(NSURL.URLWithString(result.file.handle.id)), null)
                val original = AVURLAsset(url, null)
                val video = output.tracksWithMediaType(AVMediaTypeVideo).single() as platform.AVFoundation.AVAssetTrack
                assertEquals(1080.0 to 1920.0, video.naturalSize.useContents { width to height })
                assertEquals(original.tracksWithMediaType(AVMediaTypeAudio).size, output.tracksWithMediaType(AVMediaTypeAudio).size)
                assertTrue(CMTimeGetSeconds(output.duration) > 0.0)
            } finally {
                result.file.release()
            }
        }
    }

    @Test
    fun avPlayerPlaysLocalPcmMedia() {
        if (!enabled("DINO_MEDIA_SMOKE")) return
        runWithMainRunLoop {
            val fixture = NSURL.fileURLWithPath("${NSTemporaryDirectory()}/dino-${NSUUID().UUIDString}.wav")
            val data = waveFixture().usePinned { bytes ->
                NSData.create(bytes = bytes.addressOf(0), length = 16_044uL)
            }
            check(data.writeToURL(fixture, atomically = true))
            val events = Channel<PlaybackEngineEvent>(Channel.UNLIMITED)
            val player = IosMediaPlaybackEngine(this)
            try {
                player.load(checkNotNull(fixture.absoluteString)) { events.trySend(it) }
                player.play()
                withTimeout(15_000) {
                    var sawDuration = false
                    while (true) {
                        when (val event = events.receive()) {
                            is PlaybackEngineEvent.Progress -> sawDuration = sawDuration || event.durationMs in 450..550
                            is PlaybackEngineEvent.Failure -> error(event.message)
                            PlaybackEngineEvent.Ended -> {
                                assertTrue(sawDuration)
                                return@withTimeout
                            }
                            else -> Unit
                        }
                    }
                }
            } finally {
                player.close()
                NSFileManager.defaultManager.removeItemAtURL(fixture, null)
            }
        }
    }

    @Test
    fun avAudioRecorderProducesReadableMedia() {
        if (!enabled("DINO_MEDIA_MIC_SMOKE")) return
        runWithMainRunLoop {
            val recorder = IosAudioRecorder()
            try {
                assertTrue(recorder.startRecording())
                delay(1_000)
                val recording = assertNotNull(recorder.stopRecording())
                try {
                    assertTrue(recording.durationMs >= 500)
                    recording.file.openInput.open().use { assertTrue(!it.exhausted()) }
                } finally {
                    recording.file.release()
                }
            } finally {
                recorder.release()
            }
        }
    }

    private fun runWithMainRunLoop(test: suspend CoroutineScope.() -> Unit) {
        // The standalone Native test runner owns the main thread that AVFoundation callbacks need.
        val result = CoroutineScope(Dispatchers.Main).async(block = test)
        val start = TimeSource.Monotonic.markNow()
        while (!result.isCompleted && start.elapsedNow() < 20.seconds) {
            CFRunLoopRunInMode(kCFRunLoopDefaultMode, 0.01, false)
        }
        if (!result.isCompleted) {
            result.cancel()
            error("The iOS media smoke test timed out")
        }
        runBlocking { result.await() }
    }

    private fun enabled(key: String) = NSProcessInfo.processInfo.environment[key] == "1"

    private fun waveFixture(): ByteArray {
        val bytes = ByteArray(16_044)
        fun word(offset: Int, value: Int, size: Int = 4) {
            repeat(size) { index -> bytes[offset + index] = (value shr (index * 8)).toByte() }
        }
        fun tag(offset: Int, value: String) {
            value.encodeToByteArray().copyInto(bytes, offset)
        }
        tag(0, "RIFF")
        word(4, 16_036)
        tag(8, "WAVEfmt ")
        word(16, 16)
        word(20, 1, 2)
        word(22, 1, 2)
        word(24, 16_000)
        word(28, 32_000)
        word(32, 2, 2)
        word(34, 16, 2)
        tag(36, "data")
        word(40, 16_000)
        return bytes
    }
}
