package com.dino.message.profilefeature.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.component.UserBadgeIcon
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.platform.SharedPlatformImage
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.profilefeature.domain.model.AboutUs
import com.dino.message.profilefeature.domain.model.AboutUsLink
import com.dino.message.profilefeature.domain.model.AboutUsTeamMember
import com.dino.message.profilefeature.domain.model.ProfileUserSummary
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MobileBlockList(
    users: List<ProfileUserSummary>,
    isLoading: Boolean,
    error: String?,
    actionUsername: String?,
    feedback: SnackbarHostState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onUnblock: (String) -> Unit,
    avatar: @Composable (ProfileUserSummary, Modifier) -> Unit,
) {
    DinoSettingsScreen(
        stringResource(Res.string.block_list), onBack,
        onRefresh = onRefresh,
    ) { toolbarInset ->
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = toolbarInset + 8.dp, bottom = 16.dp),
            ) {
                if (error != null) item("error") {
                    Box(Modifier.padding(bottom = 16.dp)) { DinoStatus(error, error = true) }
                }
                when {
                    isLoading -> item("loading") { CenteredProgress() }
                    users.isEmpty() -> item("empty") { DinoStatus(stringResource(Res.string.block_list_empty)) }
                    else -> itemsIndexed(users, key = { _, user -> user.id }) { index, user ->
                        DinoGroupedItem(index == 0, index == users.lastIndex) {
                            MobileBlockedUser(user, actionUsername, onUnblock, avatar)
                        }
                    }
                }
            }
            SettingsFeedback(feedback, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun MobileBlockedUser(
    user: ProfileUserSummary,
    actionUsername: String?,
    onUnblock: (String) -> Unit,
    avatar: @Composable (ProfileUserSummary, Modifier) -> Unit,
) {
    val stacked = LocalDensity.current.fontScale >= 1.4f
    val unblock: @Composable () -> Unit = {
        DinoButton(
            text = stringResource(Res.string.unblock),
            onClick = { onUnblock(user.username) },
            enabled = actionUsername == null,
            busy = actionUsername == user.username,
        )
    }
    Column(Modifier.fillMaxWidth()) {
        DinoRow(
            title = user.name?.takeIf { it.isNotBlank() } ?: user.username,
            subtitle = "@${user.username}",
            leading = {
                Box {
                    avatar(user, Modifier.size(44.dp))
                    Box(Modifier.align(Alignment.BottomEnd)) { UserBadgeIcon(user.badge, size = 14.dp) }
                }
            },
            trailing = if (stacked) null else unblock,
        )
        if (stacked) Box(Modifier.align(Alignment.End).padding(end = 8.dp, bottom = 4.dp)) { unblock() }
    }
}

@Composable
internal fun MobileAbout(
    about: AboutUs?,
    isLoading: Boolean,
    error: String?,
    feedback: SnackbarHostState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onLink: (AboutUsLink) -> Unit,
    onProfile: (String) -> Unit,
) {
    DinoSettingsScreen(
        stringResource(Res.string.about_us), onBack,
        onRefresh = onRefresh,
    ) { toolbarInset ->
        Box(Modifier.fillMaxSize()) {
            DinoPullToRefresh(refreshing = about != null && isLoading, onRefresh = onRefresh, indicatorInset = toolbarInset) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = toolbarInset + 8.dp, bottom = 16.dp),
                ) {
                    item("description") {
                        DinoText(
                            about?.description?.takeIf { it.isNotBlank() }
                                ?: stringResource(Res.string.about_us_description),
                            Modifier.padding(bottom = 24.dp),
                        )
                    }
                    if (error != null) item("error") {
                        Box(Modifier.padding(bottom = 16.dp)) {
                            DinoStatus(error, error = true)
                        }
                    }
                    if (about == null) {
                        if (isLoading) item("loading") { CenteredProgress() }
                        else item("empty") { DinoStatus(stringResource(Res.string.about_us_empty)) }
                    } else {
                        item("links_title") { DinoSectionTitle(stringResource(Res.string.about_us_links)) }
                        if (about.links.isEmpty()) item("links_empty") {
                            DinoStatus(stringResource(Res.string.about_us_links_empty))
                        }
                        itemsIndexed(about.links, key = { index, link -> "link:${link.type}:${link.title}:$index" }) { index, link ->
                            DinoGroupedItem(index == 0, index == about.links.lastIndex) {
                                DinoRow(
                                    link.title,
                                    subtitle = linkSubtitle(link),
                                    enabled = !link.isDisabled,
                                    leading = { DinoIcon(iconForLinkType(link.type), tint = dinoSettings.accent) },
                                    trailing = if (link.isDisabled) ({
                                        DinoText(
                                            stringResource(Res.string.about_us_link_disabled),
                                            Modifier.widthIn(max = 112.dp), DinoTextStyle.Detail, dinoSettings.secondary,
                                        )
                                    }) else null,
                                    onClick = { onLink(link) },
                                )
                            }
                        }
                        item("team_title") {
                            Box(Modifier.padding(top = 24.dp)) {
                                DinoSectionTitle(stringResource(Res.string.about_us_team_members))
                            }
                        }
                        if (about.teamMembers.isEmpty()) item("team_empty") {
                            DinoStatus(stringResource(Res.string.about_us_team_empty))
                        }
                        itemsIndexed(about.teamMembers, key = { _, member -> "team:${member.userId}" }) { index, member ->
                            DinoGroupedItem(index == 0, index == about.teamMembers.lastIndex) {
                                DinoRow(
                                    member.name,
                                    subtitle = member.role,
                                    leading = { AboutMemberAvatar(member) },
                                    onClick = { onProfile(member.username) },
                                )
                            }
                        }
                    }
                }
            }
            SettingsFeedback(feedback, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun AboutMemberAvatar(member: AboutUsTeamMember) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(dinoSettings.background),
        contentAlignment = Alignment.Center,
    ) {
        val url = member.profileImageUrl
        if (url.isNullOrBlank()) {
            DinoIcon(AppIcons.Person)
        } else {
            SharedPlatformImage(
                source = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                placeholder = { DinoIcon(AppIcons.Person) },
            )
        }
    }
}

@Composable
private fun CenteredProgress() {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { DinoProgress() }
}

@Composable
private fun SettingsFeedback(state: SnackbarHostState, modifier: Modifier) {
    val data = state.currentSnackbarData ?: return
    LaunchedEffect(data) {
        delay(4000)
        data.dismiss()
    }
    Box(modifier.padding(12.dp).widthIn(max = 440.dp)
        .clip(DinoGroupShape).background(dinoSettings.surface).padding(16.dp)) {
        DinoStatus(data.visuals.message)
    }
}
