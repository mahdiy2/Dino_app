package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.composeunstyled.UnstyledButton

@Composable
internal fun DinoButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = false,
    destructive: Boolean = false,
    busy: Boolean = false,
    shape: Shape = RoundedCornerShape(10.dp),
) {
    val colors = dinoSettings
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val actionColor = if (destructive) colors.danger else colors.accent
    val foreground = when {
        !filled -> actionColor
        destructive -> colors.onDanger
        else -> colors.onAccent
    }
    val enhanced = LocalDinoCommentButtonFeedback.current
    val interactive = enabled && !busy
    val highlight = dinoPressFeedback(interactions, enhanced && interactive)
    val colorTarget = when {
        enhanced && interactive && (highlight || focused) && !filled -> actionColor.copy(alpha = 0.18f)

        filled -> actionColor
        pressed || focused -> colors.divider
        else -> Color.Transparent
    }
    val animatedBackground by animateColorAsState(colorTarget, if (dinoReduceMotion()) snap() else tween(100))
    UnstyledButton(
        onClick = onClick,
        enabled = enabled && !busy,
        modifier = modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .clip(shape)
            .alpha(if ((!enabled && !busy) || (filled && pressed)) 0.65f else 1f)
            .background(if (enhanced) animatedBackground else colorTarget)
            .then(if (focused && (filled || enhanced && interactive)) Modifier.border(2.dp, foreground, shape) else Modifier),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        interactionSource = interactions,
        indication = null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (busy) DinoProgress(Modifier.size(16.dp), foreground)
            DinoText(text, style = DinoTextStyle.Label, color = foreground)
        }
    }
}
