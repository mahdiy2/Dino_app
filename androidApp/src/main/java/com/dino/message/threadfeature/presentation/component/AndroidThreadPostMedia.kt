package com.dino.message.threadfeature.presentation.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import com.dino.message.corefeature.presentation.ui.theme.DPMedium
import com.dino.message.threadfeature.presentation.util.artistTextOrUnknown
import com.dino.message.threadfeature.presentation.util.resolveMusicMetadata

val AndroidThreadPostMedia: ThreadPostMedia = { post, canDownloadMedia, onQuotedPostClick,
    onAddTrackToPlaylistClick, onShowTrackPlaylistAddersClick ->
    val musicMedia = post.media.firstOrNull { it.mime_type.startsWith("audio/", ignoreCase = true) }
    if (musicMedia != null) {
        val resolvedMusicMetadata = resolveMusicMetadata(
            displayName = musicMedia.display_name,
            title = musicMedia.title,
            artist = musicMedia.artist
        )
        MusicTrackPlayerCard(
            modifier = Modifier.padding(top = DPMedium),
            trackUrl = musicMedia.url,
            trackTitle = resolvedMusicMetadata.title,
            trackSubtitle = artistTextOrUnknown(resolvedMusicMetadata.artist),
            playlistAdders = musicMedia.playlistAdders,
            onPlaylistAddersClick = if (onShowTrackPlaylistAddersClick != null) {
                {
                    onShowTrackPlaylistAddersClick(
                        musicMedia,
                        resolvedMusicMetadata.title
                    )
                }
            } else {
                null
            },
            onAddToPlaylistClick = if (onAddTrackToPlaylistClick != null) {
                { onAddTrackToPlaylistClick(musicMedia) }
            } else {
                null
            }
        )
    }

    val visualMedia = post.media.filterNot { it.mime_type.startsWith("audio/", ignoreCase = true) }
    if (visualMedia.isNotEmpty()) {
        Carousel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = DPMedium),
            items = visualMedia,
            canDownloadMedia = canDownloadMedia
        )
    }

    if (post.quotedPostId != null || post.quotedPost != null) {
        QuotedPostPreviewCard(
            modifier = Modifier.padding(top = DPMedium),
            quotedPostId = post.quotedPostId,
            quotedPost = post.quotedPost,
            onClick = onQuotedPostClick
        )
    }
}
