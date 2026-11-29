package com.dino.message.chatfeature.presentation.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.save_failed
import com.dino.message.composeapp.generated.resources.saved_to_gallery
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import com.dino.message.corefeature.presentation.platform.PlatformBackHandler
import com.dino.message.threadfeature.domain.model.PostMedia
import com.dino.message.threadfeature.presentation.component.LocalMobileVideoSurface
import com.dino.message.threadfeature.presentation.component.LocalPostGallerySaver
import com.dino.message.threadfeature.presentation.component.MobileVideoRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MediaViewerDialog(url: String, isVideo: Boolean, inlineBackHandler: PlatformBackHandler?, onDismiss: () -> Unit) {
    val saver = LocalPostGallerySaver.current
    val effects = LocalPlatformUiEffect.current
    val scope = rememberCoroutineScope()
    val success = stringResource(Res.string.saved_to_gallery)
    val failure = stringResource(Res.string.save_failed)
    ChatMediaViewerDialog(
        url = url,
        isVideo = isVideo,
        inlineBackHandler = inlineBackHandler,
        onDismiss = onDismiss,
        onSave = {
            scope.launch {
                val saved = try {
                    saver.save(PostMedia(0L, url, if (isVideo) "video/mp4" else "image/jpeg"))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
                effects.showToast(if (saved) success else failure)
            }
        },
        saveDescription = "Save to gallery",
        videoContent = { source, modifier ->
            LocalMobileVideoSurface.current(MobileVideoRequest(source, controls = true, pauseCompetingAudio = true), modifier)
        },
    )
}
