package com.dino.message.threadfeature.presentation.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.platform.SharedPlatformImage
import com.dino.message.threadfeature.domain.model.Post
import com.dino.message.threadfeature.domain.model.PostMedia

typealias ThreadPostMedia = @Composable (
    Post, Boolean, ((Long) -> Unit)?, ((PostMedia) -> Unit)?, ((PostMedia, String) -> Unit)?
) -> Unit

val LocalThreadPostMedia = staticCompositionLocalOf<ThreadPostMedia> {
    { post, _, openQuoted, _, _ -> DefaultThreadPostMedia(post, openQuoted) }
}

@Composable
private fun DefaultThreadPostMedia(post: Post, openQuoted: ((Long) -> Unit)?) {
    val uriHandler = LocalUriHandler.current
    post.media.forEach { media ->
        if (media.mime_type.startsWith("image/")) {
            SharedPlatformImage(
                source = media.url,
                contentDescription = media.display_name,
                modifier = Modifier.fillMaxWidth().height(200.dp),
            )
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
