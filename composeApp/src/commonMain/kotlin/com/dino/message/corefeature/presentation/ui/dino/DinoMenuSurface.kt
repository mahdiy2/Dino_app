package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass

@Composable
internal fun dinoMenuSurface(
    shape: ContinuousRoundedCornerShape,
    haze: HazeState?,
    luminous: Boolean = false,
): Modifier {
    val colors = dinoSettings
    val mode = LocalDinoBackdropMode.current
    if (haze == null || mode == DinoBackdropMode.Tinted || mode == DinoBackdropMode.Opaque) {
        return Modifier.background(colors.surface.copy(alpha = if (mode == DinoBackdropMode.Opaque) 1f else 0.97f))
            .border(1.dp, colors.divider, shape)
    }
    val input = remember(haze) { HazeInput.Sources(haze, retention = HazeSourceRetention.ClearWhenUnavailable) }
    // Let Haze choose its blur fallback when the canvas cannot run the glass shader.
    val glassStyle = remember(shape, colors, luminous) {
        GlassStyle.regular.then {
            shape(shape)
            backgroundColor(colors.background)
            if (luminous) {
                val dark = colors.surface.luminance() < 0.5f
                optics {
                    copy(
                        blurRadius = OpticalSizeValue.Fixed(24.dp),
                        depth = OpticalSizeValue.Fixed(0.64f),
                        refractionStrength = 0.8f,
                        refractionDisplacement = 24.dp,
                        refractionFoldStrength = 0.20f,
                    )
                }
                tint(colors.surface.copy(alpha = if (dark) 0.43f else 0.28f))
                specularIntensity(0.74f)
                rimHighlight(if (dark) 0.48f else 0.82f, 1.5.dp, 0.7f)
            } else {
                optics { copy(blurRadius = OpticalSizeValue.Fixed(16.dp)) }
                tint(colors.surface.copy(alpha = 0.54f))
            }
            fallbackColor(colors.surface)
        }
    }
    return Modifier.hazeGlass(input = input, style = glassStyle)
}
