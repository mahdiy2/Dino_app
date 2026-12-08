package com.dino.message.threadfeature.presentation.component

import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.block_user
import com.dino.message.composeapp.generated.resources.comments
import com.dino.message.composeapp.generated.resources.delete
import com.dino.message.composeapp.generated.resources.edit_post_action
import com.dino.message.composeapp.generated.resources.post_actions
import com.dino.message.composeapp.generated.resources.post_edited_label
import com.dino.message.composeapp.generated.resources.post_winner_history_label
import com.dino.message.composeapp.generated.resources.post_winner_today_label
import com.dino.message.composeapp.generated.resources.quote_post
import com.dino.message.composeapp.generated.resources.report
import com.dino.message.composeapp.generated.resources.share_post
import com.dino.message.composeapp.generated.resources.ic_commets_filled
import com.dino.message.composeapp.generated.resources.ic_dislike_filled
import com.dino.message.composeapp.generated.resources.ic_like_filled
import com.dino.message.composeapp.generated.resources.ic_quote_post_filled
import com.dino.message.composeapp.generated.resources.ic_send_filled
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.ui.theme.DPMedium
import com.dino.message.corefeature.presentation.ui.theme.DPSmall
import com.dino.message.corefeature.presentation.util.rememberSharedLayoutDirection
import com.dino.message.corefeature.presentation.util.rememberSharedTextAlign
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.Color
import com.dino.message.corefeature.presentation.util.LocalRelativeTimeFormatter
import com.dino.message.corefeature.presentation.component.UserBadgeIcon
import com.dino.message.profilefeature.presentation.component.ProfileAvatarMedia
import com.dino.message.corefeature.presentation.util.UserBadgeRole
import com.dino.message.corefeature.presentation.util.parseUserBadgeRole
import com.dino.message.threadfeature.domain.model.Post
import com.dino.message.threadfeature.domain.model.PostMedia
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.ui.dino.DinoGroupShape
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoSettings

