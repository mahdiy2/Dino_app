package com.dino.message.profilefeature.presentation.component

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.component.UserBadgeIcon
import com.dino.message.corefeature.presentation.ui.dino.DinoGlassButton
import com.dino.message.corefeature.presentation.ui.dino.dinoSettings
import com.dino.message.corefeature.presentation.ui.dino.DinoGroup
import com.dino.message.corefeature.presentation.ui.dino.DinoRow
import com.dino.message.corefeature.presentation.ui.dino.DinoStatus
import com.dino.message.profilefeature.domain.model.ProfileUserSummary

@Composable
internal fun MobileFollowUserCard(
    user: ProfileUserSummary,
    onOpenProfile: () -> Unit,
    actionLabel: String,
    onAction: (() -> Unit)?,
    actionEnabled: Boolean,
    actionBusy: Boolean,
    actionError: String?,
) {
    DinoGroup {
        val account: @Composable (Modifier) -> Unit = { modifier ->
            DinoRow(
                title = user.name?.takeIf(String::isNotBlank) ?: user.username,
                subtitle = "@${user.username}",
                subtitleDirection = TextDirection.Ltr,
                modifier = modifier.testTag("follow_user_${user.username}"),
                leading = {
                    Box {
                        ProfileAvatarMedia(
                            profileImageUrl = user.profile_image_url,
                            profileVideoUrl = null,
                            badge = user.badge,
                            profileImageShape = user.profile_image_shape,
                            modifier = Modifier.size(44.dp),
                        )
                        UserBadgeIcon(user.badge, Modifier.align(Alignment.BottomEnd), size = 18.dp)
                    }
                },
                showsChevron = onAction == null,
                onClick = onOpenProfile,
            )
        }
        if (onAction == null) {
            account(Modifier)
        } else {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val button: @Composable (Modifier) -> Unit = { modifier ->
                    DinoGlassButton(
                        label = actionLabel,
                        onClick = onAction,
                        solidBackdrop = dinoSettings.surface,
                        modifier = modifier.testTag("follow_action_${user.username}"),
                        enabled = actionEnabled,
                        busy = actionBusy,
                        destructive = true,
                    )
                }
                if (maxWidth < 310.dp || LocalDensity.current.fontScale >= 1.4f) {
                    Column(Modifier.fillMaxWidth()) {
                        account(Modifier)
                        button(Modifier.align(Alignment.End).padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        account(Modifier.weight(1f))
                        button(Modifier.padding(end = 12.dp).widthIn(max = 146.dp))
                    }
                }
            }
        }
        if (actionError != null) {
            Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                DinoStatus(actionError, error = true)
            }
        }
    }
}
