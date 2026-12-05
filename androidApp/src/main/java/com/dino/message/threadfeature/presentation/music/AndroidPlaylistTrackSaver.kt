package com.dino.message.threadfeature.presentation.music

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.dino.message.corefeature.presentation.platform.saveAndroidMedia
import com.dino.message.threadfeature.domain.model.PlaylistTrack

internal class AndroidPlaylistTrackSaver(
    private val context: Context,
    private val saveDocument: suspend (String, String) -> Uri?,
) : PlaylistTrackSaver {
    override suspend fun save(track: PlaylistTrack): Boolean {
        val now = System.currentTimeMillis()
        val name = track.displayName?.substringBeforeLast('.')?.ifBlank { null }
            ?: track.title.ifBlank { "track_$now" }
        val extension = playlistTrackExtension(track.mimeType)
        val destination = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        return saveAndroidMedia(
            context, track.trackUrl, destination, "${name}_$now.$extension",
            track.mimeType.ifBlank { "audio/mpeg" }, Environment.DIRECTORY_MUSIC, saveDocument,
        )
    }
}
