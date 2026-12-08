package com.dino.message.profilefeature.presentation.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.ui.dino.DinoButton
import com.dino.message.corefeature.presentation.ui.dino.DinoGlassButton
import dev.chrisbanes.haze.HazeState
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MobileProfileActions(
    isOwnProfile: Boolean,
    isFollowing: Boolean,
    busy: Boolean,
    onEdit: () -> Unit,
    onReferral: () -> Unit,
    onFollow: () -> Unit,
    backdrop: HazeState? = null,
) {
    if (isOwnProfile) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DinoGlassButton(
                stringResource(Res.string.edit_profile), onEdit, backdrop,
                Modifier.weight(1f).testTag("profile_edit"),
                enabled = !busy, prominent = true,
            )
            DinoGlassButton(
                stringResource(Res.string.referral_program_title), onReferral, backdrop,
                Modifier.weight(1f).testTag("profile_referral"),
                enabled = !busy,
            )
        }
    } else {
        DinoButton(
            stringResource(if (isFollowing) Res.string.unfollow else Res.string.follow), onFollow,
            Modifier.fillMaxWidth().testTag("profile_follow"),
            busy = busy, filled = true, shape = CircleShape,
        )
    }
}
