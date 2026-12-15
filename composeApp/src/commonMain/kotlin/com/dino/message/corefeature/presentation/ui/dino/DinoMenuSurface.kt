package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass

@Composable
internal fun DinoGlassOverlayBackdrop(
    shape: ContinuousRoundedCornerShape,
    cornerRadius: Dp,
    haze: HazeState?,
    modifier: Modifier = Modifier,
    dialog: Boolean = false,
    blurProgress: () -> Float = { 1f },
) {
    Box(modifier.clip(shape)) {
        DinoMenuMaterial(shape, haze, Modifier.matchParentSize(), luminous = true, dialog = dialog)
        if (haze != null && LocalDinoBackdropMode.current.allowsGlass() && !platformGlassAvailable(haze)) {
            Box(Modifier.matchParentSize().dinoMenuCenterBlur(haze, cornerRadius, blurProgress))
        }
    }
}

@Composable
internal fun DinoMenuMaterial(
    shape: ContinuousRoundedCornerShape,
    haze: HazeState?,
    modifier: Modifier,
    luminous: Boolean = false,
    dialog: Boolean = false,
) {
    val colors = dinoSettings
    DinoGlassSurface(
        DinoGlassSpec(
            haze, shape,
            if (luminous) colors.luminousMenuTint() else colors.surface.copy(alpha = .54f),
            if (dialog) DinoGlassRole.Dialog else DinoGlassRole.Menu,
            dinoMenuSurface(shape, haze, luminous),
        ),
        modifier,
    )
}

@Composable
private fun dinoMenuSurface(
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
                optics { copy(blurRadius = OpticalSizeValue.Fixed(4.dp)) }
                tint(colors.luminousMenuTint())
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

@Composable
private fun Modifier.dinoMenuCenterBlur(haze: HazeState, cornerRadius: Dp, progress: () -> Float): Modifier {
    val colors = dinoSettings
    val input = remember(haze) { HazeInput.Sources(haze, retention = HazeSourceRetention.ClearWhenUnavailable) }
    val style = remember(colors) {
        HazeBlurStyle {
            backgroundColor(colors.background)
            blurRadius(8.dp)
            noiseFactor(0f)
            colorEffects(listOf(HazeColorEffect.tint(colors.luminousMenuTint())))
        }
    }

    return graphicsLayer {
        alpha = progress().coerceIn(0f, 1f)
        compositingStrategy = CompositingStrategy.Offscreen
    }.drawWithCache {
        val radius = cornerRadius.toPx().coerceAtMost(size.minDimension / 2f)
        if (radius <= 0f) {
            onDrawWithContent {}
        } else {
            val rim = 5.dp.toPx().coerceAtMost(radius)
            val fade = (rim + 8.dp.toPx()).coerceAtMost(radius)
            val stops = arrayOf(rim / radius to Color.Transparent, fade / radius to Color.Black)
            val cornerStops = arrayOf(1f - fade / radius to Color.Black, 1f - rim / radius to Color.Transparent)
            val right = size.width - radius
            val bottom = size.height - radius
            val horizontalEdge = Size(right - radius, radius)
            val verticalEdge = Size(radius, bottom - radius)
            val cornerSize = Size(radius, radius)
            // Feather the straight and curved edges separately to leave the glass rim exposed.
            val edges = listOf(
                Triple(Brush.verticalGradient(*stops, startY = 0f, endY = radius), Offset(radius, 0f), horizontalEdge),
                Triple(Brush.verticalGradient(*stops, startY = size.height, endY = bottom), Offset(radius, bottom), horizontalEdge),
                Triple(Brush.horizontalGradient(*stops, startX = 0f, endX = radius), Offset(0f, radius), verticalEdge),
                Triple(Brush.horizontalGradient(*stops, startX = size.width, endX = right), Offset(right, radius), verticalEdge),
                Triple(Brush.radialGradient(*cornerStops, center = Offset(radius, radius), radius = radius), Offset.Zero, cornerSize),
                Triple(Brush.radialGradient(*cornerStops, center = Offset(right, radius), radius = radius), Offset(right, 0f), cornerSize),
                Triple(Brush.radialGradient(*cornerStops, center = Offset(radius, bottom), radius = radius), Offset(0f, bottom), cornerSize),
                Triple(Brush.radialGradient(*cornerStops, center = Offset(right, bottom), radius = radius), Offset(right, bottom), cornerSize),
            )
            onDrawWithContent {
                drawContent()
                for ((brush, position, area) in edges) {
                    drawRect(brush, topLeft = position, size = area, blendMode = BlendMode.DstIn)
                }
            }
        }
    }.hazeBlur(input = input, style = style, performanceMode = HazePerformanceMode.Balanced)
}

private fun DinoSettingsTokens.luminousMenuTint(): Color =
    surface.copy(alpha = if (surface.luminance() < 0.5f) 0.28f else 0.18f)
