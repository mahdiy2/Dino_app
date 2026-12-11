package com.dino.message.profilefeature.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.platform.SharedPlatformImage
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.corefeature.presentation.navigation.LocalSettingsBackHistory
import com.dino.message.profilefeature.domain.model.AboutUs
import com.dino.message.profilefeature.domain.model.AboutUsLink
import com.dino.message.profilefeature.domain.model.AboutUsTeamMember
import org.jetbrains.compose.resources.stringResource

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
    val title = stringResource(Res.string.about_us)
    val list = rememberLazyListState()
    DinoSettingsPage(
        title, list, onBack, LocalSettingsBackHistory.current, onRefresh, glassBackHistory = true,
    ) { toolbarInset, headerScroll ->
        Box(Modifier.fillMaxSize()) {
            DinoPullToRefresh(refreshing = about != null && isLoading, onRefresh = onRefresh, indicatorInset = toolbarInset) {
                LazyColumn(
                    state = list,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = toolbarInset + 8.dp, bottom = 16.dp),
                ) {
                    item("settings-title") { DinoCollapsingLargeTitle(title, headerScroll, "settings_large_title") }
                    item("description") {
                        DinoGroup(modifier = Modifier.padding(vertical = 12.dp)) {
                            DinoText(
                                about?.description?.takeIf { it.isNotBlank() }
                                    ?: stringResource(Res.string.about_us_description),
                                Modifier.padding(16.dp),
                            )
                        }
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
                            DinoGroup {
                                Box(Modifier.padding(16.dp)) {
                                    DinoStatus(stringResource(Res.string.about_us_links_empty))
                                }
                            }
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
                            DinoGroup {
                                Box(Modifier.padding(16.dp)) {
                                    DinoStatus(stringResource(Res.string.about_us_team_empty))
                                }
                            }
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
