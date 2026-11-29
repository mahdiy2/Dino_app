package com.dino.message.corefeature.presentation.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.dino.message.activitynotificationfeature.presentation.screen.ActivityNotificationScreen
import com.dino.message.authfeature.domain.model.AccountKeyRecord
import com.dino.message.chatfeature.presentation.component.ConversationHistoryScreen
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.groupfeature.presentation.screen.AddGroupMembersScreen
import com.dino.message.groupfeature.presentation.screen.CreateGroupScreen
import com.dino.message.groupfeature.presentation.screen.GroupMembersScreen
import com.dino.message.mainpage.presentation.InboxScreen
import com.dino.message.profilefeature.presentation.screen.AboutUsScreen
import com.dino.message.profilefeature.presentation.screen.BlockListScreen
import com.dino.message.profilefeature.presentation.screen.DeletePostBottomSheetScreen
import com.dino.message.profilefeature.presentation.screen.EditProfileScreen
import com.dino.message.profilefeature.presentation.screen.ProfileFollowListScreen
import com.dino.message.profilefeature.presentation.screen.ProfileScreen
import com.dino.message.profilefeature.presentation.screen.ProfileSettingsScreen
import com.dino.message.profilefeature.presentation.screen.ReferralScreen
import com.dino.message.reportfeature.presentation.screen.ReportPostBottomSheetScreen
import com.dino.message.searchfeature.presentation.screen.SearchScreen
import com.dino.message.threadfeature.domain.model.FeedMode
import com.dino.message.threadfeature.domain.model.Post
import com.dino.message.threadfeature.presentation.component.ExpressiveFeedModeTabs
import com.dino.message.threadfeature.presentation.component.FeedToolbar
import com.dino.message.threadfeature.presentation.component.FloatingDockNavigation
import com.dino.message.threadfeature.presentation.component.StoryRow
import com.dino.message.threadfeature.presentation.component.ThreadPostCard
import com.dino.message.threadfeature.presentation.viewmodel.FeedStateHolder
import com.dino.message.threadfeature.presentation.viewmodel.StoriesStateHolder
import com.dino.message.threadfeature.presentation.screen.PostComposerScreen
import com.dino.message.threadfeature.presentation.screen.CreatePostOptionsContent
import com.dino.message.threadfeature.presentation.screen.StoriesScreen
import com.dino.message.threadfeature.presentation.screen.SharedPlaybackControls
import com.dino.message.threadfeature.presentation.screen.SharedPlaylistScreen
import com.dino.message.threadfeature.presentation.screen.SharedPostDetailsScreen
import com.dino.message.threadfeature.presentation.screen.ThreadCommentsBottomSheetScreen

