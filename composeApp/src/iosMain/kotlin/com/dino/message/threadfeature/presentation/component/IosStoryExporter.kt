package com.dino.message.threadfeature.presentation.component

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import com.dino.message.corefeature.data.upload.IosFileSource
import com.dino.message.corefeature.domain.upload.MediaFileHandle
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.UploadInputProvider
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.AVFoundation.AVAssetExportPresetHighestQuality
import platform.AVFoundation.AVAssetExportSession
import platform.AVFoundation.AVAssetExportSessionStatusCompleted
import platform.AVFoundation.AVFileTypeMPEG4
import platform.AVFoundation.AVMutableVideoComposition
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.videoCompositionWithAsset
import platform.AVFoundation.setVideoComposition
import platform.CoreGraphics.CGAffineTransformMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreImage.CIColor
import platform.CoreImage.CIImage
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.UIKit.UIGraphicsBeginImageContextWithOptions
import platform.UIKit.UIGraphicsEndImageContext
import platform.UIKit.UIGraphicsGetImageFromCurrentImageContext
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import kotlin.coroutines.resume

private const val STORY_WIDTH = 1080.0
private const val STORY_HEIGHT = 1920.0

@OptIn(ExperimentalForeignApi::class)
internal object IosStoryExporter : StoryExporter {
    override suspend fun export(request: StoryExportRequest): CreatePostMedia? {
        val isVideo = request.source.mimeType.startsWith("video/", ignoreCase = true)
        val viewport = request.viewportSize
        if (viewport.width <= 0 || viewport.height <= 0) return null
        val snapshot = request.capture(isVideo)
        val suffix = if (isVideo) "mp4" else "jpg"
        val name = "story_editor_${NSUUID().UUIDString}.$suffix"
        val path = NSTemporaryDirectory() + name
        val target = NSURL.fileURLWithPath(path)
        val files = NSFileManager.defaultManager
        var committed = false
        try {
            val saved = if (isVideo) {
                exportVideo(request, snapshot, target)
            } else {
                withContext(Dispatchers.Default) {
                    val image = UIImage.imageWithData(snapshot.toPngData()) ?: return@withContext false
                    UIGraphicsBeginImageContextWithOptions(CGSizeMake(STORY_WIDTH, STORY_HEIGHT), true, 1.0)
                    val data = try {
                        image.drawInRect(CGRectMake(0.0, 0.0, STORY_WIDTH, STORY_HEIGHT))
                        UIGraphicsGetImageFromCurrentImageContext()?.let { UIImageJPEGRepresentation(it, 0.92) }
                    } finally {
                        UIGraphicsEndImageContext()
                    }
                    data != null && files.createFileAtPath(path, data, null)
                }
            }
            if (!saved) return null
            val size = (files.attributesOfItemAtPath(path, null)?.get(NSFileSize) as? Number)?.toLong()
            if (size == null || size <= 0L) return null
            val media = CreatePostMedia(
                ReadableMediaFile(
                    MediaFileHandle(target.absoluteString.orEmpty(), name, if (isVideo) "video/mp4" else "image/jpeg", size),
                    UploadInputProvider { IosFileSource(target).buffered() },
                    metadata = if (isVideo) request.source.file.metadata else null,
                    release = { files.removeItemAtPath(path, null) },
                ),
            )
            committed = true
            return media
        } finally {
            if (!committed) files.removeItemAtPath(path, null)
        }
    }

    private suspend fun exportVideo(request: StoryExportRequest, snapshot: ImageBitmap, target: NSURL): Boolean =
        coroutineScope {
            val source = NSURL.URLWithString(request.source.file.handle.id) ?: return@coroutineScope false
            val asset = AVURLAsset(source, null)
            val extent = CGRectMake(0.0, 0.0, STORY_WIDTH, STORY_HEIGHT)
            val overlay = withContext(Dispatchers.Default) {
                CIImage.imageWithData(snapshot.toPngData())?.imageByApplyingTransform(
                    CGAffineTransformMake(STORY_WIDTH / snapshot.width, 0.0, 0.0, STORY_HEIGHT / snapshot.height, 0.0, 0.0),
                )
            } ?: return@coroutineScope false
            val matte = CIImage.imageWithColor(CIColor.colorWithRed(0.0, 0.0, 0.0))
                .imageByCroppingToRect(extent)
            val composition = AVMutableVideoComposition.videoCompositionWithAsset(asset, applyingCIFiltersWithHandler = handler@{ frame ->
                val requestFrame = frame ?: return@handler
                val input = requestFrame.sourceImage as CIImage
                val (width, height) = input.extent.useContents { size.width to size.height }
                val (x, y) = input.extent.useContents { origin.x to origin.y }
                val scale = maxOf(STORY_WIDTH / width, STORY_HEIGHT / height) * request.zoom
                val shiftX = (STORY_WIDTH - width * scale) / 2 + request.pan.x * STORY_WIDTH / request.viewportSize.width
                val shiftY = (STORY_HEIGHT - height * scale) / 2 - request.pan.y * STORY_HEIGHT / request.viewportSize.height
                val cropped = input.imageByApplyingTransform(
                    CGAffineTransformMake(scale, 0.0, 0.0, scale, shiftX - x * scale, shiftY - y * scale),
                ).imageByCroppingToRect(extent)
                val output = overlay.imageByCompositingOverImage(cropped.imageByCompositingOverImage(matte))
                requestFrame.finishWithImage(output as objcnames.classes.CIImage, null)
            })
            composition.setRenderSize(CGSizeMake(STORY_WIDTH, STORY_HEIGHT))
            val session = AVAssetExportSession(asset, AVAssetExportPresetHighestQuality)
            session.setVideoComposition(composition)
            session.outputURL = target
            session.outputFileType = AVFileTypeMPEG4
            session.shouldOptimizeForNetworkUse = true
            val progress = launch {
                while (isActive) {
                    request.onProgress((session.progress * 100).toInt().coerceIn(0, 100))
                    delay(125)
                }
            }
            try {
                suspendCancellableCoroutine { continuation ->
                    continuation.invokeOnCancellation { session.cancelExport() }
                    session.exportAsynchronouslyWithCompletionHandler {
                        if (continuation.isActive) continuation.resume(session.status == AVAssetExportSessionStatusCompleted)
                    }
                }
            } finally {
                progress.cancel()
            }
        }

    private fun ImageBitmap.toPngData(): NSData {
        val image = Image.makeFromBitmap(asSkiaBitmap())
        try {
            val encoded = checkNotNull(image.encodeToData(EncodedImageFormat.PNG))
            try {
                val bytes = encoded.bytes
                return bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
            } finally {
                encoded.close()
            }
        } finally {
            image.close()
        }
    }
}
