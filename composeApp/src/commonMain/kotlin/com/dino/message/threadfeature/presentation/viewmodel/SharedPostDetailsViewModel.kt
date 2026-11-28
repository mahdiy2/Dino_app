package com.dino.message.threadfeature.presentation.viewmodel

import com.dino.message.corefeature.domain.settings.AppSettingsStore
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.threadfeature.domain.model.Post
import com.dino.message.threadfeature.domain.model.PostMedia
import com.dino.message.threadfeature.domain.model.VoteTargetType
import com.dino.message.threadfeature.domain.usecase.AddTrackToPlaylistUseCase
import com.dino.message.threadfeature.domain.usecase.GetPostUseCase
import com.dino.message.threadfeature.domain.usecase.VoteUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.dino.message.corefeature.presentation.navigation.AppRoute

class SharedPostDetailsViewModel constructor(
    private val stringResolver: StringResolver,
    private val uiEventBus: UiEventBus,
    private val dataStoreUtil: AppSettingsStore,
    private val getPostUseCase: GetPostUseCase,
    private val voteUseCase: VoteUseCase,
    private val addTrackToPlaylistUseCase: AddTrackToPlaylistUseCase,
    private val postId: Long,
    val viewerUsername: String? = null,
) : ScopedStateHolder(),
    HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    private val _post = MutableStateFlow<Post?>(null)
    val post: StateFlow<Post?> = _post.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _selectedVote = MutableStateFlow(0L)
    val selectedVote: StateFlow<Long> = _selectedVote.asStateFlow()
    private val _viewerHasBadge = MutableStateFlow(false)
    val viewerHasBadge: StateFlow<Boolean> = _viewerHasBadge.asStateFlow()
    private val _playlistFeedback = MutableStateFlow<String?>(null)
    val playlistFeedback: StateFlow<String?> = _playlistFeedback.asStateFlow()

    init {
        scope.launch {
            uiEventBus.postDeleted.collect { id ->
                if (id == postId) {
                    _post.value = null
                    _error.value = "This post was deleted."
                }
            }
        }
        observeViewerBadgeAccess()
        refresh()
    }

    private fun observeViewerBadgeAccess() = viewModelScope.launch {
        dataStoreUtil.getBadgeAccessEnabled().collect { hasBadge ->
            _viewerHasBadge.value = hasBadge
        }
    }

    fun refresh() {
        if (postId <= 0L) {
            _error.value = "Invalid post id"
            return
        }

        viewModelScope.launch {
            getPostUseCase.execute(postId).collect { res ->
                when (res) {
                    is Resource.Loading -> {
                        _isLoading.value = true
                        _error.value = null
                    }
                    is Resource.Success -> {
                        _isLoading.value = false
                        _post.value = res.data
                        _selectedVote.value = res.data.viewerVote
                        _error.value = null
                    }
                    is Resource.Error -> {
                        _isLoading.value = false
                        _error.value = res.message.resolveWith(stringResolver)
                    }
                }
            }
        }
    }

    fun votePost(value: Long) {
        val target = _post.value ?: return
        viewModelScope.launch {
            voteUseCase.execute(
                targetType = VoteTargetType.POST,
                targetId = target.id,
                value = value
            ).collect { res ->
                when (res) {
                    is Resource.Loading -> Unit
                    is Resource.Success -> {
                        _selectedVote.value = value
                        _error.value = null
                    }
                    is Resource.Error -> {
                        _error.value = res.message.resolveWith(stringResolver)
                    }
                }
            }
        }
    }

    fun openReport() {
        navigateToDestination(AppRoute.ReportPostSheet(postId), scope)
    }

    fun openDelete() {
        navigateToDestination(AppRoute.DeletePostSheet(postId), scope)
    }

    fun openCommentsBottomSheet() {
        navigateToDestination(
            AppRoute.ThreadCommentsSheet(postId = postId),
            viewModelScope
        )
    }

    fun openShareBottomSheet() {
        val postData = _post.value ?: return
        navigateToDestination(
            AppRoute.SharePostSheet(
                postId = postData.id,
                authorUsername = postData.author.username,
                postText = postData.text.take(240)
            ),
            viewModelScope
        )
    }

    fun openQuotePostOptions() {
        val postData = _post.value ?: return
        navigateToDestination(
            AppRoute.CreatePostOptionsSheet(
                quotedPostId = postData.id
            ),
            viewModelScope
        )
    }

    fun openQuotedPost(postId: Long) {
        if (postId <= 0L) return
        navigateToDestination(
            AppRoute.SharedPostDetails(postId = postId),
            viewModelScope
        )
    }

    fun openUserProfile(username: String) {
        if (username.isBlank()) return
        navigateToDestination(AppRoute.Profile(username = username), viewModelScope)
    }

    fun navigateBack() {
        navigateUp(viewModelScope)
    }

    fun addTrackToPlaylist(mediaId: Long) = viewModelScope.launch {
        if (mediaId <= 0L) return@launch
        addTrackToPlaylistUseCase.execute(mediaId).collect { res ->
            when (res) {
                is Resource.Success -> {
                    _playlistFeedback.value = res.data.message
                }

                is Resource.Loading -> Unit

                is Resource.Error -> {
                    _playlistFeedback.value = res.message.resolveWith(stringResolver)
                }
            }
        }
    }

    fun openTrackPlaylistAddersDialog(media: PostMedia, trackTitle: String) {
        if (media.playlistAdders.isEmpty()) return
        navigateToDestination(
            AppRoute.TrackPlaylistAddersDialog(
                trackTitle = trackTitle,
                playlistAddersJson = Json.encodeToString(media.playlistAdders)
            ),
            viewModelScope
        )
    }

    fun clearPlaylistFeedback() {
        _playlistFeedback.value = null
    }
}
