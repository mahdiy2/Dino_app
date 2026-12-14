package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.composeunstyled.UnstyledButton

@Composable
internal fun DinoMenuAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    val colors = dinoSettings
    val ink = if (destructive) colors.danger else colors.text
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val clickable = enabled && !busy
    val enhanced = LocalDinoCommentButtonFeedback.current
    val linger = dinoPressFeedback(interactions, enhanced && clickable)
    val highlight by animateColorAsState(
        targetValue = when {
            enhanced && clickable && (linger || focused) -> ink.copy(alpha = 0.19f)
            pressed && clickable -> colors.text.copy(alpha = 0.13f)
            else -> Color.Transparent
        },
        animationSpec = if (dinoReduceMotion()) snap() else tween(if (pressed) 75 else 160),
        label = "glass menu press",
    )
    UnstyledButton(
        onClick = onClick,
        enabled = clickable,
        interactionSource = interactions,
        indication = null,
        modifier = modifier.fillMaxWidth().heightIn(min = 44.dp)
            .alpha(if (clickable || busy) 1f else 0.45f)
            .clip(CircleShape)
            .background(highlight)
            .then(if (focused && clickable) Modifier.border(2.dp, colors.accent, CircleShape) else Modifier),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                if (busy) DinoProgress(Modifier.size(16.dp), ink) else DinoIcon(icon, tint = ink)
            }
            DinoText(label, Modifier.weight(1f), color = ink)
        }
    }
}
