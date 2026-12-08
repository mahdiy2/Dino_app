package com.dino.message.threadfeature.presentation.component

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.platform.LocalPlatformMediaRenderer
import com.dino.message.corefeature.presentation.platform.SharedPlatformImage
import com.dino.message.threadfeature.domain.model.Post
import com.dino.message.threadfeature.domain.model.PostMedia
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController
import com.dino.message.corefeature.presentation.ui.theme.DPMedium
import com.dino.message.threadfeature.presentation.util.artistTextOrUnknown
import com.dino.message.threadfeature.presentation.util.resolveMusicMetadata

typealias ThreadPostMedia = @Composable (
    Post, Boolean, ((Long) -> Unit)?, ((PostMedia) -> Unit)?, ((PostMedia, String) -> Unit)?
) -> Unit

val LocalThreadPostMedia = staticCompositionLocalOf<ThreadPostMedia> {
    { post, _, openQuoted, addTrack, _ -> DefaultThreadPostMedia(post, openQuoted, addTrack) }
}

val MobileThreadPostMedia: ThreadPostMedia = { post, canDownloadMedia, openQuoted, addTrack, showTrackAdders ->
    val compactCard = LocalPostCardMenu.current != null
    val separation = if (compactCard) Modifier else Modifier.padding(top = DPMedium)
    val music = post.media.firstOrNull { it.mime_type.startsWith("audio/", ignoreCase = true) }
    if (music != null) {
        val metadata = resolveMusicMetadata(music.display_name, music.title, music.artist)
        MusicTrackPlayerCard(
            trackUrl = music.url,
            trackTitle = metadata.title,
            trackSubtitle = artistTextOrUnknown(metadata.artist),
            modifier = separation,
            playlistAdders = music.playlistAdders,
            onPlaylistAddersClick = showTrackAdders?.let { open -> { open(music, metadata.title) } },
            onAddToPlaylistClick = addTrack?.let { add -> { add(music) } },
        )
    }
    val visualMedia = post.media.filterNot { it.mime_type.startsWith("audio/", ignoreCase = true) }
    if (visualMedia.isNotEmpty()) {
        Carousel(separation.fillMaxWidth(), visualMedia, canDownloadMedia, compact = compactCard)
    }
    if (post.quotedPostId != null || post.quotedPost != null) {
        QuotedPostPreviewCard(
            post.quotedPostId,
            post.quotedPost,
            separation,
            openQuoted,
            mobileDesign = compactCard,
        )
    }
}

@Composable
private fun DefaultThreadPostMedia(
    post: Post,
    openQuoted: ((Long) -> Unit)?,
    addTrack: ((PostMedia) -> Unit)?,
) {
    DefaultThreadMediaItems(post.media, addTrack)
    post.quotedPostId?.let { id ->
        if (openQuoted != null) {
            TextButton(onClick = { openQuoted(id) }) { Text("Open quoted post") }
        }
    }
}

@Composable
private fun DefaultThreadMediaItems(mediaItems: List<PostMedia>, addTrack: ((PostMedia) -> Unit)?) {
    val uriHandler = LocalUriHandler.current
    val player = LocalMediaPlaybackController.current
    val state = player?.playbackState?.collectAsState()?.value
    mediaItems.forEach { media ->
        if (media.mime_type.startsWith("image/")) {
            SharedPlatformImage(
                source = media.url,
                contentDescription = media.display_name,
                modifier = Modifier.fillMaxWidth().height(200.dp),
            )
        } else if (media.mime_type.startsWith("audio/") && player != null) {
            val title = media.title ?: media.display_name ?: "Audio"
            val playing = state?.currentTrackUrl == media.url && state.isPlaying
            Row {
                TextButton(onClick = { player.toggleTrack(media.url, title, media.artist) }) {
                    Text(if (playing) "Pause $title" else "Play $title")
                }
                if (addTrack != null) TextButton(onClick = { addTrack(media) }) { Text("Save to playlist") }
            }
        } else if (media.mime_type.startsWith("video/")) {
            var expanded by remember(media.url) { mutableStateOf(false) }
            var failed by remember(media.url) { mutableStateOf(false) }
            TextButton(onClick = {
                expanded = !expanded
                failed = false
                if (expanded) player?.pauseForCompetingAudio()
            }) { Text(if (expanded) "Close video" else "Open video") }
            if (expanded) {
                LocalPlatformMediaRenderer.current.video(
                    media.url, Modifier.fillMaxWidth().height(200.dp), false, {}, {}, { failed = true },
                )
                if (failed) Text("This video could not be played.")
            }
        } else if (media.url.startsWith("https://") || media.url.startsWith("http://")) {
            TextButton(onClick = { uriHandler.openUri(media.url) }) {
                Text(media.display_name ?: "Open attachment")
            }
        }
    }
}
