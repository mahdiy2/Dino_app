package com.dino.message.threadfeature.presentation.music

import androidx.compose.runtime.staticCompositionLocalOf
import com.dino.message.threadfeature.domain.model.PlaylistTrack

fun interface PlaylistTrackSaver {
    suspend fun save(track: PlaylistTrack): Boolean
}

val LocalPlaylistTrackSaver = staticCompositionLocalOf<PlaylistTrackSaver> {
    error("Mobile playlist requires a track saver")
}

fun playlistTrackExtension(mimeType: String): String = when {
    "mp4" in mimeType.lowercase() -> "m4a"
    "aac" in mimeType.lowercase() -> "aac"
    "ogg" in mimeType.lowercase() -> "ogg"
    "wav" in mimeType.lowercase() -> "wav"
    "flac" in mimeType.lowercase() -> "flac"
    else -> "mp3"
}
