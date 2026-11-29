package com.dino.message.threadfeature.presentation.component

import androidx.compose.runtime.staticCompositionLocalOf
import com.dino.message.threadfeature.domain.model.PostMedia

fun interface PostGallerySaver {
    suspend fun save(media: PostMedia): Boolean
}

val LocalPostGallerySaver = staticCompositionLocalOf<PostGallerySaver> {
    error("Mobile post media requires a gallery saver")
}
