package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur

import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass

@Composable
internal fun dinoToolbarControlGlass(
    haze: HazeState?,
    liquid: Boolean = true,
): DinoGlassSpec {
    val colors = dinoSettings
    val mode = LocalDinoBackdropMode.current
    if (!liquid || haze == null) {
        return DinoGlassSpec(haze, CircleShape, colors.surface.copy(alpha = .30f), DinoGlassRole.Control,
            Modifier.dinoControlGlass(haze, mode, colors, LocalDinoGlassRim.current))
    }

    val input = remember(haze) {
        HazeInput.Sources(haze, retention = HazeSourceRetention.ClearWhenUnavailable)
    }
    val style = remember(colors) {
        GlassStyle.regular.then {
            shape(CircleShape)
            backgroundColor(colors.background)
            tint(colors.surface.copy(alpha = 0.30f))
            fallbackColor(colors.surface.copy(alpha = 0.94f))
        }
    }
    return DinoGlassSpec(haze, CircleShape, colors.surface.copy(alpha = .30f), DinoGlassRole.Control,
        Modifier.hazeGlass(input = input, style = style))
}

@Composable
internal fun solidControlGlass(color: Color) =
    dinoToolbarControlGlass(null).copy(solidBackdrop = color)

@Composable
internal fun DinoToolbarBackdrop(
    haze: HazeState?,
    modifier: Modifier,
    bottomEdge: Boolean = false,
) {
    val colors = dinoSettings
    val fallback = Modifier.dinoToolbarBackdrop(haze, LocalDinoBackdropMode.current, colors, bottomEdge)
    DinoGlassSurface(
        DinoGlassSpec(
            haze, RoundedCornerShape(0.dp),
            colors.background.copy(alpha = .72f),
            if (bottomEdge) DinoGlassRole.BottomEdge else DinoGlassRole.TopEdge,
            fallback,
        ),
        modifier,
    )
}

@Composable
private fun Modifier.dinoToolbarBackdrop(
    haze: HazeState?,
    mode: DinoBackdropMode,
    colors: DinoSettingsTokens,
    bottomEdge: Boolean = false,
): Modifier = when {
    mode == DinoBackdropMode.Opaque -> background(colors.background)
    haze == null -> background(
        Brush.verticalGradient(
            0f to if (bottomEdge) Color.Transparent else colors.background,
            (if (bottomEdge) 0.4f else 0.6f) to colors.background.copy(alpha = 0.9f),
            1f to if (bottomEdge) colors.background else Color.Transparent,
        ),
    )
    else -> {
        val style = remember(mode, colors, bottomEdge) {
            HazeBlurStyle {
                backgroundColor(colors.background)
                blurRadius(if (mode == DinoBackdropMode.Progressive) 22.dp else 18.dp)
                noiseFactor(0f)
                colorEffects(listOf(HazeColorEffect.tint(colors.background.copy(alpha = 0.72f))))
                if (mode == DinoBackdropMode.Progressive) {
                    progressive(
                        HazeProgressive.verticalGradient(
                            easing = LinearEasing,
                            startIntensity = if (bottomEdge) 0f else 1f,
                            endIntensity = if (bottomEdge) 1f else 0f,
                        ),
                    )
                }
            }
        }
        then(if (mode == DinoBackdropMode.Masked) Modifier.dinoBackdropFade(bottomEdge) else Modifier)
            .hazeBlur(input = HazeInput.Sources(haze), style = style, performanceMode = HazePerformanceMode.Balanced)
    }
}

private fun Modifier.dinoBackdropFade(bottomEdge: Boolean): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
        val fade = Brush.verticalGradient(
            0f to Color.Black,
            0.52f to Color.Black,
            0.80f to Color.Black.copy(alpha = 0.66f),
            1f to Color.Transparent,
            startY = if (bottomEdge) size.height else 0f,
            endY = if (bottomEdge) 0f else size.height,
        )
        onDrawWithContent {
            drawContent()
            drawRect(fade, blendMode = BlendMode.DstIn)
        }
    }

@Composable
private fun Modifier.dinoControlGlass(
    haze: HazeState?,
    mode: DinoBackdropMode,
    colors: DinoSettingsTokens,
    rim: DinoGlassRim,
): Modifier = clip(CircleShape)
    .then(if (haze == null) {
        Modifier.background(colors.surface.copy(alpha = if (mode == DinoBackdropMode.Opaque) 1f else 0.94f))
    } else {
        val style = remember(mode, colors) {
            HazeBlurStyle {
                backgroundColor(colors.background)
                blurRadius(if (mode == DinoBackdropMode.Progressive) 14.dp else 12.dp)
                noiseFactor(0f)
                colorEffects(listOf(HazeColorEffect.tint(colors.surface.copy(alpha = 0.76f))))
            }
        }
        Modifier.hazeBlur(
            input = HazeInput.Sources(haze),
            style = style,
            performanceMode = HazePerformanceMode.Balanced,
        )
    })
    .dinoGlassRim(colors, rim)

private fun Modifier.dinoGlassRim(colors: DinoSettingsTokens, rim: DinoGlassRim) = drawWithCache {
    val dark = colors.surface.luminance() < 0.5f
    val top = Color.White.copy(alpha = if (dark) 0.30f else 0.96f)
    val side = colors.text.copy(alpha = if (dark) 0.08f else 0.09f)
    val bottom = colors.text.copy(alpha = if (dark) 0.18f else 0.20f)
    val brush = if (rim == DinoGlassRim.Uniform) {
        Brush.verticalGradient(listOf(colors.divider, colors.divider))
    } else {
        Brush.verticalGradient(0f to top, 0.32f to side, 0.68f to side, 1f to bottom)
    }
    val outerStroke = Stroke(1.dp.toPx())
    val inset = outerStroke.width / 2f
    val outerSize = Size(size.width - 2 * inset, size.height - 2 * inset)
    val outerRadius = CornerRadius(outerSize.minDimension / 2f)
    val innerStroke = Stroke(2.dp.toPx())
    val innerInset = outerStroke.width + innerStroke.width / 2f
    val innerSize = Size(size.width - 2 * innerInset, size.height - 2 * innerInset)
    val innerRadius = CornerRadius(innerSize.minDimension / 2f)

    onDrawWithContent {
        drawContent()
        if (rim == DinoGlassRim.Feathered && innerSize.minDimension > 0) {
            drawRoundRect(brush, Offset(innerInset, innerInset), innerSize, innerRadius, alpha = 0.22f, style = innerStroke)
        }
        if (outerSize.minDimension > 0) {
            drawRoundRect(brush, Offset(inset, inset), outerSize, outerRadius, style = outerStroke)
        }
    }
}
