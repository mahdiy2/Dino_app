package com.dino.message.corefeature.presentation.platform

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale

enum class PlatformImageLoadState {
    Loading,
    Success,
    Error,
}

data class PlatformImageOptions(
    val memoryCacheKey: String? = null,
    val placeholderMemoryCacheKey: String? = null,
    val enableMemoryCache: Boolean = false,
    val enableDiskCache: Boolean = false,
    val videoFrameMillis: Long? = null,
    val crossfade: Boolean = false,
    val sizePx: Int? = null,
)

class PlatformMediaRenderer(
    val image: @Composable (
        source: String,
        contentDescription: String?,
        modifier: Modifier,
        contentScale: ContentScale,
        options: PlatformImageOptions,
        onState: (PlatformImageLoadState) -> Unit,
    ) -> Unit,
    val preloadImage: @Composable (source: String) -> Unit,
    val video: @Composable (
        source: String,
        modifier: Modifier,
        zoom: Boolean,
        onBufferingChanged: (Boolean) -> Unit,
        onCompleted: () -> Unit,
        onPlaybackError: () -> Unit,
    ) -> Unit,
)

private val NoOpPlatformMediaRenderer = PlatformMediaRenderer(
    image = { _, _, _, _, _, onState ->
        onState(PlatformImageLoadState.Error)
    },
    preloadImage = {},
    video = { _, _, _, _, _, onPlaybackError ->
        onPlaybackError()
    },
)

val LocalPlatformMediaRenderer = staticCompositionLocalOf<PlatformMediaRenderer> {
    NoOpPlatformMediaRenderer
}

@Composable
fun SharedPlatformImage(
    source: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    options: PlatformImageOptions = PlatformImageOptions(),
    errorPlaceholder: (@Composable () -> Unit)? = null,
    placeholder: @Composable () -> Unit = {},
) {
    val renderer = LocalPlatformMediaRenderer.current
    var state by remember(source) { mutableStateOf(PlatformImageLoadState.Loading) }
    Box(modifier) {
        renderer.image(source, contentDescription, Modifier.fillMaxSize(), contentScale, options) {
            state = it
        }
        when (state) {
            PlatformImageLoadState.Loading -> placeholder()
            PlatformImageLoadState.Error -> (errorPlaceholder ?: placeholder)()
            PlatformImageLoadState.Success -> Unit
        }
    }
}
