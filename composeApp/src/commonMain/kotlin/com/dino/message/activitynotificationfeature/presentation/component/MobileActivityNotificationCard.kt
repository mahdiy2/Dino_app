package com.dino.message.activitynotificationfeature.presentation.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.dino.message.activitynotificationfeature.presentation.screen.ActivityNotificationRowState
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.component.UserBadgeIcon
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.profilefeature.presentation.component.ProfileAvatarMedia
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MobileActivityNotificationCard(
    row: ActivityNotificationRowState,
    onOpenProfile: () -> Unit,
    onNotificationClick: () -> Unit,
    onFollowBack: () -> Unit,
    onToggleReply: () -> Unit,
    onReplyDraftChanged: (String) -> Unit,
    onSendReply: () -> Unit,
) {
    val item = row.item
    val colors = dinoSettings
    val actor = item.actorName?.takeIf(String::isNotBlank) ?: "@${item.actorUsername}"
    val unread = if (item.isRead) null else stringResource(Res.string.notification_unread)
    DinoGroup {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(48.dp)
                    .testTag("activity_notification_actor_${row.id}")
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onOpenProfile)
                    .semantics { contentDescription = actor },
                contentAlignment = Alignment.Center,
            ) {
                ProfileAvatarMedia(
                    modifier = Modifier.size(44.dp),
                    profileImageUrl = item.actorProfileImageUrl,
                    profileVideoUrl = null,
                    badge = item.actorBadge,
                    profileImageShape = item.actorProfileImageShape,
                )
                UserBadgeIcon(item.actorBadge, Modifier.align(Alignment.BottomEnd), size = 16.dp)
            }
            Column(
                modifier = Modifier.weight(1f)
                    .testTag("activity_notification_item_${row.id}")
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button, onClick = onNotificationClick)
                    .semantics { if (unread != null) stateDescription = unread }
                    .padding(vertical = 3.dp, horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    DinoText(
                        item.title,
                        modifier = Modifier.weight(1f),
                        style = if (item.isRead) DinoTextStyle.Body else DinoTextStyle.Label,
                    )
                    if (unread != null) {
                        Box(Modifier.padding(top = 8.dp).size(7.dp).background(colors.accent, CircleShape))
                    }
                }
                if (item.detailLines.isNotEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(12.dp)).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item.detailLines.forEach { detail ->
                            Column {
                                DinoText(detail.label, style = DinoTextStyle.Detail, color = colors.secondary)
                                DinoText(detail.value, style = DinoTextStyle.Detail)
                            }
                        }
                    }
                } else {
                    item.subtitle?.let { DinoText(it, style = DinoTextStyle.Detail, color = colors.secondary) }
                }
                DinoText(item.relativeTime, style = DinoTextStyle.Detail, color = colors.secondary)
            }
        }
        if (row.showFollowBackButton || row.showReplyButton) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (row.showFollowBackButton) {
                    DinoGlassButton(
                        label = stringResource(Res.string.follow_back),
                        onClick = onFollowBack,
                        solidBackdrop = dinoSettings.surface,
                        modifier = Modifier.testTag("activity_follow_back_${row.id}"),
                        busy = row.isFollowBackLoading,
                    )
                }
                if (row.showReplyButton) {
                    DinoGlassButton(
                        label = stringResource(if (row.isReplyComposerVisible) Res.string.cancel else Res.string.reply),
                        onClick = onToggleReply,
                        solidBackdrop = dinoSettings.surface,
                        modifier = Modifier.testTag("activity_reply_${row.id}"),
                        enabled = !row.isReplySending,
                    )
                    if (row.isReplyComposerVisible) {
                        MobileNotificationReply(row, onReplyDraftChanged, onSendReply)
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileNotificationReply(
    row: ActivityNotificationRowState,
    onDraftChanged: (String) -> Unit,
    onSend: () -> Unit,
) {
    val colors = dinoSettings
    val placeholder = stringResource(Res.string.notification_write_reply)
    val shape = RoundedCornerShape(16.dp)
    val relocation = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    LaunchedEffect(focused, keyboardVisible) {
        if (focused && keyboardVisible) relocation.bringIntoView()
    }

    Column(
        Modifier.fillMaxWidth().bringIntoViewRequester(relocation),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicTextField(
            value = row.replyDraft,
            onValueChange = onDraftChanged,
            modifier = Modifier.fillMaxWidth().testTag("activity_reply_input_${row.id}")
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = placeholder },
            enabled = !row.isReplySending,
            maxLines = 4,
            textStyle = dinoTextStyle().copy(color = colors.text),
            cursorBrush = SolidColor(colors.accent),
            decorationBox = { input ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .background(colors.background, shape)
                        .border(1.dp, if (focused) colors.accent else colors.divider, shape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (row.replyDraft.isEmpty()) DinoText(placeholder, color = colors.secondary)
                    input()
                }
            },
        )
        DinoGlassButton(
            label = stringResource(Res.string.send_reply),
            onClick = onSend,
            solidBackdrop = dinoSettings.surface,
            modifier = Modifier.align(Alignment.End).testTag("activity_send_reply_${row.id}"),
            enabled = row.replyDraft.isNotBlank(),
            prominent = true,
            busy = row.isReplySending,
        )
    }
}
