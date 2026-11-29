package com.dino.message.corefeature.data.upload

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSFileManager
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.downloadTaskWithURL
import kotlin.coroutines.resume

@OptIn(ExperimentalForeignApi::class)
internal suspend fun downloadIosMedia(source: NSURL, destination: NSURL): Boolean {
    val files = NSFileManager.defaultManager
    if (source.isFileURL()) return files.copyItemAtURL(source, destination, null)
    return suspendCancellableCoroutine { continuation ->
        val task = NSURLSession.sharedSession.downloadTaskWithURL(source) { location, response, error ->
            val status = (response as? NSHTTPURLResponse)?.statusCode
            if (continuation.isActive) {
                val saved = error == null && location != null && status != null && status in 200L..299L &&
                    files.moveItemAtURL(location, destination, null)
                continuation.resume(saved)
            }
        }
        continuation.invokeOnCancellation { task.cancel() }
        task.resume()
    }
}
