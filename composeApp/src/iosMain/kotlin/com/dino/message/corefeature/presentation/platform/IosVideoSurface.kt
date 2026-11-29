package com.dino.message.corefeature.presentation.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitViewController
import com.dino.message.threadfeature.presentation.music.IosMediaPlaybackEngine
import com.dino.message.threadfeature.presentation.music.PlaybackEngineEvent
import com.dino.message.threadfeature.presentation.component.MobileVideoRequest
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
    story: MobileVideoRequest? = null,
) {
    val scope = rememberCoroutineScope()
    val controller = remember { AVPlayerViewController().apply { showsPlaybackControls = false } }
    val engine = remember(controller, scope) { IosMediaPlaybackEngine(scope, controller) }
    val buffering by rememberUpdatedState(onBuffering)
    val completed by rememberUpdatedState(onCompleted)
    val failed by rememberUpdatedState(onFailed)
    val storyRequest by rememberUpdatedState(story)

    UIKitViewController(
        factory = { controller },
        modifier = modifier,
        update = {
            it.showsPlaybackControls = storyRequest?.controls == true
            it.videoGravity = if (zoom) AVLayerVideoGravityResizeAspectFill else AVLayerVideoGravityResizeAspect
        },
    )
    DisposableEffect(engine, source) {
        buffering(true)
        var started = false
        var duration = 0L
        engine.load(source) { event ->
            when (event) {
                is PlaybackEngineEvent.Status -> {
                    buffering(event.buffering)
                    if (!started && event.playing) {
                        started = true
                        storyRequest?.onStarted?.invoke()
                    }
                }
                PlaybackEngineEvent.Ended -> {
                    if (storyRequest?.repeat == true && storyRequest?.paused == false) {
                        engine.seekTo(0)
                        engine.play()
                    } else {
                        completed()
                    }
                }
                is PlaybackEngineEvent.Failure -> {
                    val activeStory = storyRequest
                    if (activeStory == null) failed() else activeStory.onError(event.message)
                }
                is PlaybackEngineEvent.Progress -> {
                    if (event.durationMs > 0 && duration != event.durationMs) {
                        duration = event.durationMs
                        storyRequest?.onDuration?.invoke(duration)
                    }
                    storyRequest?.onProgress?.invoke(event.positionMs)
                }
            }
        }
        if (storyRequest?.paused != true) engine.play()
        onDispose { engine.close() }
    }

    LaunchedEffect(engine, source, story?.paused) {
        if (story != null) {
            if (story.paused) engine.pause() else engine.play()
        }
    }
}
