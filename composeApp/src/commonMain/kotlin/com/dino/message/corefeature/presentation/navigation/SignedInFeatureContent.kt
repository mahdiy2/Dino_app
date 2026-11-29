package com.dino.message.corefeature.presentation.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.dino.message.threadfeature.presentation.component.ThreadPostCard
import com.dino.message.threadfeature.presentation.viewmodel.FeedStateHolder
import com.dino.message.threadfeature.presentation.screen.PostComposerScreen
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
    accountSettings: @Composable () -> Unit,
) {
    when (route) {
        AppRoute.Main, AppRoute.Thread -> SignedInFeed(username, features)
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
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                TextButton(onClick = { holder.open(AppRoute.CreatePost(quotedPostId = route.quotedPostId)) }) {
                    Text("New post")
                }
                TextButton(onClick = { holder.open(AppRoute.PostMusic(quotedPostId = route.quotedPostId)) }) {
                    Text("New audio post")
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

@Composable
private fun SignedInFeed(username: String, features: SignedInFeatures?) {
    val holder = rememberStateHolder(FeedStateHolder::class)
    val unread by holder.unread.collectAsState()
    val mode by holder.mode.collectAsState()
    val refreshing by holder.refreshing.collectAsState()
    val loadingMore by holder.loadingMore.collectAsState()
    val error by holder.error.collectAsState()
    val loading = refreshing || loadingMore
    LaunchedEffect(holder) { holder.refresh() }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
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
            SharedPlaybackControls()
            if (features != null) PendingMediaControls(features, holder::refresh)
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
                TextButton(onClick = holder::refresh) { Text(if (error == null) "Refresh" else "Retry") }
                if (holder.hasMore) TextButton(onClick = holder::loadMore) { Text("Load more") }
            }
        }
    }
}
