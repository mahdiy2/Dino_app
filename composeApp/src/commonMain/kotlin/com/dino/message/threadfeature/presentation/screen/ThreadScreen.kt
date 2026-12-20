package com.dino.message.threadfeature.presentation.screen

import com.dino.message.corefeature.data.socket.ReplyStatus
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.runtime.mutableFloatStateOf

import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.geometry.Rect
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.threadfeature.presentation.component.DinoFeedToolbar
import com.dino.message.threadfeature.presentation.component.DinoFeedDock
import com.dino.message.threadfeature.presentation.component.DinoFeedModeTabs
import com.dino.message.composeapp.generated.resources.retry
import com.dino.message.composeapp.generated.resources.view_story
import com.dino.message.composeapp.generated.resources.create

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import androidx.compose.material3.ListItemDefaults
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.thread_posts_empty
import com.dino.message.composeapp.generated.resources.following_empty_title
import com.dino.message.composeapp.generated.resources.following_empty_subtitle
import com.dino.message.composeapp.generated.resources.following_empty_no_suggestions
import com.dino.message.composeapp.generated.resources.following_suggestion_following
import com.dino.message.composeapp.generated.resources.following_suggestion_follow
import com.dino.message.composeapp.generated.resources.following_suggestion_confirm
import com.dino.message.composeapp.generated.resources.badge_type_staff
import com.dino.message.composeapp.generated.resources.badge_type_moderator
import com.dino.message.composeapp.generated.resources.badge_type_verified
import com.dino.message.composeapp.generated.resources.badge_type_post_of_day
import com.dino.message.composeapp.generated.resources.badge_type_unknown
import com.dino.message.composeapp.generated.resources.close
import com.dino.message.composeapp.generated.resources.ic_badge_features_activated
import com.dino.message.composeapp.generated.resources.badge_features_dialog_title
import com.dino.message.composeapp.generated.resources.badge_features_dialog_message
import com.dino.message.composeapp.generated.resources.badge_features_dialog_item_post_download
import com.dino.message.composeapp.generated.resources.badge_features_dialog_item_playlist_download
import com.dino.message.composeapp.generated.resources.got_it
import com.dino.message.corefeature.presentation.util.UserBadgeRole
import com.dino.message.corefeature.presentation.util.parseUserBadgeRole
import com.dino.message.corefeature.presentation.ui.theme.DPExtraLarge
import com.dino.message.corefeature.presentation.ui.theme.DPMedium
import com.dino.message.threadfeature.presentation.component.ExpressiveFeedModeTabs
import com.dino.message.threadfeature.presentation.component.FeedToolbar
import com.dino.message.threadfeature.presentation.component.FloatingDockNavigation
import com.dino.message.threadfeature.presentation.component.NowPlayingTopBarRow
import com.dino.message.threadfeature.presentation.component.StoryRow
import com.dino.message.threadfeature.presentation.component.StoryViewerOverlay
import com.dino.message.threadfeature.presentation.component.ThreadPostCard
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import com.dino.message.threadfeature.domain.model.FeedMode
import com.dino.message.threadfeature.presentation.viewmodel.FollowSuggestion
import com.dino.message.threadfeature.presentation.viewmodel.ThreadViewModel
import com.dino.message.profilefeature.presentation.component.ProfileAvatarMedia
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.domain.upload.UploadMediaCategory
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.corefeature.presentation.platform.PlatformBackHandler
import com.dino.message.threadfeature.presentation.component.StoryEditorOverlay
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ThreadScreen(
    initialStoryId: Long?,
    storyPicker: UploadMediaPicker,
    observeResume: @Composable (() -> Unit) -> Unit,
) {
    val viewModel = rememberStateHolder(ThreadViewModel::class)
    val listState = rememberLazyListState()
    val profile = viewModel.profile.value
    val canDownloadPostMedia by viewModel.viewerHasBadge.collectAsState()
    val isBadgeFeaturesDialogDismissed by viewModel.isBadgeFeaturesDialogDismissed.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val topBarHeightFallback = 64.dp + statusBarTop
    val isLoadingMore by viewModel.isLoadingMore.collectAsState()
    val postsError by viewModel.error.collectAsState()
    val unreadCount by viewModel.unreadNotificationCount.collectAsState()
    val blockFeedback by viewModel.blockFeedback.collectAsState()
    val playlistFeedback by viewModel.playlistFeedback.collectAsState()
    val playback = requireNotNull(LocalMediaPlaybackController.current)
    val playbackState by playback.playbackState.collectAsState()
    val hasNowPlaying = !playbackState.currentTrackUrl.isNullOrBlank()
    val snackbarHostState = remember { SnackbarHostState() }
    val selectedFeedMode by viewModel.selectedFeedMode.collectAsState()
    val followingSuggestions by viewModel.followingSuggestions.collectAsState()
    val followedSuggestedUsernames by viewModel.followedSuggestedUsernames.collectAsState()
    val isFollowingSuggestionsLoading by viewModel.isFollowingSuggestionsLoading.collectAsState()
    val storyFeed by viewModel.storyFeed.collectAsState()
    val storyFeedError by viewModel.storyFeedError.collectAsState()
    val activeStoryBundle by viewModel.activeStoryBundle.collectAsState()
    var replyPages by remember(viewModel) { mutableStateOf(listOf("")) }
    val replyCursor = replyPages.last()
    val savedReplies = androidx.compose.runtime.key(viewModel, replyCursor) {
        remember(viewModel, replyCursor) { viewModel.savedStoryReplies(replyCursor) }
            .collectAsState(emptyList()).value
    }
    val resolvingReplies by viewModel.resolvingReplies.collectAsState()
    var discardId by remember(viewModel, replyCursor) { mutableStateOf<String?>(null) }
    var replyNow by remember(viewModel) { mutableStateOf(viewModel.replyClockMillis()) }
    LaunchedEffect(viewModel, savedReplies) {
        while (savedReplies.isNotEmpty()) {
            replyNow = viewModel.replyClockMillis()
            kotlinx.coroutines.delay(60_000)
        }
    }
    savedReplies.firstOrNull { it.operationId == discardId }?.let { reply ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { discardId = null },
            title = { Text("Discard saved reply to story #${reply.story}?") },
            text = { Text("This removes the draft from this device. A reply already sent cannot be recalled.") },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    enabled = reply.operationId !in resolvingReplies,
                    onClick = {
                        discardId = null
                        viewModel.resolveStoryReply(reply.operationId, true)
                    }
                ) { Text("Discard") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { discardId = null }) { Text("Keep") }
            }
        )
    }
    val isStoryViewerVisible by viewModel.isStoryViewerVisible.collectAsState()
    val storyActionInFlight by viewModel.storyActionInFlight.collectAsState()
    val storyFeedback by viewModel.storyFeedback.collectAsState()
    val storyViewers by viewModel.storyViewers.collectAsState()
    val storyViewerInsightsVisible by viewModel.storyViewerInsightsVisible.collectAsState()
    val storyViewersLoading by viewModel.storyViewersLoading.collectAsState()
    val storyMentionCandidates by viewModel.storyMentionCandidates.collectAsState()
    var hasOpenedInitialStory by rememberSaveable(initialStoryId) { mutableStateOf(false) }
    var pendingStoryEditorMedia by remember { mutableStateOf<CreatePostMedia?>(null) }
    DisposableEffect(Unit) {
        onDispose { pendingStoryEditorMedia?.file?.release() }
    }

    val coroutineScope = rememberCoroutineScope()
    val refreshFromTop: () -> Unit = {
        coroutineScope.launch {
            if (viewModel.posts.isNotEmpty()) {
                listState.animateScrollToItem(0)
            }
            viewModel.refresh()
        }
    }

    var isDockVisible by remember { mutableStateOf(true) }
    val reduceMotion = dinoReduceMotion()
    val feedHaze = rememberDinoGlassButtonBackdrop()
    var storyAnchor by remember { mutableStateOf<Rect?>(null) }
    var showStoryMenu by remember { mutableStateOf(false) }
    var dockHeightPx by remember { mutableIntStateOf(0) }
    val scrollThreshold = with(LocalDensity.current) { 24.dp.roundToPx() }
    LaunchedEffect(listState, scrollThreshold) {
        var previousIndex = listState.firstVisibleItemIndex
        var previousOffset = listState.firstVisibleItemScrollOffset
        var distance = 0
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                val delta = when {
                    index > previousIndex -> scrollThreshold
                    index < previousIndex -> -scrollThreshold
                    else -> offset - previousOffset
                }
                previousIndex = index
                previousOffset = offset
                if (delta != 0) {
                    if ((delta > 0) != (distance > 0)) distance = 0
                    distance += delta
                }
                when {
                    index == 0 || distance <= -scrollThreshold -> {
                        isDockVisible = true
                        distance = 0
                    }
                    distance >= scrollThreshold -> {
                        isDockVisible = false
                        distance = 0
                    }
                }
            }
    }

    // GlasmioNavigationScrollState uses a 64 dp travel threshold and a 96 dp minimum range.
    var compactDock by rememberSaveable { mutableStateOf(false) }
    var dockTravel by remember { mutableFloatStateOf(0f) }
    var dockHint by remember { mutableFloatStateOf(0f) }
    val dockDistance = with(LocalDensity.current) { 64.dp.toPx() }
    val minimumRange = with(LocalDensity.current) { 96.dp.toPx() }
    val dockScroll = remember(listState, dockDistance, minimumRange) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || consumed.y == 0f) return Offset.Zero
                val layout = listState.layoutInfo
                val visible = layout.visibleItemsInfo
                val average = visible.map { it.size }.average()
                val estimatedRange = average * layout.totalItemsCount +
                    layout.beforeContentPadding + layout.afterContentPadding - layout.viewportSize.height
                if (!listState.canScrollBackward || estimatedRange < minimumRange || visible.isEmpty()) {
                    compactDock = false
                    dockTravel = 0f
                    dockHint = 0f
                    return Offset.Zero
                }
                val delta = -consumed.y
                if (delta * dockTravel < 0f) dockTravel = 0f
                dockTravel = (dockTravel + delta).coerceIn(-dockDistance, dockDistance)
                dockHint = if (compactDock) 0f else (dockTravel / dockDistance).coerceIn(0f, 1f)
                when {
                    dockTravel >= dockDistance -> compactDock = true
                    dockTravel <= -dockDistance -> compactDock = false
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                dockTravel = 0f
                dockHint = 0f
                return Velocity.Zero
            }
        }
    }

    LaunchedEffect(selectedFeedMode) {
        compactDock = false
        dockTravel = 0f
        dockHint = 0f
    }

    var topBarHeightPx by remember { mutableIntStateOf(0) }
    var nowPlayingHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val topBarHeight = if (topBarHeightPx > 0) {
        with(density) { topBarHeightPx.toDp() }
    } else {
        topBarHeightFallback
    }
    val dockInset = with(density) { dockHeightPx.toDp() }.takeIf { it > 0.dp } ?: 76.dp
    val navigationInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val nowPlayingHeightDp = with(density) { nowPlayingHeightPx.toDp() }
    val reservedNowPlayingHeight = if (!hasNowPlaying) 0.dp else nowPlayingHeightDp.takeIf { it > 0.dp } ?: 64.dp
    val topBarOffsetY by animateIntOffsetAsState(
        targetValue = if (isDockVisible) IntOffset.Zero
        else IntOffset(0, -with(density) { topBarHeight.roundToPx() }),
        animationSpec = if (reduceMotion) snap() else spring(),
        label = "topBarOffset"
    )
    val nowPlayingTopPadding by animateDpAsState(
        targetValue = if (isDockVisible) topBarHeight else statusBarTop,
        animationSpec = if (reduceMotion) snap() else spring(),
        label = "nowPlayingTopPadding"
    )

    LaunchedEffect(hasNowPlaying) {
        if (!hasNowPlaying) nowPlayingHeightPx = 0
    }

    LaunchedEffect(initialStoryId, hasOpenedInitialStory) {
        val storyId = initialStoryId ?: return@LaunchedEffect
        if (!hasOpenedInitialStory && storyId > 0L) {
            hasOpenedInitialStory = true
            viewModel.openStoryById(storyId)
        }
    }

    PlatformBackHandler(enabled = isStoryViewerVisible && !storyViewerInsightsVisible) {
        viewModel.closeStoryViewer()
    }

    LaunchedEffect(pendingStoryEditorMedia != null) {
        if (pendingStoryEditorMedia != null) {
            viewModel.requestStoryMentionCandidates(query = "")
        }
    }

    observeResume {
        viewModel.fetchUnreadCount()
        viewModel.refreshAfterPostIfNeeded()
    }

    LaunchedEffect(listState, viewModel.posts.size, selectedFeedMode) {
        snapshotFlow {
            val threshold = (listState.layoutInfo.totalItemsCount - 3 - (if (isLoadingMore) 1 else 0))
                .coerceAtLeast(0)
            viewModel.posts.isNotEmpty() &&
                listState.layoutInfo.visibleItemsInfo.any { it.key is Long && it.index >= threshold }
        }
            .filter { it }
            .collectLatest { viewModel.loadNextPage() }
    }

    LaunchedEffect(blockFeedback) {
        blockFeedback?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearBlockFeedback()
        }
    }

    LaunchedEffect(playlistFeedback) {
        playlistFeedback?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearPlaylistFeedback()
        }
    }

    LaunchedEffect(storyFeedback) {
        storyFeedback?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearStoryFeedback()
        }
    }

    val launchNewStoryPicker: () -> Unit = {
        storyPicker.pick(setOf(UploadMediaCategory.Image, UploadMediaCategory.Video)) { result ->
            result.onSuccess { file ->
                if (file != null) {
                    pendingStoryEditorMedia?.file?.release()
                    pendingStoryEditorMedia = CreatePostMedia(file)
                }
            }.onFailure {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(it.message ?: "Could not open the selected media.")
                }
            }
        }
    }
    val ownStory = storyFeed.firstOrNull { it.username == viewModel.viewerUsername }

    Scaffold(
        containerColor = dinoSettings.background,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState, modifier = Modifier.padding(bottom = dockInset))
        },
    ) { _ ->
        DinoGlassHost(feedHaze, Modifier.fillMaxSize().nestedScroll(dockScroll), sampled = {
            DinoPullToRefresh(isRefreshing, { viewModel.refresh() }, nowPlayingTopPadding + reservedNowPlayingHeight) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize()
                        .background(dinoSettings.background),
                    contentPadding = PaddingValues(
                        top = topBarHeight + reservedNowPlayingHeight + 8.dp,
                        bottom = dockInset + navigationInset + 8.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (replyPages.size > 1 || savedReplies.size > 20) {
                        item(key = "saved-reply-pages") {
                            Row {
                                if (replyPages.size > 1) androidx.compose.material3.TextButton(
                                    onClick = { if (replyPages.size > 1) replyPages = replyPages.dropLast(1) }
                                ) { Text("Previous replies") }
                                if (savedReplies.size > 20) androidx.compose.material3.TextButton(
                                    onClick = { if (replyPages.last() == replyCursor) replyPages += savedReplies[19].operationId }
                                ) { Text("Next replies") }
                            }
                        }
                    }
                    savedReplies.take(20).forEach { reply ->
                        item(key = "reply-${reply.operationId}") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val status = reply.status(replyNow)
                                val available = reply.operationId !in resolvingReplies
                                val label = when (status) {
                                    ReplyStatus.UNCONFIRMED -> "Unconfirmed"
                                    ReplyStatus.REJECTED -> "Rejected"
                                    ReplyStatus.MANUAL -> "Manual retry only"
                                    ReplyStatus.SAVED -> "Saved"
                                }
                                Text("$label · Story #${reply.story}", Modifier.weight(1f))
                                if (status != ReplyStatus.UNCONFIRMED) androidx.compose.material3.TextButton(
                                    enabled = available,
                                    onClick = { viewModel.resolveStoryReply(reply.operationId, false) }
                                ) { Text("Retry") }
                                androidx.compose.material3.TextButton(
                                    enabled = available,
                                    onClick = { discardId = reply.operationId }
                                ) { Text("Discard") }
                            }
                        }
                    }
                    item(key = "thread_story_row") {
                        StoryRow(
                            items = storyFeed.filter { it.username != viewModel.viewerUsername },
                            viewerProfile = profile,
                            hasActiveYourStory = ownStory?.story_ids?.isNotEmpty() == true,
                            onViewYourStory = {
                                ownStory?.let(viewModel::openStoryForUser)
                            },
                            onCreateNewStory = launchNewStoryPicker,
                            onStoryClick = viewModel::openStoryForUser,
                            onOwnStoryMenu = {
                                storyAnchor = it
                                showStoryMenu = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = DPMedium)
                        )
                    }

                    if (storyFeedError != null) {
                        item(key = "thread_story_error_banner") {
                            FeedStatusCard(storyFeedError.orEmpty(), refreshFromTop)
                        }
                    }


                    item(key = "thread_feed_mode_switcher") {
                        DinoFeedModeTabs(
                            mode = selectedFeedMode,
                            haze = feedHaze,
                            onModeSelected = viewModel::onFeedModeSelected,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = DPMedium)
                        )
                    }

                    if (postsError != null) {
                        item(key = "thread_posts_error_banner") {
                            FeedStatusCard(postsError.orEmpty(), refreshFromTop)
                        }
                    }

                    if (selectedFeedMode == FeedMode.FOLLOWERS && viewModel.posts.isEmpty() && !isRefreshing) {
                        item(key = "thread_following_empty_suggestions") {
                            FollowingSuggestionsSection(
                                suggestions = followingSuggestions,
                                followedUsernames = followedSuggestedUsernames,
                                isLoading = isFollowingSuggestionsLoading,
                                onFollowClick = viewModel::followSuggestedUser,
                                onConfirm = viewModel::confirmFollowSuggestions,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = DPMedium)
                            )
                        }
                    } else if (viewModel.posts.isEmpty()) {
                        item(key = "thread_posts_empty_state") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = DPMedium, vertical = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(Res.string.thread_posts_empty),
                                    style = dinoTextStyle(),
                                    color = dinoSettings.secondary
                                )
                            }
                        }
                    } else {
                        items(
                            items = viewModel.posts,
                            key = { it.id }
                        ) { post ->
                            ThreadPostCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = DPMedium),
                                post = post,
                                canDownloadMedia = canDownloadPostMedia,
                                selectedPostVote = viewModel.selectedPostVote(post.id),
                                postError = viewModel.postError(post.id),
                                onUpVoteClick = { viewModel.votePost(post.id, 1) },
                                onDownVoteClick = { viewModel.votePost(post.id, -1) },
                                onCommentsClick = { viewModel.openCommentsBottomSheet(post.id) },
                                onQuoteClick = { viewModel.openQuotePostOptions(post) },
                                onShareClick = { viewModel.openShareBottomSheet(post) },
                                onPostLongClick = viewModel::openQuotedPost,
                                onOpenPostClick = { viewModel.openQuotedPost(post.id) },
                                onDeletePostClick = if (post.author.username == viewModel.viewerUsername) {
                                    { viewModel.openDeletePost(post.id) }
                                } else null,
                                onQuotedPostClick = viewModel::openQuotedPost,
                                onReportClick = { viewModel.openReportBottomSheet(post.id) },
                                onBlockUserClick = if (viewModel.shouldShowBlockForAuthor(post.author.username)) {
                                    { viewModel.blockUser(post.author.username) }
                                } else {
                                    null
                                },
                                onUserClick = { viewModel.openUserProfile(post.author.username) },
                                onAddTrackToPlaylistClick = { media ->
                                    viewModel.addTrackToPlaylist(media.id)
                                },
                                onShowTrackPlaylistAddersClick = { media, trackTitle ->
                                    viewModel.openTrackPlaylistAddersDialog(media, trackTitle)
                                }
                            )
                        }
                    }

                    if (isLoadingMore) {
                        item(key = "thread_loading_more_indicator") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(DPMedium),
                                contentAlignment = Alignment.Center
                            ) {
                                DinoProgress()
                            }
                        }
                    }
                }
            }
        }) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset { topBarOffsetY }
                    .onGloballyPositioned { topBarHeightPx = it.size.height }
            ) {
                DinoFeedToolbar(feedHaze, refreshFromTop, viewModel::openSearchScreen)
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = nowPlayingTopPadding)
                    .onGloballyPositioned { nowPlayingHeightPx = it.size.height }
            ) {
                NowPlayingTopBarRow(onOpenPlaylist = viewModel::openPlaylistBottomSheetIfTrackExists, liquidGlass = true)
            }

            Box(
                Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                Box(Modifier.onGloballyPositioned { dockHeightPx = it.size.height }) {
                    DinoFeedDock(
                        haze = feedHaze,
                        compact = compactDock,
                        scrollHint = dockHint,
                        onExpand = {
                            compactDock = false
                            dockTravel = 0f
                            dockHint = 0f
                        },
                        unread = unreadCount,
                        profileBadge = profile?.badge,
                        profileImageUrl = profile?.profile_image_url,
                        profileImageShape = profile?.profile_image_shape,
                        profileVideoUrl = profile?.profile_video_url,
                        onMessages = { viewModel.navigateChat() },
                        onPlaylist = { viewModel.openPlaylistBottomSheet() },
                        onNotifications = { viewModel.openActivityNotifications() },
                        onProfile = { viewModel.openUserProfile() },
                        onCreate = { viewModel.showCreateOptionsSheet() },
                    )
                }
            }

            DinoGlassMenu(
                expanded = showStoryMenu,
                anchor = storyAnchor,
                title = stringResource(Res.string.view_story),
                haze = feedHaze,
                onDismiss = { showStoryMenu = false },
            ) {
                DinoMenuAction(stringResource(Res.string.view_story), AppIcons.PlayArrow, {
                    showStoryMenu = false
                    ownStory?.let(viewModel::openStoryForUser)
                })
                DinoMenuAction(stringResource(Res.string.create), AppIcons.Add, {
                    showStoryMenu = false
                    launchNewStoryPicker()
                })
            }

            if (isStoryViewerVisible && activeStoryBundle != null) {
                StoryViewerOverlay(
                    bundle = activeStoryBundle!!,
                    viewerUsername = viewModel.viewerUsername,
                    viewers = storyViewers,
                    isActionInFlight = storyActionInFlight,
                    showInsights = storyViewerInsightsVisible,
                    isInsightsLoading = storyViewersLoading,
                    onDismiss = viewModel::closeStoryViewer,
                    onStoryShown = viewModel::recordStoryView,
                    onLikeStory = viewModel::setStoryLike,
                    onReplyStory = viewModel::replyToActiveStory,
                    onOpenChatWithOwner = viewModel::openChatWithUser,
                    onOpenNextStoryBundle = viewModel::openNextStoryBundleOrClose,
                    onOpenPreviousStoryBundle = viewModel::openPreviousStoryBundleOrClose,
                    onDeleteStory = viewModel::deleteStory,
                    onLoadInsights = viewModel::fetchStoryViewers,
                    onDismissInsights = viewModel::dismissStoryInsights,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            pendingStoryEditorMedia?.let { draftMedia ->
                StoryEditorOverlay(
                    media = draftMedia,
                    mentionSuggestions = storyMentionCandidates,
                    onMentionQueryChanged = viewModel::requestStoryMentionCandidates,
                    onDismiss = {
                        pendingStoryEditorMedia = null
                        draftMedia.file.release()
                    },
                    onPost = { editedMedia, mentions ->
                        pendingStoryEditorMedia = null
                        if (editedMedia.file !== draftMedia.file) draftMedia.file.release()
                        viewModel.uploadStory(media = editedMedia, mentions = mentions)
                    },
                    onEditorNotice = { message ->
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar(message)
                        }
                    },
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            val shouldShowBadgeFeaturesDialog = canDownloadPostMedia &&
                !isBadgeFeaturesDialogDismissed &&
                !profile?.badge.isNullOrBlank()
            if (shouldShowBadgeFeaturesDialog) {
                BadgeFeaturesActivatedDialog(
                    badge = profile?.badge.orEmpty(),
                    backdrop = feedHaze,
                    onDismiss = viewModel::dismissBadgeFeaturesDialog
                )
            }
        }
    }

}

