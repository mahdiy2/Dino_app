package com.dino.message.threadfeature.presentation.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController
import com.dino.message.threadfeature.presentation.music.MediaQueueItem
import com.dino.message.threadfeature.presentation.viewmodel.PlaylistStateHolder

@Composable
internal fun SharedPlaylistScreen() {
    val holder = rememberStateHolder(PlaylistStateHolder::class)
    val player = LocalMediaPlaybackController.current
    LaunchedEffect(holder) { holder.load(reset = true) }
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text("Playlist", style = MaterialTheme.typography.titleLarge)
        if (holder.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        holder.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { holder.load(reset = true) }, enabled = !holder.busy) { Text("Retry") }
        }
        if (holder.tracks.isEmpty() && !holder.busy && holder.error == null) Text("No saved tracks.")
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
            items(holder.tracks, key = { it.id }) { track ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val queue = holder.tracks.map { MediaQueueItem(it.trackUrl, it.title, it.artist) }
                            player?.playPlaylist(queue, holder.tracks.indexOf(track))
                        },
                        enabled = player != null,
                    ) { Text(listOfNotNull(track.title, track.artist).joinToString(" · ")) }
                    TextButton(onClick = { holder.remove(track) }, enabled = !holder.busy) { Text("Remove") }
                }
            }
            if (holder.hasMore) item {
                TextButton(onClick = { holder.load() }, enabled = !holder.busy) { Text("Load more") }
            }
        }
        SharedPlaybackControls()
    }
}

@Composable
internal fun SharedPlaybackControls() {
    val player = LocalMediaPlaybackController.current ?: return
    val state by player.playbackState.collectAsState()
    if (state.currentTrackUrl == null) return
    Text(listOfNotNull(state.title, state.artist).joinToString(" · ").ifBlank { "Audio" })
    state.errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (state.isBuffering) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.durationMs > 0) {
        Slider(
            value = (state.positionMs.toDouble() / state.durationMs).toFloat().coerceIn(0f, 1f),
            onValueChange = { player.seekTo((it * state.durationMs).toLong()) },
        )
    }
    Row {
        TextButton(onClick = { if (state.isPlaying) player.pause() else player.resume() }) {
            Text(if (state.isPlaying) "Pause" else "Play")
        }
        TextButton(onClick = { player.setShuffleEnabled(!state.isShuffleEnabled) }) {
            Text(if (state.isShuffleEnabled) "Shuffle on" else "Shuffle off")
        }
        TextButton(onClick = { player.setRepeatEnabled(!state.isRepeatEnabled) }) {
            Text(if (state.isRepeatEnabled) "Repeat on" else "Repeat off")
        }
        TextButton(onClick = player::stop) { Text("Stop") }
    }
}
