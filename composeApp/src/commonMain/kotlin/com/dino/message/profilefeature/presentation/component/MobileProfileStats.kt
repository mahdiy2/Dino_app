package com.dino.message.profilefeature.presentation.component

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composeunstyled.UnstyledButton
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.profilefeature.domain.model.Profile
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MobileProfileStats(profile: Profile, onFollowers: () -> Unit, onFollowing: () -> Unit) {
    val stats = listOf(
        ProfileStat(stringResource(Res.string.followers), profile.followers_count, "profile_followers", onFollowers),
        ProfileStat(stringResource(Res.string.following), profile.following_count, "profile_following", onFollowing),
        ProfileStat(stringResource(Res.string.posts), profile.posts_count, "profile_post_count"),
    )
    DinoGroup {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 240.dp || LocalDensity.current.fontScale >= 1.5f) {
                Column(Modifier.fillMaxWidth()) {
                    stats.forEachIndexed { index, stat ->
                        if (index > 0) DinoDivider(Modifier.padding(horizontal = 16.dp))
                        ProfileStatCell(stat, Modifier.fillMaxWidth())
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    stats.forEachIndexed { index, stat ->
                        if (index > 0) Box(Modifier.fillMaxHeight().width(1.dp).padding(vertical = 14.dp)
                            .background(dinoSettings.divider))
                        ProfileStatCell(stat, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
    }
}

private data class ProfileStat(val label: String, val count: Long, val tag: String, val onClick: (() -> Unit)? = null)

@Composable
private fun ProfileStatCell(stat: ProfileStat, modifier: Modifier) {
    val cell = modifier.heightIn(min = 60.dp).testTag(stat.tag)
    if (stat.onClick == null) {
        Box(cell.padding(vertical = 8.dp, horizontal = 4.dp), contentAlignment = Alignment.Center) {
            ProfileStatLabel(stat)
        }
    } else {
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val focused by interaction.collectIsFocusedAsState()
        UnstyledButton(
            onClick = stat.onClick,
            modifier = if (pressed || focused) cell.background(dinoSettings.divider) else cell,
            interactionSource = interaction,
            indication = null,
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp),
        ) { ProfileStatLabel(stat) }
    }
}

@Composable
private fun ProfileStatLabel(stat: ProfileStat) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        DinoText(stat.count.toString(), style = DinoTextStyle.Title)
        BasicText(stat.label, style = dinoTextStyle(DinoTextStyle.Detail).copy(
            color = dinoSettings.secondary, textAlign = TextAlign.Center,
        ))
    }
}
