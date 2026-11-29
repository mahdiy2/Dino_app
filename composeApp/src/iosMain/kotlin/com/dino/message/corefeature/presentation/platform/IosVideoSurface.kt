package com.dino.message.corefeature.presentation.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitViewController
import com.dino.message.threadfeature.presentation.music.IosMediaPlaybackEngine
import com.dino.message.threadfeature.presentation.music.PlaybackEngineEvent
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVKit.AVPlayerViewController

@OptIn(ExperimentalForeignApi::class)
@Composable
internal fun IosVideoSurface(
    source: String,
    modifier: Modifier,
    zoom: Boolean,
    onBuffering: (Boolean) -> Unit,
    onCompleted: () -> Unit,
    onFailed: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val controller = remember { AVPlayerViewController().apply { showsPlaybackControls = false } }
    val engine = remember(controller, scope) { IosMediaPlaybackEngine(scope, controller) }
    val buffering by rememberUpdatedState(onBuffering)
    val completed by rememberUpdatedState(onCompleted)
    val failed by rememberUpdatedState(onFailed)

    UIKitViewController(
        factory = { controller },
        modifier = modifier,
        update = { it.videoGravity = if (zoom) AVLayerVideoGravityResizeAspectFill else AVLayerVideoGravityResizeAspect },
    )
    DisposableEffect(engine, source) {
        buffering(true)
        engine.load(source) { event ->
            when (event) {
                is PlaybackEngineEvent.Status -> buffering(event.buffering)
                PlaybackEngineEvent.Ended -> completed()
                is PlaybackEngineEvent.Failure -> failed()
                is PlaybackEngineEvent.Progress -> Unit
            }
        }
        engine.play()
        onDispose { engine.close() }
    }
}
