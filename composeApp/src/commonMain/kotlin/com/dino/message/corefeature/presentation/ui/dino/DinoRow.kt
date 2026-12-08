package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.composeunstyled.UnstyledButton
import com.dino.message.corefeature.presentation.icons.AppIcons

@Composable
internal fun DinoRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    destructive: Boolean = false,
    enabled: Boolean = true,
    busy: Boolean = false,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    showsChevron: Boolean = true,
    rowHeight: Dp = if (subtitle == null) 52.dp else 68.dp,
    subtitleDirection: TextDirection = TextDirection.Unspecified,
    onClick: (() -> Unit)? = null,
) {
    val rowContent: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().heightIn(min = rowHeight).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.invoke()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                DinoText(title, color = if (destructive) dinoSettings.danger else dinoSettings.text)
                if (subtitle != null) BasicText(
                    subtitle,
                    style = dinoTextStyle(DinoTextStyle.Detail).copy(
                        color = dinoSettings.secondary,
                        textDirection = subtitleDirection,
                    ),
                )
            }
            if (value != null) {
                DinoText(value, Modifier.widthIn(max = 112.dp), DinoTextStyle.Detail, dinoSettings.secondary)
            }
            when {
                busy -> DinoProgress(Modifier.size(18.dp))
                trailing != null -> trailing()
                onClick != null && showsChevron -> {
                    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                    DinoIcon(AppIcons.ArrowBackIosNew, Modifier.graphicsLayer { scaleX = if (rtl) 1f else -1f })
                }
            }
        }
    }
    if (onClick == null) {
        Box(modifier.alpha(if (enabled) 1f else 0.62f)) { rowContent() }
    } else {
        val interactions = remember { MutableInteractionSource() }
        val pressed by interactions.collectIsPressedAsState()
        val focused by interactions.collectIsFocusedAsState()
        val tint by animateColorAsState(
            if (pressed || focused) dinoSettings.divider else Color.Transparent,
            animationSpec = tween(110),
            label = "settings row tint",
        )
        UnstyledButton(
            onClick = onClick,
            enabled = enabled && !busy,
            modifier = modifier.fillMaxWidth()
                .alpha(if (enabled || busy) 1f else 0.62f)
                .background(tint),
            interactionSource = interactions,
            indication = null,
            content = rowContent,
        )
    }
}
