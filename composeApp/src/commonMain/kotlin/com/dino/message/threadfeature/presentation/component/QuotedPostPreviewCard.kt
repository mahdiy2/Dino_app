package com.dino.message.threadfeature.presentation.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.ic_quote_post_filled
import com.dino.message.composeapp.generated.resources.quoted_post_from
import com.dino.message.composeapp.generated.resources.quoted_post_unavailable
import com.dino.message.composeapp.generated.resources.ic_music_note_filled
import com.dino.message.composeapp.generated.resources.quoted_post_includes_music
import com.dino.message.composeapp.generated.resources.quoted_post_media_count
import com.dino.message.composeapp.generated.resources.quoted_post_open_hint
import com.dino.message.composeapp.generated.resources.quoted_post_media_preview
import com.dino.message.composeapp.generated.resources.video
import com.dino.message.corefeature.presentation.component.UserBadgeIcon
import com.dino.message.corefeature.presentation.platform.SharedPlatformImage
import com.dino.message.corefeature.presentation.platform.PlatformImageOptions
import com.dino.message.corefeature.presentation.ui.dino.DinoTextStyle
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoSettings
import com.dino.message.corefeature.presentation.ui.dino.dinoTextStyle
import com.dino.message.threadfeature.domain.model.QuotedPostPreview
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape

@Composable
fun QuotedPostPreviewCard(
    quotedPostId: Long?,
    quotedPost: QuotedPostPreview?,
    modifier: Modifier = Modifier,
    onClick: ((Long) -> Unit)? = null,
    mobileDesign: Boolean = false,
) {
    val targetPostId = quotedPost?.id ?: quotedPostId
    val canOpen = targetPostId != null && onClick != null
    val colors = LocalDinoSettings.current.takeIf { mobileDesign }
    val shape = if (colors == null) MaterialTheme.shapes.extraLarge else ContinuousRoundedCornerShape(18.dp)
    val accent = colors?.accent ?: MaterialTheme.colorScheme.primary
    val foreground = colors?.text ?: MaterialTheme.colorScheme.onSurface
    val secondary = colors?.secondary ?: MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = if (colors == null) MaterialTheme.typography.labelLarge else dinoTextStyle(DinoTextStyle.Label)
    val detailStyle = if (colors == null) MaterialTheme.typography.bodySmall else dinoTextStyle(DinoTextStyle.Detail)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (targetPostId != null && onClick != null) Modifier.clickable { onClick(targetPostId) }
                else Modifier
            )
            .background(
                color = colors?.background ?: MaterialTheme.colorScheme.surfaceContainerLow,
                shape = shape
            )
            .border(
                width = 1.dp,
                color = colors?.divider ?: MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                shape = shape
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_quote_post_filled),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            if (quotedPost != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(Res.string.quoted_post_from, quotedPost.author.username),
                        style = labelStyle,
                        color = foreground,
                    )
                    UserBadgeIcon(
                        badge = quotedPost.author.badge,
                        size = 16.dp
                    )
                }
            } else {
                Text(
                    text = stringResource(Res.string.quoted_post_unavailable),
                    style = labelStyle,
                    color = foreground,
                )
            }
        }

        if (quotedPost != null) {
            val visualMedia = quotedPost.media.filterNot {
                it.mime_type.startsWith("audio/", ignoreCase = true)
            }

            if (visualMedia.isNotEmpty()) {
                CompactQuotedVisualMediaRow(
                    urls = visualMedia.map { it.url },
                    isVideo = visualMedia.map { it.mime_type.startsWith("video/", ignoreCase = true) }
                )
            }

            if (quotedPost.text.isNotBlank()) {
                Text(
                    text = quotedPost.text,
                    style = if (colors == null) MaterialTheme.typography.bodyMedium else dinoTextStyle(),
                    color = secondary,
                    maxLines = 4
                )
            }

            val hasMusic = quotedPost.media.any { it.mime_type.startsWith("audio/", ignoreCase = true) }
            val visualCount = quotedPost.media.count {
                !it.mime_type.startsWith("audio/", ignoreCase = true)
            }

            if (hasMusic) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_music_note_filled),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = stringResource(Res.string.quoted_post_includes_music),
                        style = detailStyle,
                        color = secondary,
                    )
                }
            }

            if (visualCount > 0) {
                Text(
                    text = stringResource(Res.string.quoted_post_media_count, visualCount),
                    style = detailStyle,
                    color = secondary,
                )
            }
        }

        if (canOpen) {
            Text(
                text = stringResource(Res.string.quoted_post_open_hint),
                style = if (colors == null) MaterialTheme.typography.labelSmall else detailStyle,
                color = accent,
            )
        }
    }
}

@Composable
private fun CompactQuotedVisualMediaRow(
    urls: List<String>,
    isVideo: List<Boolean>,
) {
    val visibleItems = urls.take(3)
    val remainingCount = urls.size - visibleItems.size

    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        visibleItems.forEachIndexed { index, url ->
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            ) {
                SharedPlatformImage(
                    source = url,
                    options = PlatformImageOptions(crossfade = true),
                    contentDescription = stringResource(Res.string.quoted_post_media_preview),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )

                if (isVideo.getOrNull(index) == true) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(2.dp),
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.62f)
                    ) {
                        Text(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            text = stringResource(Res.string.video),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
        }

        if (remainingCount > 0) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest
            ) {
                Text(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    text = "+$remainingCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