@Composable
internal fun SignedInFeatureContent(
    route: AppRoute,
    username: String,
    picker: UploadMediaPicker,
    canPickProfileVideo: Boolean,
    goBack: () -> Unit,
    messagingKey: AccountKeyRecord?,
    features: SignedInFeatures?,
    mobileAppearance: Boolean,
    accountSettings: @Composable () -> Unit,
) {
    when (route) {
        AppRoute.Main, AppRoute.Thread -> SignedInFeed(username, features, mobileAppearance)
        AppRoute.PlaylistSheet -> SharedPlaylistScreen()
        is AppRoute.ThreadWithStory -> StoriesScreen(route.initialStoryId, username, picker, goBack)
        AppRoute.Inbox -> InboxScreen(goBack)
        is AppRoute.Chat -> ConversationHistoryScreen(
            route, route.displayName ?: route.chatId, username, messagingKey?.privateKey, messagingKey?.publicKey, picker, goBack, accountSettings,
        )
        is AppRoute.GroupChat -> ConversationHistoryScreen(
            route, route.groupName ?: "Group", username, messagingKey?.privateKey, messagingKey?.publicKey, picker, goBack, accountSettings,
        )
        AppRoute.CreateGroup -> CreateGroupScreen()
        is AppRoute.GroupMembers -> GroupMembersScreen(route.groupId, route.groupName)
        is AppRoute.AddGroupMembers -> AddGroupMembersScreen(route.groupId, route.groupName)
        is AppRoute.CreatePostOptionsSheet -> {
            val holder = rememberStateHolder(FeedStateHolder::class)
            if (mobileAppearance) {
                CreatePostOptionsContent(
                    quotedPostId = route.quotedPostId,
                    onCreatePost = { holder.open(AppRoute.CreatePost(quotedPostId = route.quotedPostId)) },
                    onCreateMusic = { holder.open(AppRoute.PostMusic(quotedPostId = route.quotedPostId)) },
                )
            } else {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    TextButton(onClick = { holder.open(AppRoute.CreatePost(quotedPostId = route.quotedPostId)) }) {
                        Text("New post")
                    }
                    TextButton(onClick = { holder.open(AppRoute.PostMusic(quotedPostId = route.quotedPostId)) }) {
                        Text("New audio post")
                    }
                }
            }
        }
        is AppRoute.CreatePost -> PostComposerScreen(route.quotedPostId, route.editPostId, false, picker, goBack)
        is AppRoute.PostMusic -> PostComposerScreen(route.quotedPostId, route.editPostId, true, picker, goBack)
        AppRoute.Search -> SearchScreen(allowComposition = false)
        AppRoute.ActivityNotification -> ActivityNotificationScreen()
        is AppRoute.Profile -> ProfileScreen(route.username, canCreatePosts = true, showBack = true)
        AppRoute.EditProfile -> EditProfileScreen(picker, canPickVideo = canPickProfileVideo)
        AppRoute.BlockList -> BlockListScreen()
        AppRoute.AboutUs -> AboutUsScreen()
        AppRoute.Referral -> ReferralScreen()
        is AppRoute.ProfileFollowList -> ProfileFollowListScreen(route.username, route.showFollowers)
        is AppRoute.SharedPostDetails -> SharedPostDetailsScreen(route.postId, allowComposition = false, allowQuote = true)
        is AppRoute.ThreadCommentsSheet -> ThreadCommentsBottomSheetScreen(route.postId)
        is AppRoute.ReportPostSheet -> ReportPostBottomSheetScreen(route.postId)
        is AppRoute.DeletePostSheet -> DeletePostBottomSheetScreen(route.postId)
        AppRoute.ProfileSettings -> ProfileSettingsScreen(accountKeys = accountSettings)
        else -> Column(Modifier.padding(16.dp)) {
            Text("This feature is not available on this platform yet.")
            TextButton(onClick = goBack) { Text("Back") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SignedInFeed(username: String, features: SignedInFeatures?, mobileAppearance: Boolean) {
    val holder = rememberStateHolder(FeedStateHolder::class)
    val unread by holder.unread.collectAsState()
    val mode by holder.mode.collectAsState()
    val refreshing by holder.refreshing.collectAsState()
    val loadingMore by holder.loadingMore.collectAsState()
    val error by holder.error.collectAsState()
    val loading = refreshing || loadingMore
    val profile by holder.profile.collectAsState()
    val stories = if (mobileAppearance) rememberStateHolder(StoriesStateHolder::class) else null
    val refreshFeed: () -> Unit = {
        holder.refresh()
        if (stories != null) {
            holder.refreshProfile()
            stories.refresh()
        }
    }
    LaunchedEffect(holder, stories) { refreshFeed() }
    Scaffold(
        topBar = {
            if (mobileAppearance) FeedToolbar(onRefresh = refreshFeed, onSearch = { holder.open(AppRoute.Search) })
        },
        bottomBar = {
            if (mobileAppearance) {
                Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                    FloatingDockNavigation(
                        selectedIndex = -1,
                        unreadNotificationCount = unread,
                        profileBadge = profile?.badge,
                        profileImageUrl = profile?.profile_image_url,
                        profileImageShape = profile?.profile_image_shape,
                        profileVideoUrl = profile?.profile_video_url,
                        onChatClick = { holder.open(AppRoute.Inbox) },
                        onPlaylistClick = { holder.open(AppRoute.PlaylistSheet) },
                        onNotificationsClick = { holder.open(AppRoute.ActivityNotification) },
                        onProfileClick = { holder.open(AppRoute.Profile()) },
                        onFabClick = { holder.open(AppRoute.CreatePostOptionsSheet()) },
                    )
                }
            }
        },
    ) { padding ->
        val layout = if (mobileAppearance) {
            Modifier.padding(padding).consumeWindowInsets(padding)
        } else {
            Modifier.safeDrawingPadding().padding(vertical = 16.dp)
        }
        PullToRefreshBox(
            isRefreshing = mobileAppearance && refreshing,
            onRefresh = refreshFeed,
            modifier = Modifier.fillMaxSize().then(layout),
        ) {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    if (stories != null) {
                        val ownStory = stories.feed.firstOrNull { it.username == username }?.story_ids?.firstOrNull()
                        StoryRow(
                            items = stories.feed.filter { it.username != username && it.story_ids.isNotEmpty() },
                            viewerProfile = profile,
                            hasActiveYourStory = ownStory != null,
                            onViewYourStory = { ownStory?.let { holder.open(AppRoute.ThreadWithStory(it)) } },
                            onCreateNewStory = { holder.open(AppRoute.ThreadWithStory()) },
                            onStoryClick = { item -> item.story_ids.firstOrNull()?.let { holder.open(AppRoute.ThreadWithStory(it)) } },
                        )
                    } else {
                        Text("SecMessage", style = MaterialTheme.typography.headlineMedium)
                        Row {
                            TextButton(onClick = { holder.open(AppRoute.Inbox) }) { Text("Messages") }
                            TextButton(onClick = { holder.open(AppRoute.Search) }, modifier = Modifier.testTag("feed_search")) { Text("Search") }
                            TextButton(onClick = { holder.open(AppRoute.ActivityNotification) }) {
                                Text(if (unread == 0) "Activity" else "Activity (${unread})")
                            }
                            TextButton(onClick = { holder.open(AppRoute.Profile()) }, modifier = Modifier.testTag("feed_account")) { Text("Account") }
                        }
                        Row {
                            TextButton(onClick = { holder.open(AppRoute.ThreadWithStory()) }) { Text("Stories") }
                            TextButton(onClick = { holder.open(AppRoute.CreatePost()) }) { Text("New post") }
                            TextButton(onClick = { holder.open(AppRoute.PostMusic()) }) { Text("New audio post") }
                        }
                        TextButton(onClick = { holder.open(AppRoute.PlaylistSheet) }) { Text("Playlist") }
                    }
                    SharedPlaybackControls()
                    if (features != null) PendingMediaControls(features, holder::refresh)
                    if (mobileAppearance) {
                        ExpressiveFeedModeTabs(selectedMode = mode, onModeSelected = holder::selectMode)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FeedMode.entries.forEach { option ->
                                FilterChip(
                                    selected = mode == option,
                                    onClick = { holder.selectMode(option) },
                                    label = { Text(option.apiValue.replaceFirstChar { it.uppercase() }) },
                                )
                            }
                        }
                    }
                }
                items(holder.posts, key = Post::id) { post ->
                    ThreadPostCard(
                        modifier = Modifier.fillMaxWidth(),
                        post = post,
                        selectedPostVote = holder.selectedVote(post.id),
                        postError = holder.voteError(post.id),
                        onOpenPostClick = { holder.open(AppRoute.SharedPostDetails(post.id)) },
                        onQuotedPostClick = { holder.open(AppRoute.SharedPostDetails(it)) },
                        onUserClick = { holder.open(AppRoute.Profile(post.author.username)) },
                        onCommentsClick = { holder.open(AppRoute.ThreadCommentsSheet(post.id)) },
                        onUpVoteClick = { holder.vote(post.id, if (holder.selectedVote(post.id) == 1L) 0 else 1) },
                        onDownVoteClick = { holder.vote(post.id, if (holder.selectedVote(post.id) == -1L) 0 else -1) },
                        onReportClick = if (post.author.username != username) ({ holder.open(AppRoute.ReportPostSheet(post.id)) }) else null,
                        onBlockUserClick = if (post.author.username != username) ({ holder.block(post.author.username) }) else null,
                        onAddTrackToPlaylistClick = holder::saveTrack,
                        onQuoteClick = { holder.open(AppRoute.CreatePostOptionsSheet(quotedPostId = post.id)) },
                        onEditPostClick = if (post.author.username == username) ({
                            val route = if (post.media.any { it.mime_type.startsWith("audio/") }) {
                                AppRoute.PostMusic(editPostId = post.id)
                            } else {
                                AppRoute.CreatePost(editPostId = post.id)
                            }
                            holder.open(route)
                        }) else null,
                        onDeletePostClick = if (post.author.username == username) ({ holder.open(AppRoute.DeletePostSheet(post.id)) }) else null,
                    )
                }
                item {
                    when {
                        loading -> CircularProgressIndicator()
                        error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                        holder.posts.isEmpty() -> Text("No posts yet.")
                    }
                    if (!loading) {
                        if (!mobileAppearance || error != null) {
                            TextButton(onClick = refreshFeed) { Text(if (error == null) "Refresh" else "Retry") }
                        }
                        if (holder.hasMore) TextButton(onClick = holder::loadMore) { Text("Load more") }
                    }
                }
            }
        }
    }
}