@Composable
private fun FeedStatusCard(message: String, onRetry: () -> Unit) {
    DinoGroup(modifier = Modifier.fillMaxWidth().padding(horizontal = DPMedium)) {
        Column(Modifier.padding(12.dp)) {
            DinoStatus(message, error = true)
            DinoButton(stringResource(Res.string.retry), onRetry)
        }
    }
}

@Composable
private fun FollowingSuggestionsSection(
    suggestions: List<FollowSuggestion>,
    followedUsernames: Set<String>,
    isLoading: Boolean,
    onFollowClick: (String) -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DinoGroup(title = stringResource(Res.string.following_empty_title), modifier = modifier) {
        DinoText(
            stringResource(Res.string.following_empty_subtitle),
            Modifier.padding(12.dp), DinoTextStyle.Detail, dinoSettings.secondary,
        )
        when {
            isLoading -> Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                DinoProgress()
            }
            suggestions.isEmpty() -> DinoText(
                stringResource(Res.string.following_empty_no_suggestions), Modifier.padding(12.dp),
            )
            else -> suggestions.forEach { suggestion ->
                val followed = suggestion.username in followedUsernames
                DinoRow(
                    title = suggestion.username,
                    subtitle = suggestion.name?.takeIf { it.isNotBlank() },
                    leading = {
                        ProfileAvatarMedia(
                            profileImageUrl = suggestion.profileImageUrl,
                            profileVideoUrl = null,
                            badge = suggestion.badge,
                            profileImageShape = suggestion.profileImageShape,
                            modifier = Modifier.size(42.dp),
                        )
                    },
                    trailing = {
                        DinoButton(
                            stringResource(if (followed) Res.string.following_suggestion_following else Res.string.following_suggestion_follow),
                            { onFollowClick(suggestion.username) },
                            enabled = !followed,
                        )
                    },
                )
            }
        }
        DinoButton(
            stringResource(Res.string.following_suggestion_confirm), onConfirm,
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            enabled = followedUsernames.isNotEmpty(), filled = true,
        )
    }
}

