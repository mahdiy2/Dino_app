package com.dino.message.threadfeature.presentation.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.post_edited_label
import com.dino.message.corefeature.presentation.component.UserBadgeIcon
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.corefeature.presentation.util.LocalRelativeTimeFormatter
import com.dino.message.profilefeature.presentation.component.ProfileAvatarMedia
import com.dino.message.threadfeature.domain.model.Post
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MobilePostCardHeader(
    post: Post,
    winnerLabel: String?,
    winnerAccent: Color,
    onAuthorClick: (() -> Unit)?,
    menuActions: List<PostCardMenuAction>,
) {
    val colors = dinoSettings
    val author = post.author
    val time = LocalRelativeTimeFormatter.current(post.created_at)
    val edited = if (post.isEdited) stringResource(Res.string.post_edited_label) else null
    val authorModifier = if (onAuthorClick == null) Modifier else Modifier.clip(RoundedCornerShape(14.dp))
        .clickable(role = Role.Button, onClick = onAuthorClick)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.weight(1f).then(authorModifier).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ProfileAvatarMedia(
                    modifier = Modifier.size(44.dp),
                    profileImageUrl = author.profile_image_url,
                    profileVideoUrl = null,
                    badge = author.badge,
                    profileImageShape = author.profile_image_shape,
                )
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        BasicText(
                            author.name?.takeIf(String::isNotBlank) ?: author.username,
                            Modifier.weight(1f, fill = false),
                            style = dinoTextStyle(DinoTextStyle.Label).copy(color = colors.text),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        UserBadgeIcon(author.badge, size = 16.dp)
                    }
                    BasicText(
                        "@${author.username}",
                        style = dinoTextStyle(DinoTextStyle.Detail).copy(
                            color = colors.secondary,
                            textDirection = TextDirection.Ltr,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    DinoText(
                        listOfNotNull(time, edited).joinToString(" · "),
                        style = DinoTextStyle.Detail,
                        color = colors.secondary,
                    )
                }
            }
            if (menuActions.isNotEmpty()) PostCardMenuButton(post.id, menuActions)
        }
        if (winnerLabel != null) {
            DinoText(
                winnerLabel,
                Modifier.background(winnerAccent.copy(alpha = 0.18f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                style = DinoTextStyle.Detail,
            )
        }
    }
}
