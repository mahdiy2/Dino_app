package com.dino.message.threadfeature.presentation.component

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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

typealias ThreadPostMedia = @Composable (
    Post, Boolean, ((Long) -> Unit)?, ((PostMedia) -> Unit)?, ((PostMedia, String) -> Unit)?
) -> Unit

val LocalThreadPostMedia = staticCompositionLocalOf<ThreadPostMedia> {
    { post, _, openQuoted, addTrack, _ -> DefaultThreadPostMedia(post, openQuoted, addTrack) }
}

@Composable
private fun DefaultThreadPostMedia(
    post: Post,
    openQuoted: ((Long) -> Unit)?,
    addTrack: ((PostMedia) -> Unit)?,
) {
    val uriHandler = LocalUriHandler.current
    val player = LocalMediaPlaybackController.current
    val state = player?.playbackState?.collectAsState()?.value
    post.media.forEach { media ->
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
    post.quotedPostId?.let { id ->
        if (openQuoted != null) {
            TextButton(onClick = { openQuoted(id) }) { Text("Open quoted post") }
        }
    }
}
