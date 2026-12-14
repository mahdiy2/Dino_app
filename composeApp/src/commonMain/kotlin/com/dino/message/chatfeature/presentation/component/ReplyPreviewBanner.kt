package com.dino.message.chatfeature.presentation.component

import androidx.compose.material3.IconButtonDefaults
import com.dino.message.corefeature.presentation.ui.dino.dinoSettings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.ui.theme.DPMedium
import com.dino.message.corefeature.presentation.ui.theme.DPSmall
import com.dino.message.corefeature.presentation.icons.AppIcons

@Composable
fun ReplyPreviewBanner(
    senderName: String,
    previewText: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(if (LocalDinoChatStyle.current) ContinuousRoundedCornerShape(20.dp) else MaterialTheme.shapes.medium)
            .background(if (LocalDinoChatStyle.current) dinoSettings.surface else MaterialTheme.colorScheme.surfaceVariant)
            .padding(start = DPMedium, top = DPSmall, bottom = DPSmall),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(36.dp)
                .background(
                    color = if (LocalDinoChatStyle.current) dinoSettings.accent else MaterialTheme.colorScheme.primary,
                    shape = MaterialTheme.shapes.small
                )
        )

        Spacer(modifier = Modifier.width(DPMedium))

        Icon(
            imageVector = AppIcons.Reply,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(end = DPSmall)
        )

        Column(
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = senderName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (LocalDinoChatStyle.current) dinoSettings.accent else MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = previewText,
                style = MaterialTheme.typography.bodySmall,
                color = if (LocalDinoChatStyle.current) dinoSettings.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        ChatControl("Cancel reply", onDismiss, IconButtonDefaults.iconButtonColors()) {
            Icon(
                imageVector = AppIcons.Close,
                contentDescription = "Cancel reply",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
