package com.dino.message.activitynotificationfeature.presentation.mapper

import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.notification_detail_label_comment
import com.dino.message.composeapp.generated.resources.notification_detail_label_on_comment
import com.dino.message.composeapp.generated.resources.notification_detail_label_post
import com.dino.message.composeapp.generated.resources.notification_detail_label_reply
import com.dino.message.composeapp.generated.resources.notification_subtitle_milestone
import com.dino.message.composeapp.generated.resources.notification_subtitle_story_mention
import com.dino.message.composeapp.generated.resources.notification_subtitle_story_reply
import com.dino.message.composeapp.generated.resources.notification_title_comment
import com.dino.message.composeapp.generated.resources.notification_title_comment_milestone_count
import com.dino.message.composeapp.generated.resources.notification_title_comment_milestone_many
import com.dino.message.composeapp.generated.resources.notification_title_comment_reply
import com.dino.message.composeapp.generated.resources.notification_title_follow
import com.dino.message.composeapp.generated.resources.notification_title_interacted
import com.dino.message.composeapp.generated.resources.notification_title_like_milestone_count
import com.dino.message.composeapp.generated.resources.notification_title_like_milestone_many
import com.dino.message.composeapp.generated.resources.notification_title_story_mention
import com.dino.message.composeapp.generated.resources.notification_title_story_reply
import com.dino.message.composeapp.generated.resources.notification_title_unfollow
import com.dino.message.composeapp.generated.resources.notification_title_vote
import com.dino.message.composeapp.generated.resources.notification_vote_label_default
import com.dino.message.composeapp.generated.resources.notification_your_post
import org.jetbrains.compose.resources.stringResource
import com.dino.message.activitynotificationfeature.domain.model.ActivityNotification
import com.dino.message.activitynotificationfeature.presentation.component.ActivityNotificationUiItem
import com.dino.message.activitynotificationfeature.presentation.component.NotificationDetailLine
import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.StringResource

@Composable
fun ActivityNotification.toUiItem(relativeTime: String): ActivityNotificationUiItem {
    val actorName = actor.name ?: actor.username
    val postPreview = quotedPreview(extra?.post_text_preview, 40)
        ?: stringResource(Res.string.notification_your_post)
    val title = when (kind) {
        "follow" -> stringResource(Res.string.notification_title_follow, actorName)
        "unfollow" -> stringResource(Res.string.notification_title_unfollow, actorName)
        "comment" -> stringResource(Res.string.notification_title_comment, actorName, postPreview)
        "comment_reply" -> stringResource(Res.string.notification_title_comment_reply, actorName, postPreview)
        "vote" -> stringResource(
            Res.string.notification_title_vote,
            actorName,
            extra?.vote_label ?: stringResource(Res.string.notification_vote_label_default),
            postPreview,
        )
        "post_like_milestone" -> milestoneTitle(
            Res.string.notification_title_like_milestone_count,
            Res.string.notification_title_like_milestone_many,
            postPreview,
            extra?.engagement_count ?: extra?.milestone_count,
        )
        "post_comment_milestone" -> milestoneTitle(
            Res.string.notification_title_comment_milestone_count,
            Res.string.notification_title_comment_milestone_many,
            postPreview,
            extra?.engagement_count ?: extra?.milestone_count,
        )
        "announcement" -> extra?.post_text_preview ?: "DinoSocial"
        "story_mention" -> stringResource(Res.string.notification_title_story_mention, actorName)
        "story_reply" -> stringResource(Res.string.notification_title_story_reply, actorName)
        else -> stringResource(Res.string.notification_title_interacted, actorName)
    }

    return ActivityNotificationUiItem(
        actorUsername = actor.username,
        actorName = actor.name,
        actorProfileImageUrl = actor.profile_image_url,
        actorBadge = actor.badge,
        actorProfileImageShape = actor.profile_image_shape,
        isRead = is_read,
        title = title,
        detailLines = details(),
        subtitle = subtitle(),
        relativeTime = relativeTime,
    )
}

@Composable
private fun ActivityNotification.details(): List<NotificationDetailLine> = when (kind) {
    "comment" -> mutableListOf<NotificationDetailLine>().apply {
        extra?.comment_preview?.trim()?.takeIf { it.isNotBlank() }?.let {
            add(NotificationDetailLine(stringResource(Res.string.notification_detail_label_comment), truncateText(it, 100)))
        }
        extra?.post_text_preview?.trim()?.takeIf { it.isNotBlank() }?.let {
            add(NotificationDetailLine(stringResource(Res.string.notification_detail_label_post), truncateText(it, 100)))
        }
    }
    "comment_reply" -> mutableListOf<NotificationDetailLine>().apply {
        extra?.comment_preview?.trim()?.takeIf { it.isNotBlank() }?.let {
            add(NotificationDetailLine(stringResource(Res.string.notification_detail_label_reply), truncateText(it, 100)))
        }
        extra?.parent_comment_preview?.trim()?.takeIf { it.isNotBlank() }?.let {
            add(NotificationDetailLine(stringResource(Res.string.notification_detail_label_on_comment), truncateText(it, 100)))
        }
        extra?.post_text_preview?.trim()?.takeIf { it.isNotBlank() }?.let {
            add(NotificationDetailLine(stringResource(Res.string.notification_detail_label_post), truncateText(it, 100)))
        }
    }
    "story_reply" -> extra?.reply_preview?.trim()?.takeIf { it.isNotBlank() }?.let {
        listOf(NotificationDetailLine(stringResource(Res.string.notification_detail_label_reply), truncateText(it, 100)))
    } ?: emptyList()
    else -> emptyList()
}

@Composable
private fun ActivityNotification.subtitle(): String? = when (kind) {
    "announcement" -> extra?.comment_preview
    "post_like_milestone", "post_comment_milestone" -> {
        val notificationExtra = extra
        if (notificationExtra?.percent_threshold != null && notificationExtra.active_users != null) {
            stringResource(Res.string.notification_subtitle_milestone, notificationExtra.percent_threshold)
        } else null
    }
    "story_mention" -> stringResource(Res.string.notification_subtitle_story_mention)
    "story_reply" -> if (extra?.reply_preview?.trim().orEmpty().isBlank()) {
        stringResource(Res.string.notification_subtitle_story_reply)
    } else null
    else -> null
}

@Composable
private fun milestoneTitle(
    countId: StringResource,
    manyId: StringResource,
    postPreview: String,
    count: Int?,
): String = if (count != null) {
    stringResource(countId, postPreview, count)
} else {
    stringResource(manyId, postPreview)
}

private fun truncateText(value: String, maxLength: Int): String =
    if (value.length <= maxLength) value else value.take(maxLength) + "…"

private fun quotedPreview(text: String?, maxLength: Int): String? {
    val value = text?.trim().orEmpty()
    return value.takeIf { it.isNotBlank() }?.let { "\"${truncateText(it, maxLength)}\"" }
}
