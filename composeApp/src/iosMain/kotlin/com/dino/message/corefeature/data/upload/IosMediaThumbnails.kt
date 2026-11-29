package com.dino.message.corefeature.data.upload

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.AVFoundation.AVAssetImageGenerator
import platform.AVFoundation.AVURLAsset
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.posix.memcpy

internal suspend fun loadIosLocalImage(source: String): ByteArray? {
    val url = NSURL.URLWithString(source)?.takeIf { it.isFileURL() } ?: return null
    val path = url.path ?: return null
    return withContext(Dispatchers.Default) { NSFileManager.defaultManager.contentsAtPath(path)?.copyBytes() }
}

internal suspend fun loadIosVideoThumbnail(source: String, frameMillis: Long, maxSize: Int?): ByteArray? {
    val url = NSURL.URLWithString(source) ?: return null
    return withContext(Dispatchers.Default) { iosVideoThumbnail(AVURLAsset(url, null), frameMillis, maxSize ?: 320) }
}

@OptIn(ExperimentalForeignApi::class)
internal fun iosVideoThumbnail(asset: AVURLAsset, frameMillis: Long = 0L, maxSize: Int = 320): ByteArray? {
    val generator = AVAssetImageGenerator(asset).apply {
        appliesPreferredTrackTransform = true
        maximumSize = CGSizeMake(maxSize.toDouble(), maxSize.toDouble())
    }
    val image = generator.copyCGImageAtTime(CMTimeMake(frameMillis, 1000), null, null) ?: return null
    return try {
        UIImageJPEGRepresentation(UIImage.imageWithCGImage(image), 0.85)?.copyBytes()
    } finally {
        CGImageRelease(image)
    }
}

@OptIn(ExperimentalForeignApi::class)
internal fun NSData.copyBytes(): ByteArray = ByteArray(length.toInt()).also { result ->
    if (result.isNotEmpty()) result.usePinned { memcpy(it.addressOf(0), bytes, length) }
}
