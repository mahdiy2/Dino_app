package com.dino.message.profilefeature.presentation.component

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.ui.dino.dinoReduceMotion
import com.dino.message.corefeature.presentation.ui.dino.dinoSettings
import com.dino.message.corefeature.presentation.util.resolveProfileImageShape
import com.dino.message.profilefeature.domain.model.Profile

@Composable
internal fun MobileProfileAvatar(
    profile: Profile?,
    hasStory: Boolean,
    hasUnseenStory: Boolean,
    label: String,
    onAnchor: (Rect) -> Unit,
    onClick: (() -> Unit)?,
) {
    val colors = dinoSettings
    val shape = resolveProfileImageShape(profile?.badge, profile?.profile_image_shape)
    Box(
        Modifier.size(94.dp).onGloballyPositioned { onAnchor(it.boundsInRoot()) }
            .testTag("profile_avatar")
            .clip(shape).then(if (onClick == null) Modifier else Modifier
                .semantics { contentDescription = label }
                .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick))
            .border(2.dp, when {
                hasStory && hasUnseenStory -> colors.accent
                hasStory -> colors.secondary
                else -> colors.surface
            }, shape)
            .padding(4.dp),
    ) {
        ProfileAvatarMedia(
            profileImageUrl = profile?.profile_image_url,
            profileVideoUrl = profile?.profile_video_url,
            badge = profile?.badge,
            profileImageShape = profile?.profile_image_shape,
            modifier = Modifier.size(86.dp),
            autoPlayVideo = !dinoReduceMotion(),
        )
    }
}
