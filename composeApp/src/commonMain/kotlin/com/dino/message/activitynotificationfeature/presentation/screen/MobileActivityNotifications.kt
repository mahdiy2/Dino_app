package com.dino.message.activitynotificationfeature.presentation.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.dino.message.activitynotificationfeature.presentation.component.MobileActivityNotificationCard
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.no_notifications_yet
import com.dino.message.composeapp.generated.resources.notifications
import com.dino.message.composeapp.generated.resources.retry
import com.dino.message.corefeature.presentation.navigation.LocalSettingsBackHistory
import com.dino.message.corefeature.presentation.ui.dino.DinoCollapsingLargeTitle
import com.dino.message.corefeature.presentation.ui.dino.DinoGlassButton
import com.dino.message.corefeature.presentation.ui.dino.dinoSettings
import com.dino.message.corefeature.presentation.ui.dino.DinoGroup
import com.dino.message.corefeature.presentation.ui.dino.DinoProgress
import com.dino.message.corefeature.presentation.ui.dino.DinoPullToRefresh
import com.dino.message.corefeature.presentation.ui.dino.DinoSettingsPage
import com.dino.message.corefeature.presentation.ui.dino.DinoStatus
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MobileActivityNotifications(
    notifications: List<ActivityNotificationRowState>,
    listState: LazyListState,
    isRefreshing: Boolean,
    isLoadingMore: Boolean,
    error: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onFollowBackClick: (Long) -> Unit,
    onNotificationClick: (Long) -> Unit,
    onToggleReplyComposer: (Long) -> Unit,
    onReplyDraftChanged: (Long, String) -> Unit,
    onSendReply: (Long) -> Unit,
) {
    val title = stringResource(Res.string.notifications)
    val bottomInset = WindowInsets.safeDrawing.exclude(WindowInsets.ime).asPaddingValues().calculateBottomPadding()
    DinoSettingsPage(
        title = title,
        listState = listState,
        onBack = onBack,
        backHistory = LocalSettingsBackHistory.current,
        compactTitleTag = "activity_notifications_compact_title",
        bottomEdgeToEdge = true,
    ) { toolbarInset, scroll ->
        Box(Modifier.fillMaxSize().imePadding()) {
            DinoPullToRefresh(isRefreshing, onRefresh, toolbarInset) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().testTag("activity_notifications_list"),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = toolbarInset + 8.dp,
                        bottom = bottomInset + 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item("title") {
                        DinoCollapsingLargeTitle(title, scroll, "activity_notifications_large_title")
                    }
                    if (notifications.isEmpty() && !isRefreshing && error == null) item("empty") {
                        DinoGroup {
                            Box(Modifier.padding(16.dp)) {
                                DinoStatus(stringResource(Res.string.no_notifications_yet))
                            }
                        }
                    }
                    items(notifications, key = { it.id }) { row ->
                        MobileActivityNotificationCard(
                            row = row,
                            onOpenProfile = { onOpenProfile(row.item.actorUsername) },
                            onNotificationClick = { onNotificationClick(row.id) },
                            onFollowBack = { onFollowBackClick(row.id) },
                            onToggleReply = { onToggleReplyComposer(row.id) },
                            onReplyDraftChanged = { onReplyDraftChanged(row.id, it) },
                            onSendReply = { onSendReply(row.id) },
                        )
                    }
                    if (error != null && !isRefreshing && !isLoadingMore) item("error") {
                        DinoGroup {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                DinoStatus(error, error = true)
                                DinoGlassButton(stringResource(Res.string.retry), onRefresh, solidBackdrop = dinoSettings.surface)
                            }
                        }
                    }
                    if (isLoadingMore) item("load_more") {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            DinoProgress()
                        }
                    }
                }
            }
        }
    }
}
