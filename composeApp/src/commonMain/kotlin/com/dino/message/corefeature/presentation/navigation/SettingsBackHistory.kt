package com.dino.message.corefeature.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.toRoute
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.ui.dino.DinoBackHistory
import com.dino.message.corefeature.presentation.ui.dino.DinoBackHistoryItem
import org.jetbrains.compose.resources.stringResource

internal val LocalSettingsBackHistory = staticCompositionLocalOf<DinoBackHistory?> { null }

internal data class SettingsHistoryEntry(val id: String, val sessionBoundary: Boolean = false)

internal fun settingsHistoryAncestors(stack: List<SettingsHistoryEntry>, settingsId: String): List<SettingsHistoryEntry> {
    if (stack.lastOrNull()?.id != settingsId) return emptyList()
    return stack.asReversed().drop(1).takeWhile { !it.sessionBoundary }
}

internal fun settingsHistoryPopEntry(
    stack: List<SettingsHistoryEntry>,
    settingsId: String,
    targetId: String,
): Int? {
    val distance = settingsHistoryAncestors(stack, settingsId).indexOfFirst { it.id == targetId }
    // ComposeNavigator pops inclusively, so pass the screen immediately above the selected entry.
    return if (distance >= 0) stack.lastIndex - distance else null
}

@Composable
internal fun settingsBackHistory(
    navController: NavHostController,
    settingsEntry: NavBackStackEntry,
    hasModal: () -> Boolean,
): DinoBackHistory {
    val navigator = navController.navigatorProvider.getNavigator<ComposeNavigator>(settingsEntry.destination.navigatorName)
    val stack by navigator.backStack.collectAsState()
    val ancestors = settingsHistoryAncestors(stack.map { it.historyEntry() }, settingsEntry.id)
    val ancestorsById = stack.associateBy { it.id }
    val items = ancestors.mapNotNull { ancestor ->
        val entry = ancestorsById.getValue(ancestor.id)
        entry.historyTitle()?.let { DinoBackHistoryItem(ancestor.id, it) }
    }
    return DinoBackHistory(items) { targetId ->
        val latest = navigator.backStack.value
        if (!hasModal() && navController.currentBackStackEntry?.id == settingsEntry.id) {
            val index = settingsHistoryPopEntry(latest.map { it.historyEntry() }, settingsEntry.id, targetId)
            if (index != null) navigator.popBackStack(latest[index], savedState = false)
        }
    }
}

private fun NavBackStackEntry.historyEntry(): SettingsHistoryEntry = SettingsHistoryEntry(
    id,
    destination.hasRoute<AppRoute.Splash>() || destination.hasRoute<AppRoute.Login>() ||
        destination.hasRoute<AppRoute.Register>() || destination.hasRoute<AppRoute.PrivateKeyAlert>() ||
        destination.hasRoute<AppRoute.AppUpdate>(),
)

@Composable
private fun NavBackStackEntry.historyTitle(): String? = when {
    destination.hasRoute<AppRoute.Main>() || destination.hasRoute<AppRoute.Inbox>() -> stringResource(Res.string.messages)
    destination.hasRoute<AppRoute.Thread>() -> stringResource(Res.string.settings_history_feed)
    destination.hasRoute<AppRoute.ThreadWithStory>() -> stringResource(Res.string.media_submission_story)
    destination.hasRoute<AppRoute.Search>() -> stringResource(Res.string.settings_history_search)
    destination.hasRoute<AppRoute.ActivityNotification>() -> stringResource(Res.string.notifications)
    destination.hasRoute<AppRoute.Chat>() -> toRoute<AppRoute.Chat>().displayName?.takeIf(String::isNotBlank)
        ?: stringResource(Res.string.messages)
    destination.hasRoute<AppRoute.GroupChat>() -> toRoute<AppRoute.GroupChat>().groupName?.takeIf(String::isNotBlank)
        ?: stringResource(Res.string.media_submission_group)
    destination.hasRoute<AppRoute.CreateGroup>() -> stringResource(Res.string.group_create_title)
    destination.hasRoute<AppRoute.GroupMembers>() -> stringResource(
        Res.string.group_members_title,
        toRoute<AppRoute.GroupMembers>().groupName?.takeIf(String::isNotBlank) ?: stringResource(Res.string.group_fallback_name),
    )
    destination.hasRoute<AppRoute.AddGroupMembers>() -> stringResource(Res.string.group_add_members_title)
    destination.hasRoute<AppRoute.Profile>() -> toRoute<AppRoute.Profile>().username?.takeIf(String::isNotBlank)
        ?.let { "@$it" } ?: stringResource(Res.string.profile)
    destination.hasRoute<AppRoute.EditProfile>() -> stringResource(Res.string.edit_profile)
    destination.hasRoute<AppRoute.ProfileSettings>() -> stringResource(Res.string.settings)
    destination.hasRoute<AppRoute.BlockList>() -> stringResource(Res.string.block_list)
    destination.hasRoute<AppRoute.AboutUs>() -> stringResource(Res.string.about_us)
    destination.hasRoute<AppRoute.Referral>() -> stringResource(Res.string.referral_program_title)
    destination.hasRoute<AppRoute.ProfileFollowList>() -> stringResource(
        if (toRoute<AppRoute.ProfileFollowList>().showFollowers) Res.string.followers else Res.string.following,
    )
    destination.hasRoute<AppRoute.SharedPostDetails>() || destination.hasRoute<AppRoute.CreatePost>() ->
        stringResource(Res.string.post)
    destination.hasRoute<AppRoute.PostMusic>() -> stringResource(Res.string.post_music_title)
    else -> null
}
