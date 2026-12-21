package com.dino.message.chatfeature.presentation.component

import com.dino.message.corefeature.presentation.ui.dino.dinoSettings

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.LayoutDirection
import com.dino.message.corefeature.presentation.platform.PlatformImageOptions
import com.dino.message.corefeature.presentation.platform.SharedPlatformImage
import com.dino.message.corefeature.presentation.util.rememberSharedLayoutDirection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dino.message.chatfeature.domain.model.MessageDeliveryStatus
import com.dino.message.chatfeature.domain.model.MessageReaction
import com.dino.message.corefeature.presentation.ui.theme.DPMedium
import com.dino.message.corefeature.presentation.ui.theme.DPSmall
import com.dino.message.corefeature.presentation.util.decodePostShareMessage
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import com.dino.message.corefeature.presentation.icons.AppIcons

val LocalChatTextDirection = staticCompositionLocalOf<@Composable (String) -> LayoutDirection> {
    { rememberSharedLayoutDirection(it) }
}

val LocalChatVoiceBubble = staticCompositionLocalOf<@Composable (String?, Boolean) -> Unit> {
    { url, _ ->
        val uriHandler = LocalUriHandler.current
        if (url != null && (url.startsWith("https://", true) || url.startsWith("http://", true))) {
            TextButton(onClick = { uriHandler.openUri(url) }) { Text("Open audio") }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatContainer(
    text: String,
    sent: Boolean = true,
    messageType: String = "text",
    attachmentType: String? = null,
    attachmentUrl: String? = null,
    attachmentMimeType: String? = null,
    attachmentFileName: String? = null,
    deliveryStatus: MessageDeliveryStatus? = null,
    onClick: ((IntOffset, IntSize) -> Unit)? = null,
    onAttachmentClick: (() -> Unit)? = null,
    onPostShareClick: ((Long) -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    replySenderName: String? = null,
    replyPreviewText: String? = null,
) {
    val normalizedAttachmentType = attachmentType?.trim()?.lowercase()
    val isStoryReferenceAttachment =
        normalizedAttachmentType == "story_reply" || normalizedAttachmentType == "story_mention"
    val glass = LocalDinoChatStyle.current
    val bubbleShape = if (glass) MessageBubbleShape(outgoing = sent) else RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 20.dp,
        bottomStart = if (sent) 20.dp else 4.dp,
        bottomEnd = if (sent) 4.dp else 20.dp
    )
    val bubbleContainerColor = if (glass) {
        if (sent) MaterialTheme.colorScheme.primaryContainer else dinoSettings.surface
    } else if (sent) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val bubbleContentColor = if (glass) {
        if (sent) MaterialTheme.colorScheme.onPrimaryContainer else dinoSettings.text
    } else if (sent) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    Card(
        modifier = Modifier
            .animateContentSize(),
        shape = bubbleShape,
        colors = CardDefaults.cardColors(
            containerColor = bubbleContainerColor,
            contentColor = bubbleContentColor
        ),
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = if (sent) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            }
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (sent) 1.dp else 0.dp
        )
    ) {
        var bubbleOffset = IntOffset.Zero
        var bubbleSize = IntSize.Zero
        Column(
            modifier = Modifier
                .then(if (glass) Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 17.dp)
                    else Modifier.padding(horizontal = 11.dp, vertical = 9.dp))
                .widthIn(max = 280.dp)
                .animateContentSize()
                .onGloballyPositioned { coordinates ->
                    val position = coordinates.positionInRoot()
                    bubbleOffset = IntOffset(position.x.toInt(), position.y.toInt())
                    bubbleSize = coordinates.size
                }
                .combinedClickable(
                    onClick = { onClick?.invoke(bubbleOffset, bubbleSize) },
                    onLongClick = onLongClick,
                    indication = null,
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
               )
        ) {
            val postSharePayload = remember(text) { decodePostShareMessage(text) }
            val effectiveMessageType = if (messageType == "post" || postSharePayload != null) {
                "post"
            } else {
                messageType
            }
            val hasReply = !replySenderName.isNullOrBlank() && replySenderName != "null" &&
                    !replyPreviewText.isNullOrBlank() && replyPreviewText != "null"
            if (hasReply) {
                Row(
                   modifier = Modifier
                       .fillMaxWidth()
                       .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (sent) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            } else {
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.10f)
                            }
                        )
                       .border(
                            width = 1.dp,
                            color = if (sent) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            },
                            shape = RoundedCornerShape(12.dp)
                       )
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(30.dp)
                            .background(
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(3.dp)
                            )
                    )
                    Spacer(modifier = Modifier.width(DPMedium))
                    Column {
                        Text(
                            text = replySenderName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = replyPreviewText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (sent)
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                            else
                                MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }
            if (isStoryReferenceAttachment && !attachmentUrl.isNullOrBlank()) {
                StoryReferencePreviewCard(
                    mediaUrl = attachmentUrl,
                    mediaType = attachmentMimeType,
                    onClick = onAttachmentClick
                )
                Spacer(modifier = Modifier.height(6.dp))
            }
            val showStatus = sent && deliveryStatus != null
            if (effectiveMessageType == "text" && text.isNotBlank()) {
                TextWithDeliveryStatus(
                    text = text,
                    sent = sent,
                    deliveryStatus = deliveryStatus,
                )
            } else {
                when (effectiveMessageType) {
                    "image" -> ImageBubble(
                        attachmentUrl = attachmentUrl,
                        attachmentFileName = attachmentFileName,
                        text = text,
                        onClick = onAttachmentClick
                    )

                    "video" -> VideoBubble(
                        attachmentUrl = attachmentUrl,
                        attachmentFileName = attachmentFileName,
                        text = text,
                        onClick = onAttachmentClick
                    )

                    "voice" -> LocalChatVoiceBubble.current(
                        attachmentUrl,
                        sent
                    )

                    "post" -> PostShareBubble(
                        rawText = text,
                        payload = postSharePayload,
                        onClick = onPostShareClick
                    )

                    else -> {
                        if (text.isNotBlank()) {
                            CompositionLocalProvider(LocalLayoutDirection provides LocalChatTextDirection.current(text)) {
                                Text(
                                    text = text,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                }
            }
            if (sent && effectiveMessageType != "text") {
                Spacer(modifier = Modifier.height(4.dp))
                Row(modifier = Modifier.align(Alignment.End)) {
                    Box(
                        modifier = Modifier.width(14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (showStatus) {
                            DeliveryStatusIcon(deliveryStatus = deliveryStatus)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MessageReactionSummaryRow(
    reactions: List<MessageReaction>,
    sent: Boolean,
) {
    val grouped = reactions
        .groupBy { it.emoji }
        .mapValues { (_, entries) -> entries.size }
        .toList()
        .sortedByDescending { (_, count) -> count }
        .take(5)

    if (grouped.isEmpty()) return

    Row(
        modifier = Modifier,
        horizontalArrangement = if (sent) Arrangement.End else Arrangement.Start
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            grouped.forEach { (emoji, count) ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
                    tonalElevation = 1.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = emoji,
                            style = MaterialTheme.typography.labelMedium
                        )
                        if (count > 1) {
                            Text(
                                text = count.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryReferencePreviewCard(
    mediaUrl: String,
    mediaType: String?,
    onClick: (() -> Unit)?
) {
    val isVideo = mediaType?.contains("video", ignoreCase = true) == true
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(enabled = onClick != null) { onClick?.invoke() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
        ) {
            SharedPlatformImage(
                source = mediaUrl,
                options = PlatformImageOptions(crossfade = true),
                contentDescription = "Story preview",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        brush = Brush.verticalGradient(
                            0f to MaterialTheme.colorScheme.scrim.copy(alpha = 0.04f),
                            1f to MaterialTheme.colorScheme.scrim.copy(alpha = 0.42f)
                        )
                    )
            )
            if (isVideo) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(36.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.padding(8.dp),
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp),
                tonalElevation = 1.dp
            ) {
                Text(
                    text = "Story reply",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun TextWithDeliveryStatus(
    text: String,
    sent: Boolean,
    deliveryStatus: MessageDeliveryStatus?,
) {
    if (!sent) {
        CompositionLocalProvider(LocalLayoutDirection provides LocalChatTextDirection.current(text)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge
            )
        }
        return
    }

    val textDirection = LocalChatTextDirection.current(text)
    val statusReservedWidth = if (deliveryStatus != null) 22.dp else 0.dp
    CompositionLocalProvider(LocalLayoutDirection provides textDirection) {
        Box {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(end = statusReservedWidth)
            )
            if (deliveryStatus != null) {
                DeliveryStatusIcon(
                    deliveryStatus = deliveryStatus,
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            }
        }
    }
}

@Composable
private fun PostShareBubble(
    rawText: String,
    payload: com.dino.message.corefeature.presentation.util.PostSharePayload?,
    onClick: ((Long) -> Unit)?,
) {
    if (payload == null) {
        if (rawText.isNotBlank()) {
            Text(
                text = rawText,
                style = MaterialTheme.typography.bodyLarge
            )
        }
        return
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable { onClick?.invoke(payload.postId) },
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
        tonalElevation = 1.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = AppIcons.Forum,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Shared post from @${payload.authorUsername}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (payload.previewText.isNotBlank()) {
                Spacer(modifier = Modifier.height(7.dp))
                Text(
                    text = payload.previewText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Tap to open post",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.alpha(0.92f)
            )
        }
    }
}

@Composable
internal fun DeliveryStatusIcon(
    deliveryStatus: MessageDeliveryStatus,
    modifier: Modifier = Modifier
) {
    val isDelivered = deliveryStatus == MessageDeliveryStatus.DELIVERED
    val isSeen = deliveryStatus == MessageDeliveryStatus.SEEN
    val isFailed = deliveryStatus == MessageDeliveryStatus.FAILED
    Icon(
        imageVector = if (deliveryStatus == MessageDeliveryStatus.PENDING) {
            AppIcons.AccessTime
        } else if (isFailed) {
            AppIcons.ErrorOutline
        } else if (isDelivered || isSeen) {
            AppIcons.DoneAll
        } else {
            AppIcons.Done
        },
        contentDescription = if (deliveryStatus == MessageDeliveryStatus.PENDING) {
            "Sending"
        } else if (isFailed) {
            "Failed"
        } else if (isSeen) {
            "Seen"
        } else if (isDelivered) {
            "Delivered"
        } else {
            "Sent"
        },
        modifier = modifier.size(14.dp),
        tint = if (isFailed) {
            MaterialTheme.colorScheme.error
        } else if (isSeen) {
            MaterialTheme.colorScheme.primary
        } else if (isDelivered) {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
        }
    )
}

@Composable
private fun ImageBubble(
    attachmentUrl: String?,
    attachmentFileName: String?,
    text: String,
    onClick: (() -> Unit)?
) {
    if (!attachmentUrl.isNullOrBlank()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
                    shape = RoundedCornerShape(14.dp)
                )
                .clickable { onClick?.invoke() }
        ) {
            SharedPlatformImage(
                source = attachmentUrl,
                options = PlatformImageOptions(crossfade = true),
                contentDescription = attachmentFileName ?: "Image",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(208.dp),
                contentScale = ContentScale.Crop
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        brush = Brush.verticalGradient(
                            0f to MaterialTheme.colorScheme.scrim.copy(alpha = 0f),
                            1f to MaterialTheme.colorScheme.scrim.copy(alpha = 0.28f)
                        )
                    )
            )
        }
    }
    if (text.isNotBlank()) {
        Spacer(modifier = Modifier.height(DPSmall))
        CompositionLocalProvider(LocalLayoutDirection provides LocalChatTextDirection.current(text)) {
            Text(text = text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun VideoBubble(
    attachmentUrl: String?,
    attachmentFileName: String?,
    text: String,
    onClick: (() -> Unit)?
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(172.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.verticalGradient(
                    0f to MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
                    1f to MaterialTheme.colorScheme.surfaceVariant
                )
            )
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable { onClick?.invoke() },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.94f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.PlayArrow,
                    contentDescription = "Play video",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(Modifier.height(DPMedium))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = AppIcons.Videocam,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = attachmentFileName ?: "Video",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    if (text.isNotBlank()) {
        Spacer(modifier = Modifier.height(DPSmall))
        CompositionLocalProvider(LocalLayoutDirection provides LocalChatTextDirection.current(text)) {
            Text(text = text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
