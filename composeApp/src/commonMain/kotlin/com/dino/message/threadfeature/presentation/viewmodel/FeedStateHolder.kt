package com.dino.message.threadfeature.presentation.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dino.message.activitynotificationfeature.domain.usecase.GetUnreadCountUseCase
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.profilefeature.domain.model.Profile
import com.dino.message.profilefeature.domain.usecase.GetMyProfileUseCase
import com.dino.message.threadfeature.domain.model.FeedMode
import com.dino.message.threadfeature.domain.model.Post
import com.dino.message.threadfeature.domain.model.PostMedia
import com.dino.message.threadfeature.domain.model.VoteTargetType
import com.dino.message.threadfeature.domain.usecase.AddTrackToPlaylistUseCase
import com.dino.message.threadfeature.domain.usecase.BlockUserUseCase
import com.dino.message.threadfeature.domain.usecase.GetPostsUseCase
import com.dino.message.threadfeature.domain.usecase.VoteUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class FeedStateHolder(
    events: UiEventBus,
    private val feed: GetPostsUseCase,
    private val unreadCount: GetUnreadCountUseCase,
    private val vote: VoteUseCase,
    private val strings: StringResolver,
    initialMode: FeedMode = FeedMode.MIXED,
    private val pageSize: Int = 20,
    private val onPageLoaded: () -> Unit = {},
    private val blockUser: BlockUserUseCase? = null,
    private val addTrack: AddTrackToPlaylistUseCase? = null,
    private val myProfile: GetMyProfileUseCase? = null,
) : ScopedStateHolder(), HaveUIEvent by HaveUIEventImpl(events) {
    var posts by mutableStateOf<List<Post>>(emptyList())
        private set
    private val selectedMode = MutableStateFlow(initialMode)
    val mode = selectedMode.asStateFlow()
    private val isRefreshing = MutableStateFlow(false)
    val refreshing = isRefreshing.asStateFlow()
    private val isLoadingMore = MutableStateFlow(false)
    val loadingMore = isLoadingMore.asStateFlow()
    private val requestError = MutableStateFlow<String?>(null)
    val error = requestError.asStateFlow()
    private val unreadNotifications = MutableStateFlow(0)
    val unread = unreadNotifications.asStateFlow()
    private val viewerProfile = MutableStateFlow<Profile?>(null)
    val profile = viewerProfile.asStateFlow()
    private var cursor by mutableStateOf<String?>(null)
    val hasMore: Boolean get() = cursor != null
    private var loadJob: Job? = null
    private var unreadJob: Job? = null
    private var profileJob: Job? = null
    private val votes = mutableStateMapOf<Long, Long>()
    private val voteErrors = mutableStateMapOf<Long, String>()
    private val voteJobs = mutableMapOf<Long, Job>()
    private val blockingUsers = mutableSetOf<String>()

    init {
        scope.launch { events.activityRead.collect { refreshUnread() } }
        scope.launch {
            events.postDeleted.collect { id ->
                posts = posts.filterNot { it.id == id }
                votes.remove(id)
                voteErrors.remove(id)
            }
        }
    }

    fun refresh() {
        load(append = false)
        refreshUnread()
    }

    fun refreshProfile() {
        val useCase = myProfile ?: return
        profileJob?.cancel()
        profileJob = scope.launch {
            useCase.execute().collect { if (it is Resource.Success) viewerProfile.value = it.data }
        }
    }

    fun refreshUnread() {
        unreadJob?.cancel()
        unreadJob = scope.launch {
            unreadCount.execute().collect {
                if (it is Resource.Success) unreadNotifications.value = it.data.unread_count
            }
        }
    }

    fun notificationReceived() {
        unreadNotifications.value += 1
    }

    fun selectMode(next: FeedMode) {
        if (next == mode.value) return
        selectedMode.value = next
        posts = emptyList()
        cursor = null
        load(append = false)
    }

    fun loadMore() {
        if (loadJob?.isActive != true && hasMore) load(append = true)
    }

    fun showError(message: String) {
        requestError.value = message
    }

    private fun load(append: Boolean) {
        loadJob?.cancel()
        val next = cursor.takeIf { append }
        isRefreshing.value = !append
        isLoadingMore.value = append
        requestError.value = null
        loadJob = scope.launch {
            feed.execute(mode.value, next, limit = pageSize).collect { result ->
                when (result) {
                    is Resource.Loading -> Unit
                    is Resource.Success -> {
                        posts = ((if (append) posts else emptyList()) + result.data.posts).distinctBy(Post::id)
                        cursor = result.data.nextCursor.takeIf { result.data.hasMore && it != next }
                        if (!append) votes.clear()
                        onPageLoaded()
                        isRefreshing.value = false
                        isLoadingMore.value = false
                    }
                    is Resource.Error -> {
                        requestError.value = result.message.resolveWith(strings)
                        isRefreshing.value = false
                        isLoadingMore.value = false
                    }
                }
            }
        }
    }

    fun selectedVote(postId: Long): Long = votes[postId] ?: posts.firstOrNull { it.id == postId }?.viewerVote ?: 0
    fun voteError(postId: Long): String? = voteErrors[postId]

    fun vote(postId: Long, value: Long) {
        if (voteJobs[postId]?.isActive == true) return
        voteJobs[postId] = scope.launch {
            vote.execute(VoteTargetType.POST, postId, value).collect { result ->
                when (result) {
                    is Resource.Loading -> Unit
                    is Resource.Success -> {
                        votes[postId] = value
                        voteErrors.remove(postId)
                    }
                    is Resource.Error -> voteErrors[postId] = result.message.resolveWith(strings)
                }
            }
        }
    }

    fun block(username: String) {
        val useCase = blockUser ?: return
        if (!blockingUsers.add(username)) return
        scope.launch {
            try {
                useCase.execute(username).collect { result ->
                    when (result) {
                        is Resource.Loading -> Unit
                        is Resource.Success -> {
                            posts = posts.filterNot { it.author.username == username }
                            refresh()
                        }
                        is Resource.Error -> showError(result.message.resolveWith(strings))
                    }
                }
            } finally {
                blockingUsers.remove(username)
            }
        }
    }

    fun saveTrack(media: PostMedia) {
        val save = addTrack ?: return
        scope.launch {
            save.execute(media.id).collect { result ->
                if (result is Resource.Error) showError(result.message.resolveWith(strings))
            }
        }
    }

    fun open(route: AppRoute) {
        navigateToDestination(route, scope)
    }
}