@Composable
private fun BadgeFeaturesActivatedDialog(
    badge: String,
    backdrop: dev.chrisbanes.haze.HazeState?,
    onDismiss: () -> Unit,
) {
    val badgeType = when (parseUserBadgeRole(badge)) {
        UserBadgeRole.STAFF -> stringResource(Res.string.badge_type_staff)
        UserBadgeRole.MODERATOR -> stringResource(Res.string.badge_type_moderator)
        UserBadgeRole.VERIFIED -> stringResource(Res.string.badge_type_verified)
        UserBadgeRole.POST_OF_THE_DAY -> stringResource(Res.string.badge_type_post_of_day)
        null -> badge.ifBlank { stringResource(Res.string.badge_type_unknown) }
    }
    DinoSettingsAlert(
        title = stringResource(Res.string.badge_features_dialog_title),
        onDismiss = onDismiss,
        actions = listOf(DinoAlertAction(stringResource(Res.string.got_it), onDismiss)),
        backdrop = backdrop,
        backedSurface = true,
    ) {
        DinoText(stringResource(Res.string.badge_features_dialog_message, badgeType))
        DinoRow(
            title = stringResource(Res.string.badge_features_dialog_item_post_download),
            leading = { DinoIcon(AppIcons.Download, tint = dinoSettings.accent) },
        )
        DinoRow(
            title = stringResource(Res.string.badge_features_dialog_item_playlist_download),
            leading = { DinoIcon(AppIcons.LibraryMusic, tint = dinoSettings.accent) },
        )
    }
}