@Composable
fun ThreadPostCard(
    modifier: Modifier = Modifier,
    post: Post,
    canDownloadMedia: Boolean = false,
    selectedPostVote: Long = 0L,
    postError: String? = null,
    showActions: Boolean = true,
    onUpVoteClick: (() -> Unit)? = null,
    onDownVoteClick: (() -> Unit)? = null,
    onCommentsClick: (() -> Unit)? = null,
    onQuoteClick: (() -> Unit)? = null,
    onShareClick: (() -> Unit)? = null,
    onQuotedPostClick: ((Long) -> Unit)? = null,
    onUserClick: (() -> Unit)? = null,
    onReportClick: (() -> Unit)? = null,
    onBlockUserClick: (() -> Unit)? = null,
    onEditPostClick: (() -> Unit)? = null,
    onDeletePostClick: (() -> Unit)? = null,
    onAddTrackToPlaylistClick: ((PostMedia) -> Unit)? = null,
    onShowTrackPlaylistAddersClick: ((PostMedia, String) -> Unit)? = null,
    onPostLongClick: ((Long) -> Unit)? = null,
    showHistoricalWinnerMarkOnProfile: Boolean = false,
    onOpenPostClick: (() -> Unit)? = null
) {
    val mobile = LocalDinoSettings.current != null && LocalPostCardMenu.current != null
    val isCurrentWinner = post.isDailyWinner
    val shouldShowHistoricalWinner = showHistoricalWinnerMarkOnProfile && !isCurrentWinner && post.wasDailyWinner
    val winnerAccent = winnerAccentColorForBadge(post.author.badge)
    val winnerBorderColor = winnerAccent.copy(alpha = if (isCurrentWinner) 0.65f else 0.42f)
    val winnerLabelContainerColor = winnerAccent.copy(alpha = 0.16f)
    val winnerLabelContentColor = winnerAccent.copy(alpha = 0.95f)
    val winnerLabelText = when {
        isCurrentWinner -> stringResource(Res.string.post_winner_today_label)
        shouldShowHistoricalWinner -> stringResource(Res.string.post_winner_history_label)
        else -> null
    }

    val postContainerModifier = if (onPostLongClick != null || onOpenPostClick != null) {
        modifier
            .clip(if (mobile) DinoGroupShape else MaterialTheme.shapes.extraLarge)
            .combinedClickable(
                onClick = { onOpenPostClick?.invoke() },
                onLongClick = onPostLongClick?.let { open -> { open(post.id) } }
            )
    } else {
        modifier
    }

    if (mobile) {
        val menuActions = buildList {
            onReportClick?.let { add(PostCardMenuAction(Res.string.report, AppIcons.WarningAmber, it)) }
            onBlockUserClick?.let { add(PostCardMenuAction(Res.string.block_user, AppIcons.Block, it, destructive = true)) }
            onEditPostClick?.let { add(PostCardMenuAction(Res.string.edit_post_action, AppIcons.Edit, it)) }
            onDeletePostClick?.let { add(PostCardMenuAction(Res.string.delete, AppIcons.Delete, it, destructive = true)) }
        }
        MobilePostCard(
            post = post,
            modifier = postContainerModifier,
            winnerBorder = winnerBorderColor.takeIf { isCurrentWinner },
            error = postError,
            header = { MobilePostCardHeader(post, winnerLabelText, winnerAccent, onUserClick, menuActions) },
            media = {
                LocalThreadPostMedia.current(
                    post, canDownloadMedia, onQuotedPostClick,
                    onAddTrackToPlaylistClick, onShowTrackPlaylistAddersClick,
                )
            },
            actions = {
                if (showActions) {
                    MobilePostCardActions(
                        selectedPostVote, onUpVoteClick, onDownVoteClick, onCommentsClick, onQuoteClick, onShareClick,
                    )
                }
            },
        )
        return
    }

    val commentsContentColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "comment"
    )
    var showPostMenu by remember { mutableStateOf(false) }
    PostContainer(
        modifier = postContainerModifier,
        borderColor = if (isCurrentWinner) winnerBorderColor else null
    ) {
        Column(
            modifier = Modifier
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessLow
                    )
                )
                .padding(DPMedium)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(DPSmall),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = if (onUserClick != null) {
                        Modifier
                            .clip(MaterialTheme.shapes.extraLarge)
                            .clickable { onUserClick() }
                    } else {
                        Modifier
                            .clip(MaterialTheme.shapes.extraLarge)
                    }
                ) {
                    PostAuthorAvatar(
                        imageUrl = post.author.profile_image_url,
                        badge = post.author.badge,
                        profileImageShape = post.author.profile_image_shape,
                        modifier = Modifier.size(46.dp)
                    )
                    Column(
                        modifier = Modifier.padding(end = DPMedium)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = post.author.name?.takeIf { it.isNotBlank() }
                                    ?: post.author.username,
                                style = MaterialTheme.typography.labelLarge
                            )
                            UserBadgeIcon(
                                badge = post.author.badge,
                                size = 16.dp
                            )
                        }
                        if (!post.author.name.isNullOrBlank()) {
                            Text(
                                text = "@${post.author.username}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (winnerLabelText != null) {
                        AssistChip(
                            onClick = {},
                            enabled = false,
                            label = {
                                Text(
                                    text = winnerLabelText,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = winnerLabelContainerColor,
                                labelColor = winnerLabelContentColor,
                                disabledContainerColor = winnerLabelContainerColor,
                                disabledLabelColor = winnerLabelContentColor
                            ),
                            border = null
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = LocalRelativeTimeFormatter.current(post.created_at),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (post.isEdited) {
                            Text(
                                text = stringResource(Res.string.post_edited_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (
                        onReportClick != null ||
                        onBlockUserClick != null ||
                        onEditPostClick != null ||
                        onDeletePostClick != null
                    ) {
                        Box {
                            IconButton(
                                onClick = { showPostMenu = true },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(
                                    imageVector = AppIcons.MoreVert,
                                    contentDescription = stringResource(Res.string.post_actions),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            DropdownMenu(
                                expanded = showPostMenu,
                                onDismissRequest = { showPostMenu = false }
                            ) {
                                if (onReportClick != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.report)) },
                                        onClick = {
                                            showPostMenu = false
                                            onReportClick()
                                        }
                                    )
                                }
                                if (onBlockUserClick != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.block_user)) },
                                        onClick = {
                                            showPostMenu = false
                                            onBlockUserClick()
                                        }
                                    )
                                }
                                if (onEditPostClick != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.edit_post_action)) },
                                        onClick = {
                                            showPostMenu = false
                                            onEditPostClick()
                                        }
                                    )
                                }
                                if (onDeletePostClick != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.delete)) },
                                        onClick = {
                                            showPostMenu = false
                                            onDeletePostClick()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }


            Spacer(modifier = Modifier.height(DPSmall))
            if (post.text.isNotBlank()) {
                CompositionLocalProvider(LocalLayoutDirection provides rememberSharedLayoutDirection(post.text)) {
                    Text(
                        modifier = Modifier.fillMaxWidth(),
                        text = post.text,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = rememberSharedTextAlign(post.text)
                    )
                }
            }

            LocalThreadPostMedia.current(
                post, canDownloadMedia, onQuotedPostClick,
                onAddTrackToPlaylistClick, onShowTrackPlaylistAddersClick,
            )

            if (showActions) {
                Spacer(modifier = Modifier.height(DPMedium))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.extraLarge)
                        .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f))
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                            shape = MaterialTheme.shapes.extraLarge
                        )
                        .padding(DPMedium),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(DPSmall),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VoteIconButton(
                            selected = selectedPostVote == 1L,
                            onClick = { onUpVoteClick?.invoke() },
                            icon = Res.drawable.ic_like_filled
                        )

                        VoteIconButton(
                            selected = selectedPostVote == (-1L),
                            onClick = { onDownVoteClick?.invoke() },
                            icon = Res.drawable.ic_dislike_filled
                        )

                        IconButton(
                            onClick = { onCommentsClick?.invoke() },
                            colors = IconButtonDefaults.iconButtonColors(
                                contentColor = commentsContentColor
                            )
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_commets_filled),
                                contentDescription = stringResource(Res.string.comments)
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onQuoteClick != null) IconButton(
                            onClick = onQuoteClick,
                            colors = IconButtonDefaults.iconButtonColors(
                                contentColor = commentsContentColor
                            )
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_quote_post_filled),
                                contentDescription = stringResource(Res.string.quote_post)
                            )
                        }
                        if (onShareClick != null) IconButton(
                            onClick = onShareClick,
                            colors = IconButtonDefaults.iconButtonColors(
                                contentColor = commentsContentColor
                            )
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_send_filled),
                                contentDescription = stringResource(Res.string.share_post)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = postError != null,
                enter = fadeIn() + expandVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessLow
                    )
                ),
                exit = fadeOut() + shrinkVertically()
            ) {
                postError?.let {
                    Spacer(modifier = Modifier.height(DPSmall))
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            modifier = Modifier.padding(DPSmall),
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PostAuthorAvatar(
    imageUrl: String?,
    badge: String?,
    profileImageShape: String?,
    modifier: Modifier = Modifier
) {
    ProfileAvatarMedia(
        modifier = modifier,
        profileImageUrl = imageUrl,
        profileVideoUrl = null,
        badge = badge,
        profileImageShape = profileImageShape
    )
}

private fun winnerAccentColorForBadge(badge: String?): Color {
    return when (parseUserBadgeRole(badge)) {
        UserBadgeRole.STAFF -> Color(0xFF111111)
        UserBadgeRole.MODERATOR -> Color(0xFF1E8E3E)
        UserBadgeRole.VERIFIED -> Color(0xFF2563EB)
        UserBadgeRole.POST_OF_THE_DAY -> Color(0xFFE07A00)
        null -> Color(0xFFB45309)
    }
}
