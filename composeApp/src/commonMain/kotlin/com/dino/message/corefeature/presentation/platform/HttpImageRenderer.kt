package com.dino.message.corefeature.presentation.platform

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException

internal fun createHttpImageRenderer(
    http: HttpClient,
    loadLocalImage: suspend (String) -> ByteArray? = { null },
    video: @Composable (String, Modifier, Boolean, (Boolean) -> Unit, () -> Unit, () -> Unit) -> Unit =
        { _, _, _, _, _, onPlaybackError -> LaunchedEffect(Unit) { onPlaybackError() } },
    loadVideoThumbnail: (suspend (String, Long, Int?) -> ByteArray?)? = null,
    decode: (ByteArray) -> ImageBitmap,
): PlatformMediaRenderer = PlatformMediaRenderer(
    image = { source, contentDescription, modifier, contentScale, options, onState ->
        var bitmap by remember(source, options) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(source, options) {
            onState(PlatformImageLoadState.Loading)
            try {
                val frameTime = options.videoFrameMillis
                val bytes = if (frameTime != null && loadVideoThumbnail != null) {
                    checkNotNull(loadVideoThumbnail(source, frameTime, options.sizePx))
                } else {
                    loadLocalImage(source) ?: http.get(source).let { response ->
                        check(response.status.isSuccess())
                        response.body<ByteArray>()
                    }
                }
                bitmap = decode(bytes)
                onState(PlatformImageLoadState.Success)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onState(PlatformImageLoadState.Error)
            }
        }
        bitmap?.let { Image(it, contentDescription, modifier, contentScale = contentScale) }
    },
    preloadImage = {},
    video = video,
)
