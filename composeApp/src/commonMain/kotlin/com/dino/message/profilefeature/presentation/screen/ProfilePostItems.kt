package com.dino.message.profilefeature.presentation.screen

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Modifier
import com.dino.message.corefeature.presentation.ui.theme.DPMedium
import com.dino.message.profilefeature.presentation.viewmodel.ProfileScreenViewModel
import com.dino.message.threadfeature.domain.model.Post
import com.dino.message.threadfeature.presentation.component.ThreadPostCard

internal fun LazyListScope.profilePostItems(
    posts: List<Post>,
    viewModel: ProfileScreenViewModel,
    isOwnProfile: Boolean,
    canCreatePosts: Boolean,
    viewerHasBadge: Boolean,
) {
    items(
        items = posts,
        key = { it.id }
    ) { post ->
        ThreadPostCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(DPMedium),
            post = post,
            canDownloadMedia = viewerHasBadge,
            selectedPostVote = viewModel.selectedPostVote(post.id),
            postError = viewModel.postError(post.id),
            onUpVoteClick = { viewModel.votePost(post.id, 1) },
            onDownVoteClick = { viewModel.votePost(post.id, -1) },
            onCommentsClick = { viewModel.openCommentsBottomSheet(post.id) },
            onQuoteClick = if (canCreatePosts) ({ viewModel.openQuotePostOptions(post) }) else null,
            onShareClick = if (canCreatePosts) ({ viewModel.openShareBottomSheet(post) }) else null,
            onPostLongClick = viewModel::openQuotedPost,
            onQuotedPostClick = viewModel::openQuotedPost,
            onReportClick = if (isOwnProfile) null else {
                { viewModel.openReportBottomSheet(post.id) }
            },
            onDeletePostClick = if (isOwnProfile) {
                { viewModel.openDeletePostBottomSheet(post.id) }
            } else {
                null
            },
            onEditPostClick = if (isOwnProfile && canCreatePosts) {
                { viewModel.openEditPostScreen(post) }
            } else {
                null
            },
            onAddTrackToPlaylistClick = { media ->
                viewModel.addTrackToPlaylist(media.id)
            },
            onShowTrackPlaylistAddersClick = { media, trackTitle ->
                viewModel.openTrackPlaylistAddersDialog(media, trackTitle)
            },
            showHistoricalWinnerMarkOnProfile = isOwnProfile
        )
    }
}
