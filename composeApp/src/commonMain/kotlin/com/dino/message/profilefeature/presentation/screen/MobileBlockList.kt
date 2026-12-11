package com.dino.message.profilefeature.presentation.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.component.UserBadgeIcon
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.corefeature.presentation.navigation.LocalSettingsBackHistory
import com.dino.message.profilefeature.domain.model.ProfileUserSummary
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
    val title = stringResource(Res.string.block_list)
    val list = rememberLazyListState()
    DinoSettingsPage(
        title, list, onBack, LocalSettingsBackHistory.current, onRefresh, glassBackHistory = true,
    ) { toolbarInset, headerScroll ->
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = toolbarInset + 8.dp, bottom = 16.dp),
            ) {
                item("settings-title") { DinoCollapsingLargeTitle(title, headerScroll, "settings_large_title") }
                if (error != null) item("error") {
                    Box(Modifier.padding(bottom = 16.dp)) { DinoStatus(error, error = true) }
                }
                when {
                    isLoading -> item("loading") { CenteredProgress() }
                    users.isEmpty() -> item("empty") {
                        DinoGroup(modifier = Modifier.padding(top = 12.dp)) {
                            Box(Modifier.padding(16.dp)) { DinoStatus(stringResource(Res.string.block_list_empty)) }
                        }
                    }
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
