package com.dino.message.profilefeature.presentation.viewmodel

import com.dino.message.corefeature.data.spref.SPrefManager
import com.dino.message.corefeature.data.spref.SecureKeyValueStore
import com.dino.message.corefeature.domain.model.asStringResourceContent
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.presentation.navigation.FeatureStrings
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.profilefeature.domain.model.ProfileFollowResult
import com.dino.message.profilefeature.domain.model.ProfileUpdateImage
import com.dino.message.profilefeature.domain.model.ProfileUserSummary
import com.dino.message.profilefeature.domain.model.ProfileUsersPage
import com.dino.message.profilefeature.domain.repository.ProfileRepository
import com.dino.message.profilefeature.domain.usecase.GetFollowersUseCase
import com.dino.message.profilefeature.domain.usecase.GetFollowingUseCase
import com.dino.message.profilefeature.domain.usecase.RemoveFollowerUseCase
import com.dino.message.profilefeature.domain.usecase.UnfollowUserUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileFollowListViewModelTest {
    @Test
    fun removingAnAccountDoesNotSkipTheNextOffsetPage() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repository = FollowListRepository(35)
        val viewModel = viewModel(repository)
        try {
            viewModel.initialize("owner", showFollowers = false)
            runCurrent()
            val removed = viewModel.users.first()
            viewModel.onUserAction(removed)
            viewModel.onUserAction(removed)
            runCurrent()
            assertEquals(listOf("unfollow:${removed.username}"), repository.actions)
            assertEquals(34, viewModel.totalCount.value)

            viewModel.loadNextPage()
            runCurrent()
            viewModel.loadNextPage()
            runCurrent()
            assertEquals(listOf(1, 1, 2), repository.requestedPages)
            assertEquals((2L..35L).toList(), viewModel.users.map { it.id })
            assertFalse(viewModel.hasMore.value)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun failedActionKeepsTheRowAndCanBeRetried() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repository = FollowListRepository(2)
        val viewModel = viewModel(repository)
        try {
            viewModel.initialize("owner", showFollowers = true)
            runCurrent()
            val follower = viewModel.users.first()
            val failure = CompletableDeferred<Resource<ProfileFollowResult>>()
            repository.actionResult = failure
            viewModel.onUserAction(follower)
            viewModel.refresh()
            runCurrent()
            assertTrue(viewModel.isActionLoading(follower.username))
            assertEquals(listOf(1), repository.requestedPages)
            failure.complete(Resource.Error("Try again".asStringResourceContent()))
            runCurrent()
            assertEquals("Try again", viewModel.actionError(follower.username))
            assertEquals(2, viewModel.totalCount.value)
            assertTrue(follower in viewModel.users)

            repository.actionResult = null
            viewModel.onUserAction(follower)
            runCurrent()
            assertFalse(follower in viewModel.users)
            assertEquals(1, viewModel.totalCount.value)
            assertNull(viewModel.actionError(follower.username))
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    private fun viewModel(repository: ProfileRepository) = ProfileFollowListViewModel(
        FeatureStrings, UiEventBus(), SPrefManager(OwnerStore()),
        GetFollowersUseCase(repository), GetFollowingUseCase(repository),
        RemoveFollowerUseCase(repository), UnfollowUserUseCase(repository),
    )

    private class OwnerStore : SecureKeyValueStore {
        override fun getString(key: String, defaultValue: String?) = if (key == "USER_NAME") "owner" else defaultValue
        override fun putString(key: String, value: String) = Unit
        override fun getBoolean(key: String, defaultValue: Boolean) = defaultValue
        override fun putBoolean(key: String, value: Boolean) = Unit
        override fun getLong(key: String, defaultValue: Long) = defaultValue
        override fun putLong(key: String, value: Long) = Unit
        override fun remove(key: String) = this
        override fun clear() = Unit
        override fun apply() = Unit
    }

    private class FollowListRepository(count: Int) : ProfileRepository {
        private val accounts = (1..count).map { ProfileUserSummary(it.toLong(), "user$it") }.toMutableList()
        val requestedPages = mutableListOf<Int>()
        val actions = mutableListOf<String>()
        var actionResult: CompletableDeferred<Resource<ProfileFollowResult>>? = null

        override suspend fun getFollowers(username: String, page: Int, limit: Int) = load(page, limit)
        override suspend fun getFollowing(username: String, page: Int, limit: Int) = load(page, limit)

        private fun load(page: Int, limit: Int): Resource<ProfileUsersPage> {
            requestedPages += page
            return Resource.Success(ProfileUsersPage(page, limit, accounts.size, accounts.drop((page - 1) * limit).take(limit)))
        }

        override suspend fun removeFollower(username: String) = remove("remove", username)
        override suspend fun unfollowUser(username: String) = remove("unfollow", username)

        private suspend fun remove(action: String, username: String): Resource<ProfileFollowResult> {
            actions += "$action:$username"
            val result = actionResult?.await() ?: Resource.Success(ProfileFollowResult("Removed"))
            if (result is Resource.Success) accounts.removeAll { it.username == username }
            return result
        }

        override suspend fun getAboutUs(): Nothing = error("Unused")
        override suspend fun getMyProfile(): Nothing = error("Unused")
        override suspend fun getMyReferralSummary(): Nothing = error("Unused")
        override suspend fun updateMyProfile(
            name: String?, bio: String?, profileImageShape: String?, profileImage: ProfileUpdateImage?,
            profileVideo: ProfileUpdateImage?, removeProfileImage: Boolean, removeProfileVideo: Boolean,
        ): Nothing = error("Unused")
        override suspend fun deleteMyAccount(): Nothing = error("Unused")
        override suspend fun getProfile(username: String): Nothing = error("Unused")
        override suspend fun getUserPosts(username: String, page: Int, limit: Int): Nothing = error("Unused")
        override suspend fun followUser(username: String): Nothing = error("Unused")
        override suspend fun getFollowStatus(username: String): Nothing = error("Unused")
        override suspend fun getBlockedUsers(page: Int, limit: Int): Nothing = error("Unused")
        override suspend fun unblockUser(username: String): Nothing = error("Unused")
    }
}
