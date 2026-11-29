package com.dino.message.threadfeature.presentation.component

import com.dino.message.corefeature.data.upload.downloadIosMedia
import com.dino.message.threadfeature.domain.model.PostMedia
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Photos.PHAssetChangeRequest
import platform.Photos.PHPhotoLibrary
import kotlin.coroutines.resume

@OptIn(ExperimentalForeignApi::class)
internal object IosPostGallerySaver : PostGallerySaver {
    override suspend fun save(media: PostMedia): Boolean {
        val source = NSURL.URLWithString(media.url) ?: return false
        if (source.scheme !in setOf("http", "https", "file")) return false
        val isVideo = media.mime_type.startsWith("video/", ignoreCase = true)
        val extension = source.pathExtension?.takeIf { it.isNotEmpty() && it.length <= 8 && it.all(Char::isLetterOrDigit) }
            ?: if (isVideo) "mp4" else "jpg"
        val path = NSTemporaryDirectory() + NSUUID().UUIDString + ".$extension"
        val destination = NSURL.fileURLWithPath(path)
        var handedOff = false
        try {
            if (!downloadIosMedia(source, destination)) return false
            return suspendCancellableCoroutine { continuation ->
                handedOff = true
                PHPhotoLibrary.sharedPhotoLibrary().performChanges(
                    changeBlock = {
                        if (isVideo) {
                            PHAssetChangeRequest.creationRequestForAssetFromVideoAtFileURL(destination)
                        } else {
                            PHAssetChangeRequest.creationRequestForAssetFromImageAtFileURL(destination)
                        }
                    },
                    completionHandler = { success, _ ->
                        NSFileManager.defaultManager.removeItemAtPath(path, null)
                        if (continuation.isActive) continuation.resume(success)
                    },
                )
            }
        } finally {
            if (!handedOff) NSFileManager.defaultManager.removeItemAtPath(path, null)
        }
    }
}
