package com.dino.message.threadfeature.presentation.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import com.dino.message.threadfeature.domain.model.CreatePostMedia

class StoryExportRequest(
    val source: CreatePostMedia,
    val viewportSize: IntSize,
    val zoom: Float,
    val pan: Offset,
    val drawStrokes: List<DrawStroke>,
    val textOverlays: List<TextOverlay>,
    val mentionOverlays: List<MentionOverlay>,
    val onProgress: (Int) -> Unit,
    val capture: suspend (overlayOnly: Boolean) -> ImageBitmap,
)

fun interface StoryExporter {
    suspend fun export(request: StoryExportRequest): CreatePostMedia?
}

val LocalStoryExporter = staticCompositionLocalOf<StoryExporter> {
    error("Mobile story editor requires an exporter")
}

class MobileVideoRequest(
    val source: String,
    val paused: Boolean = false,
    val onBuffering: (Boolean) -> Unit = {},
    val onDuration: (Long) -> Unit = {},
    val onStarted: () -> Unit = {},
    val onProgress: (Long) -> Unit = {},
    val onCompleted: () -> Unit = {},
    val onError: (String) -> Unit = {},
    val controls: Boolean = false,
    val repeat: Boolean = false,
    val zoom: Boolean = false,
    val pauseCompetingAudio: Boolean = false,
    val transparentShutter: Boolean = true,
)

val LocalMobileVideoSurface = staticCompositionLocalOf<@Composable (MobileVideoRequest, Modifier) -> Unit> {
    error("Mobile video surface is missing")
}
