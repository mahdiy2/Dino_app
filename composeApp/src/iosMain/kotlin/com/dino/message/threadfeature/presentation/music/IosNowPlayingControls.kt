package com.dino.message.threadfeature.presentation.music

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import platform.MediaPlayer.MPChangePlaybackPositionCommandEvent
import platform.MediaPlayer.MPMediaItemPropertyArtist
import platform.MediaPlayer.MPMediaItemPropertyPlaybackDuration
import platform.MediaPlayer.MPMediaItemPropertyTitle
import platform.MediaPlayer.MPNowPlayingInfoCenter
import platform.MediaPlayer.MPNowPlayingInfoPropertyElapsedPlaybackTime
import platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackRate
import platform.MediaPlayer.MPRemoteCommandCenter
import platform.MediaPlayer.MPRemoteCommandHandlerStatusNoActionableNowPlayingItem
import platform.MediaPlayer.MPRemoteCommandHandlerStatusSuccess

@Composable
internal fun IosNowPlayingControls(playback: MediaPlaybackController) {
    val scope = rememberCoroutineScope()
    DisposableEffect(playback) {
        val center = MPRemoteCommandCenter.sharedCommandCenter()
        val play = center.playCommand
        val pause = center.pauseCommand
        val toggle = center.togglePlayPauseCommand
        val seek = center.changePlaybackPositionCommand
        val playTarget = play.addTargetWithHandler {
            if (playback.playbackState.value.currentTrackUrl == null) MPRemoteCommandHandlerStatusNoActionableNowPlayingItem
            else {
                scope.launch { playback.resume() }
                MPRemoteCommandHandlerStatusSuccess
            }
        }
        val pauseTarget = pause.addTargetWithHandler {
            if (playback.playbackState.value.currentTrackUrl == null) MPRemoteCommandHandlerStatusNoActionableNowPlayingItem
            else {
                scope.launch { playback.pause() }
                MPRemoteCommandHandlerStatusSuccess
            }
        }
        val toggleTarget = toggle.addTargetWithHandler {
            if (playback.playbackState.value.currentTrackUrl == null) MPRemoteCommandHandlerStatusNoActionableNowPlayingItem
            else {
                scope.launch {
                    if (playback.playbackState.value.isPlaying) playback.pause() else playback.resume()
                }
                MPRemoteCommandHandlerStatusSuccess
            }
        }
        val seekTarget = seek.addTargetWithHandler { event ->
            val position = (event as? MPChangePlaybackPositionCommandEvent)?.positionTime
            if (position == null || !position.isFinite() || playback.playbackState.value.durationMs <= 0) {
                MPRemoteCommandHandlerStatusNoActionableNowPlayingItem
            } else {
                scope.launch { playback.seekTo((position * 1000).toLong()) }
                MPRemoteCommandHandlerStatusSuccess
            }
        }
        onDispose {
            play.removeTarget(playTarget)
            pause.removeTarget(pauseTarget)
            toggle.removeTarget(toggleTarget)
            seek.removeTarget(seekTarget)
            MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = null
        }
    }
    LaunchedEffect(playback) {
        val infoCenter = MPNowPlayingInfoCenter.defaultCenter()
        playback.playbackState.collect { state ->
            infoCenter.nowPlayingInfo = if (state.currentTrackUrl == null) null else buildMap<Any?, Any> {
                state.title?.let { put(MPMediaItemPropertyTitle, it) }
                state.artist?.let { put(MPMediaItemPropertyArtist, it) }
                put(MPNowPlayingInfoPropertyPlaybackRate, if (state.isPlaying) 1.0 else 0.0)
                put(MPNowPlayingInfoPropertyElapsedPlaybackTime, state.positionMs / 1000.0)
                if (state.durationMs > 0) put(MPMediaItemPropertyPlaybackDuration, state.durationMs / 1000.0)
            }
        }
    }
}
