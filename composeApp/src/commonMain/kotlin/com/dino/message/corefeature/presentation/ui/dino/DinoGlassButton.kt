package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composeunstyled.UnstyledButton
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassReducedMotionPolicy
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.rememberHazeState

@Composable
internal fun rememberDinoGlassButtonBackdrop(): HazeState? = when (LocalDinoBackdropMode.current) {
    DinoBackdropMode.Masked, DinoBackdropMode.Progressive -> rememberHazeState()
    DinoBackdropMode.Opaque, DinoBackdropMode.Tinted -> null
}

@Composable
internal fun DinoGlassButton(
    label: String,
    onClick: () -> Unit,
    backdrop: HazeState? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    prominent: Boolean = false,
    destructive: Boolean = false,
    busy: Boolean = false,
    solidBackdrop: Color? = null,
) {
    val colors = dinoSettings
    val reduceMotion = dinoReduceMotion()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val interactive = enabled && !busy
    val emphasized = interactive && prominent
    val fill = when {
        emphasized && destructive -> colors.danger
        emphasized -> colors.accent
        else -> colors.surface
    }
    val ink = when {
        !enabled && !busy -> colors.secondary
        emphasized && destructive -> colors.onDanger
        emphasized -> colors.onAccent
        destructive -> colors.danger
        else -> colors.accent
    }
    val glassTint = fill.copy(alpha = if (emphasized) .90f else .48f)
    val material = if (backdrop == null) {
        val background = if (interactive && pressed) {
            if (destructive) colors.divider else fill.copy(alpha = 0.82f)
        } else fill
        val rim = if (destructive && LocalDinoBackdropMode.current != DinoBackdropMode.Opaque) {
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.38f), colors.divider, colors.divider))
        } else null
        Modifier.clip(CircleShape).background(background).then(
            if (rim == null) Modifier.border(1.dp, colors.divider, CircleShape)
            else Modifier.border(1.dp, rim, CircleShape),
        )
    } else {
        val input = remember(backdrop) {
            HazeInput.Sources(backdrop, retention = HazeSourceRetention.ClearWhenUnavailable)
        }
        val style = remember(fill, colors, emphasized, interactive) {
            GlassStyle.regular.then {
                shape(CircleShape)
                backgroundColor(colors.background)
                tint(glassTint)
                fallbackColor(fill)
                if (interactive) pressed {
                    val response = spring<Float>(dampingRatio = 0.68f, stiffness = 300f)
                    animate(response, response) {
                        lightingIntensity(0.55f)
                        scale(1.055f, 1.055f)
                    }
                }
            }
        }
        Modifier.hazeGlass(
            input, style,
            interactionSource = interaction,
            interactionReducedMotionPolicy = if (reduceMotion) GlassReducedMotionPolicy.Reduced
            else GlassReducedMotionPolicy.System,
        )
    }
    DinoPressableGlass(
        DinoGlassSpec(backdrop, CircleShape, glassTint,
            DinoGlassRole.Button, material, interactive && pressed, solidBackdrop = solidBackdrop),
        modifier.heightIn(min = 50.dp),
        reduceMotion,
    ) { buttonModifier ->
        UnstyledButton(
            onClick = onClick,
            enabled = interactive,
            modifier = buttonModifier
                .then(if (focused) Modifier.border(2.dp, ink, CircleShape) else Modifier),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            interactionSource = interaction,
            indication = null,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (busy) DinoProgress(Modifier.size(16.dp), ink)
                BasicText(label, style = dinoTextStyle(DinoTextStyle.Label).copy(color = ink, textAlign = TextAlign.Center))
            }
        }
    }
}
