package com.dino.message.profilefeature.presentation.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.navigation.LocalSettingsBackHistory
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.profilefeature.presentation.component.MobileFollowUserCard
import com.dino.message.profilefeature.presentation.viewmodel.ProfileFollowListViewModel
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MobileProfileFollowList(
    username: String,
    showFollowers: Boolean,
    totalCount: Int,
    isOwnProfile: Boolean,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    error: String?,
    list: LazyListState,
    viewModel: ProfileFollowListViewModel,
) {
    val title = stringResource(if (showFollowers) Res.string.followers else Res.string.following)
    val action = stringResource(if (showFollowers) Res.string.remove_profile_follower else Res.string.unfollow)
    val bottomInset = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    DinoSettingsPage(
        title = title,
        listState = list,
        onBack = viewModel::navigateUp,
        backHistory = LocalSettingsBackHistory.current,
        compactTitleTag = "follow_list_compact_title",
        bottomEdgeToEdge = true,
    ) { toolbarInset, scroll ->
        DinoPullToRefresh(isLoading && viewModel.users.isNotEmpty(), viewModel::refresh, toolbarInset) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().testTag("profile_follow_list"),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = toolbarInset + 8.dp,
                    bottom = bottomInset + 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item("title") { DinoCollapsingLargeTitle(title, scroll, "follow_list_large_title") }
                item("summary") { FollowListSummary(username, title, totalCount) }
                if (error != null) item("load_error") {
                    DinoGroup {
                        Column(Modifier.padding(12.dp)) {
                            DinoStatus(error, error = true)
                            DinoGlassButton(stringResource(Res.string.retry), viewModel::retryLoad, solidBackdrop = dinoSettings.surface)
                        }
                    }
                }
                when {
                    isLoading && viewModel.users.isEmpty() -> item("loading") { FollowListProgress() }
                    viewModel.users.isEmpty() && error == null -> item("empty") {
                        DinoGroup {
                            Box(Modifier.padding(16.dp)) {
                                DinoStatus(stringResource(if (showFollowers) Res.string.no_followers_found else Res.string.no_following_found))
                            }
                        }
                    }
                    else -> items(viewModel.users, key = { it.id }) { user ->
                        MobileFollowUserCard(
                            user = user,
                            onOpenProfile = { viewModel.openUserProfile(user.username) },
                            actionLabel = action,
                            onAction = if (isOwnProfile) ({ viewModel.onUserAction(user) }) else null,
                            actionEnabled = !isLoading && !isLoadingMore,
                            actionBusy = viewModel.isActionLoading(user.username),
                            actionError = viewModel.actionError(user.username),
                        )
                    }
                }
                if (isLoadingMore) item("load_more") { FollowListProgress() }
            }
        }
    }
}

@Composable
private fun FollowListSummary(username: String, title: String, totalCount: Int) {
    DinoGroup(modifier = Modifier.testTag("follow_list_summary")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(
                "@$username",
                style = dinoTextStyle(DinoTextStyle.Label).copy(
                    color = dinoSettings.text, textDirection = TextDirection.Ltr,
                ),
            )
            DinoText("$totalCount", Modifier.testTag("follow_list_count"), DinoTextStyle.Title)
            DinoText(title, style = DinoTextStyle.Detail, color = dinoSettings.secondary)
        }
    }
}

@Composable
private fun FollowListProgress() {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { DinoProgress() }
}
