package com.dino.message.profilefeature.presentation.viewmodel

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.profilefeature.domain.model.ProfileUserSummary
import com.dino.message.profilefeature.domain.usecase.GetFollowersUseCase
import com.dino.message.profilefeature.domain.usecase.GetFollowingUseCase
import com.dino.message.profilefeature.domain.usecase.RemoveFollowerUseCase
import com.dino.message.profilefeature.domain.usecase.UnfollowUserUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.dino.message.corefeature.presentation.navigation.AppRoute

class ProfileFollowListViewModel constructor(
    private val stringResolver: StringResolver,
    uiEventBus: UiEventBus,
    private val sPrefManager: AuthSessionStore,
    private val getFollowersUseCase: GetFollowersUseCase,
    private val getFollowingUseCase: GetFollowingUseCase,
    private val removeFollowerUseCase: RemoveFollowerUseCase,
    private val unfollowUserUseCase: UnfollowUserUseCase,
) : ScopedStateHolder(),
    HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    val users = mutableStateListOf<ProfileUserSummary>()

    private val actionLoadingByUsername = mutableStateMapOf<String, Boolean>()
    private val actionErrors = mutableStateMapOf<String, String>()
    val isUpdatingUsers: Boolean get() = actionLoadingByUsername.isNotEmpty()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _hasMore = MutableStateFlow(true)
    val hasMore: StateFlow<Boolean> = _hasMore.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _title = MutableStateFlow("Followers")
    val title: StateFlow<String> = _title.asStateFlow()

    private val _isOwnProfile = MutableStateFlow(false)
    val isOwnProfile: StateFlow<Boolean> = _isOwnProfile.asStateFlow()
    private val _totalCount = MutableStateFlow(0)
    val totalCount: StateFlow<Int> = _totalCount.asStateFlow()

    private var targetUsername: String = ""
    private var showFollowers: Boolean = true
    private var initializedKey: String? = null

    private val pageLimit = 30
    private var currentPage = 1
    private var totalUsers = Int.MAX_VALUE
    private var isUsersRequestRunning = false
    private var lastLoadWasRefresh = true

    fun initialize(username: String, showFollowers: Boolean) {
        val key = "$username#$showFollowers"
        if (initializedKey == key) return
        initializedKey = key

        targetUsername = username.trim()
        this.showFollowers = showFollowers
        _title.value = if (showFollowers) "Followers" else "Following"
        _isOwnProfile.value = targetUsername.equals(sPrefManager.getUsername()?.trim(), ignoreCase = true)
        refresh()
    }

    fun refresh() = requestUsersPage(isRefresh = true)

    fun retryLoad() = requestUsersPage(isRefresh = lastLoadWasRefresh)

    fun loadNextPage() {
        if (_hasMore.value && _error.value == null) requestUsersPage(isRefresh = false)
    }

    private fun requestUsersPage(isRefresh: Boolean) {
        if (targetUsername.isBlank() || isUsersRequestRunning || isUpdatingUsers) return
        isUsersRequestRunning = true
        lastLoadWasRefresh = isRefresh
        _error.value = null
        if (isRefresh) _isLoading.value = true else _isLoadingMore.value = true
        val requestedPage = if (isRefresh) 1 else currentPage

        viewModelScope.launch {
            try {
                val flow = if (showFollowers) {
                    getFollowersUseCase.execute(username = targetUsername, page = requestedPage, limit = pageLimit)
                } else {
                    getFollowingUseCase.execute(username = targetUsername, page = requestedPage, limit = pageLimit)
                }
                flow.collect { result ->
                    when (result) {
                        is Resource.Success -> {
                            if (isRefresh) {
                                users.clear()
                                actionErrors.clear()
                            }
                            totalUsers = result.data.total
                            _totalCount.value = totalUsers
                            val existingIds = users.mapTo(mutableSetOf()) { it.id }
                            val incoming = result.data.users.filter { existingIds.add(it.id) }
                            users.addAll(incoming)
                            currentPage = result.data.page + 1
                            _hasMore.value = users.size < totalUsers && incoming.isNotEmpty()
                        }
                        is Resource.Loading -> Unit
                        is Resource.Error -> _error.value = result.message.resolveWith(stringResolver)
                    }
                }
            } finally {
                isUsersRequestRunning = false
                _isLoading.value = false
                _isLoadingMore.value = false
            }
        }
    }

    fun isActionLoading(username: String): Boolean = actionLoadingByUsername[username] == true

    fun actionError(username: String): String? = actionErrors[username]

    fun latestActionError(): String? = actionErrors.values.lastOrNull()

    fun onUserAction(user: ProfileUserSummary) {
        if (!_isOwnProfile.value || isUsersRequestRunning || isActionLoading(user.username)) return
        if (users.none { it.id == user.id }) return
        if (showFollowers) removeFollower(user.username) else unfollowUser(user.username)
    }

    private fun removeFollower(username: String) {
        runUserAction(
            username = username,
            action = { removeFollowerUseCase.execute(username) },
        )
    }

    private fun unfollowUser(username: String) {
        runUserAction(
            username = username,
            action = { unfollowUserUseCase.execute(username) },
        )
    }

    private fun runUserAction(
        username: String,
        action: () -> kotlinx.coroutines.flow.Flow<Resource<*>>,
    ) {
        actionLoadingByUsername[username] = true
        actionErrors.remove(username)
        viewModelScope.launch {
            try {
                action().collect { result ->
                    when (result) {
                        is Resource.Success -> {
                            if (users.removeAll { it.username.equals(username, ignoreCase = true) }) {
                                totalUsers = (totalUsers - 1).coerceAtLeast(0)
                                _totalCount.value = totalUsers
                                // Offset paging can shift after a removal. Re-read the partially loaded page.
                                currentPage = minOf(currentPage, users.size / pageLimit + 1)
                                _hasMore.value = users.size < totalUsers
                                _error.value = null
                            }
                        }
                        is Resource.Loading -> Unit
                        is Resource.Error -> actionErrors[username] = result.message.resolveWith(stringResolver)
                    }
                }
            } finally {
                actionLoadingByUsername.remove(username)
            }
        }
    }

    fun openUserProfile(username: String) {
        navigateToDestination(AppRoute.Profile(username = username), viewModelScope)
    }

    fun navigateUp() {
        navigateUp(viewModelScope)
    }
}
