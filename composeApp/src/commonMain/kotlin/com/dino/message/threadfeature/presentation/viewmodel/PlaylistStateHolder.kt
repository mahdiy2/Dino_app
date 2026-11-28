package com.dino.message.threadfeature.presentation.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.threadfeature.domain.model.PlaylistTrack
import com.dino.message.threadfeature.domain.repository.ThreadRepository
import kotlinx.coroutines.launch

internal class PlaylistStateHolder(
    private val repository: ThreadRepository,
    private val strings: StringResolver,
) : ScopedStateHolder() {
    var tracks by mutableStateOf(emptyList<PlaylistTrack>())
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var hasMore by mutableStateOf(false)
        private set
    private var nextPage = 1

    fun load(reset: Boolean = false) = request {
        val targetPage = if (reset) 1 else nextPage
        accept(repository.getPlaylistTracks(targetPage, 30)) { result ->
            val previous = if (reset) emptyList() else tracks
            tracks = (previous + result.tracks).distinctBy(PlaylistTrack::id)
            hasMore = result.tracks.isNotEmpty() && tracks.size < result.total
            nextPage = result.page + 1
        }
    }

    fun remove(track: PlaylistTrack) = request {
        accept(repository.removeTrackFromPlaylist(track.id)) {
            tracks = tracks.filterNot { it.id == track.id }
        }
        val firstPage = repository.getPlaylistTracks(1, 30)
        accept(firstPage) { result ->
            tracks = result.tracks
            hasMore = tracks.size < result.total
            nextPage = result.page + 1
        }
    }

    private fun <T> accept(result: Resource<T>, onSuccess: (T) -> Unit) {
        when (result) {
            is Resource.Success -> onSuccess(result.data)
            is Resource.Error -> error = result.message.resolveWith(strings)
            is Resource.Loading -> Unit
        }
    }

    private fun request(action: suspend () -> Unit) {
        if (busy) return
        error = null
        busy = true
        scope.launch {
            try {
                action()
            } finally {
                busy = false
            }
        }
    }
}
