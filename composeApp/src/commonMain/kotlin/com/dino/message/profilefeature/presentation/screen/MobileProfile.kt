package com.dino.message.profilefeature.presentation.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.profilefeature.domain.model.Profile
import com.dino.message.profilefeature.presentation.component.MobileProfileActions
import com.dino.message.profilefeature.presentation.component.MobileProfileAvatar
import com.dino.message.profilefeature.presentation.component.MobileProfileHeader
import com.dino.message.profilefeature.presentation.component.MobileProfileStats
import com.dino.message.profilefeature.presentation.viewmodel.ProfileScreenViewModel
import com.dino.message.reportfeature.presentation.screen.LocalSafetyControls
import com.dino.message.reportfeature.presentation.screen.SafetyTarget
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MobileProfile(
    username: String?,
    profile: Profile?,
    isOwnProfile: Boolean,
    isRefreshing: Boolean,
    isActionLoading: Boolean,
    isFollowing: Boolean,
    error: String?,
    isLoadingMore: Boolean,
    canCreatePosts: Boolean,
    viewerHasBadge: Boolean,
    storyId: Long?,
    hasUnseenStory: Boolean,
    listState: LazyListState,
    snackbarHostState: SnackbarHostState,
    viewModel: ProfileScreenViewModel,
) {
    val colors = dinoSettings
    val handle = profile?.username ?: username
    val name = profile?.name?.takeIf(String::isNotBlank) ?: handle ?: stringResource(Res.string.profile)
    val image = profile?.profile_image_url?.takeIf(String::isNotBlank)
    val posts = viewModel.posts
    val safety = LocalSafetyControls.current
    val author = profile?.username
    val action = when {
        isOwnProfile -> DinoToolbarAction(
            stringResource(Res.string.settings), viewModel::openProfileSettingsScreen, Modifier.testTag("profile_settings"),
        ) { DinoIcon(AppIcons.Settings, tint = colors.accent) }
        author != null && safety?.canReport(author) == true -> DinoToolbarAction(
            stringResource(Res.string.report), { safety.report(SafetyTarget("profile", author, author)) },
            Modifier.testTag("profile_report"),
        ) { DinoIcon(AppIcons.WarningAmber, tint = colors.accent) }
        else -> null
    }

    var avatarAnchor by remember(handle) { mutableStateOf<Rect?>(null) }
    var showAvatarMenu by remember(handle) { mutableStateOf(false) }
    var showImageViewer by remember(handle) { mutableStateOf(false) }
    val viewImage = { showAvatarMenu = false; showImageViewer = true }
    val viewStory = { showAvatarMenu = false; storyId?.let(viewModel::openProfileStory); Unit }
    val avatarAction: (() -> Unit)? = when {
        image != null && storyId != null -> ({ showAvatarMenu = true })
        storyId != null -> viewStory
        image != null -> viewImage
        else -> null
    }

    var heroHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val topInset = WindowInsets.safeDrawing.getTop(density)
    val bottomInset = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    val collapseAt = with(density) { (heroHeightPx - topInset).toDp() - DinoToolbarControlSize - 35.dp }
    val enter = collapseAt.coerceAtLeast(56.dp)
    val toolbarScroll = rememberDinoSettingsHeaderScroll(listState, enter, enter - 24.dp)

    Box(Modifier.fillMaxSize()) {
        DinoToolbarScreen(
            title = name,
            onBack = viewModel::navigateUp,
            collapsingTitle = toolbarScroll,
            liquidControls = true,
            trailingAction = action,
            compactTitleTag = "profile_compact_title",
            compactTitleMaxLines = 1,
            bottomEdgeToEdge = true,
            overlay = { haze ->
                DinoGlassMenu(
                    expanded = showAvatarMenu && storyId != null && image != null,
                    anchor = avatarAnchor,
                    title = stringResource(Res.string.profile_image),
                    haze = haze,
                    onDismiss = { showAvatarMenu = false },
                    modifier = Modifier.testTag("profile_avatar_menu"),
                ) {
                    DinoMenuAction(stringResource(Res.string.view_story), AppIcons.PlayArrow, viewStory)
                    DinoMenuAction(stringResource(Res.string.profile_image), AppIcons.Image, viewImage)
                }
            },
        ) { toolbarInset ->
            DinoPullToRefresh(isRefreshing, viewModel::refresh, toolbarInset) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().testTag("profile_list"),
                    contentPadding = PaddingValues(bottom = bottomInset + 24.dp),
                ) {
                    item(key = "profile_header") {
                        MobileProfileHeader(
                            profile, name, handle?.let { "@$it" }, toolbarInset,
                            identityModifier = Modifier.onSizeChanged { heroHeightPx = it.height },
                            actions = if (profile != null && isOwnProfile) ({ backdrop ->
                                MobileProfileActions(
                                    isOwnProfile, isFollowing, isActionLoading,
                                    viewModel::openEditProfileScreen, viewModel::openReferralScreen, viewModel::toggleFollow,
                                    backdrop = backdrop,
                                )
                            }) else null,
                        ) {
                            MobileProfileAvatar(
                                profile, storyId != null, hasUnseenStory,
                                stringResource(if (image == null && storyId != null) Res.string.view_story else Res.string.profile_image),
                                { avatarAnchor = it }, avatarAction,
                            )
                        }
                    }
                    if (profile != null) item(key = "profile_details") {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (!isOwnProfile) {
                                profile.bio?.takeIf(String::isNotBlank)?.let { bio ->
                                    BasicText(bio, Modifier.fillMaxWidth(), style = dinoTextStyle().copy(
                                        color = colors.text, textAlign = TextAlign.Center,
                                    ))
                                }
                                MobileProfileActions(
                                    isOwnProfile, isFollowing, isActionLoading,
                                    viewModel::openEditProfileScreen, viewModel::openReferralScreen, viewModel::toggleFollow,
                                )
                            }
                            MobileProfileStats(profile, viewModel::openFollowersList, viewModel::openFollowingList)
                        }
                    }
                    if (error != null) item(key = "profile_error") {
                        DinoGroup(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                DinoStatus(error, error = true)
                                DinoButton(stringResource(Res.string.retry), viewModel::refresh)
                            }
                        }
                    }
                    item(key = "profile_posts_header") {
                        DinoSectionTitle(stringResource(Res.string.posts))
                    }
                    if (posts.isEmpty() && !isRefreshing && error == null) item(key = "profile_posts_empty") {
                        MobileProfilePostsEmpty(isOwnProfile && canCreatePosts, viewModel::showCreateOptionsSheet)
                    }
                    profilePostItems(posts, viewModel, isOwnProfile, canCreatePosts, viewerHasBadge)
                    if (isLoadingMore) item(key = "profile_posts_loading_more") {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { DinoProgress() }
                    }
                }
            }
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 16.dp))
        if (showImageViewer && image != null) {
            ProfileImageFullScreenDialog(image) { showImageViewer = false }
        }
    }
}

@Composable
private fun MobileProfilePostsEmpty(canCreate: Boolean, onCreate: () -> Unit) {
    val colors = dinoSettings
    DinoGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
        val backdrop = if (canCreate) rememberDinoGlassButtonBackdrop() else null
        Box {
            if (backdrop != null) {
                Box(Modifier.matchParentSize().hazeSource(backdrop).background(Brush.verticalGradient(
                    listOf(colors.surface, colors.accent.copy(alpha = 0.08f).compositeOver(colors.surface)),
                )))
            }
            Column(
                Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DinoIcon(AppIcons.Image)
                DinoText(stringResource(Res.string.no_posts_yet), style = DinoTextStyle.Label)
                if (canCreate) {
                    BasicText(stringResource(Res.string.first_post_description), style = dinoTextStyle(DinoTextStyle.Detail).copy(
                        color = colors.secondary, textAlign = TextAlign.Center,
                    ))
                    DinoGlassButton(
                        stringResource(Res.string.create_first_post), onCreate, backdrop,
                        Modifier.testTag("profile_create_first_post"), prominent = true,
                    )
                }
            }
        }
    }
}
