package com.dino.message.threadfeature.presentation.music

import com.dino.message.threadfeature.domain.model.PlaylistTrack
import com.dino.message.corefeature.data.upload.downloadIosMedia
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import kotlin.coroutines.resume

@OptIn(ExperimentalForeignApi::class)
internal class IosPlaylistTrackSaver(private val presenter: () -> UIViewController?) : PlaylistTrackSaver {
    override suspend fun save(track: PlaylistTrack): Boolean {
        val source = NSURL.URLWithString(track.trackUrl) ?: return false
        if (source.scheme !in setOf("http", "https", "file")) return false
        val host = presenter() ?: return false
        val directory = NSTemporaryDirectory() + NSUUID().UUIDString
        val manager = NSFileManager.defaultManager
        if (!manager.createDirectoryAtPath(directory, true, null, null)) return false
        val suggestedName = track.displayName?.substringBeforeLast('.') ?: track.title
        val name = suggestedName.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(120)
            .trim('.', ' ').ifBlank { "track" }
        val destination = NSURL.fileURLWithPath("$directory/$name.${playlistTrackExtension(track.mimeType)}")
        try {
            if (!downloadIosMedia(source, destination)) return false
            return suspendCancellableCoroutine { continuation ->
                val activity = UIActivityViewController(listOf(destination), null)
                activity.popoverPresentationController()?.let { popover ->
                    popover.sourceView = host.view
                    popover.sourceRect = host.view.bounds
                }
                activity.completionWithItemsHandler = { _, completed, _, _ ->
                    if (continuation.isActive) continuation.resume(completed)
                }
                host.presentViewController(activity, animated = true, completion = null)
            }
        } finally {
            manager.removeItemAtPath(directory, null)
        }
    }
}
