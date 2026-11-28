package com.dino.message.corefeature.presentation.platform

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import com.dino.message.threadfeature.presentation.music.DesktopMediaPlaybackEngine
import com.dino.message.threadfeature.presentation.music.PlaybackEngineEvent

@Composable
internal fun DesktopVideoSurface(
    source: String,
    modifier: Modifier,
    zoom: Boolean,
    onBufferingChanged: (Boolean) -> Unit,
    onCompleted: () -> Unit,
    onPlaybackError: () -> Unit,
) {
    val engine = remember { runCatching { DesktopMediaPlaybackEngine(showVideo = true) }.getOrNull() }
    val buffering by rememberUpdatedState(onBufferingChanged)
    val completed by rememberUpdatedState(onCompleted)
    val failed by rememberUpdatedState(onPlaybackError)
    var playing by remember(source) { mutableStateOf(false) }
    DisposableEffect(engine, source) {
        var active = true
        if (engine == null) {
            failed()
        } else {
            engine.load(source) { event ->
                if (active) {
                    when (event) {
                        is PlaybackEngineEvent.Status -> {
                            playing = event.playing
                            buffering(event.buffering)
                        }
                        is PlaybackEngineEvent.Failure -> failed()
                        PlaybackEngineEvent.Ended -> {
                            playing = false
                            completed()
                        }
                        is PlaybackEngineEvent.Progress -> Unit
                    }
                }
            }
        }
        onDispose {
            active = false
            engine?.close()
        }
    }
    if (engine != null) {
        Column(modifier) {
            SwingPanel(
                factory = { checkNotNull(engine.videoSurface) },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            TextButton(onClick = { if (playing) engine.pause() else engine.play() }) {
                Text(if (playing) "Pause video" else "Play video")
            }
        }
    }
}
