package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composeunstyled.UnstyledButton
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.back
import com.dino.message.composeapp.generated.resources.refresh
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.util.sharedBackIconModifier
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import org.jetbrains.compose.resources.stringResource

enum class DinoBackdropMode { Tinted, Opaque, Masked, Progressive }

val LocalDinoBackdropMode = compositionLocalOf { DinoBackdropMode.Tinted }

internal enum class DinoGlassRim { Uniform, Directional, Feathered }

internal val LocalDinoGlassRim = staticCompositionLocalOf { DinoGlassRim.Directional }

private val ToolbarControlSize = 48.dp
private val TrayFadeHeight = 24.dp

@Composable
internal fun DinoSettingsScreen(
    title: String,
    onBack: () -> Unit,
    onRefresh: (() -> Unit)? = null,
    content: @Composable (toolbarInset: Dp) -> Unit,
) {
    val colors = dinoSettings
    val mode = LocalDinoBackdropMode.current
    val haze = when (mode) {
        DinoBackdropMode.Masked, DinoBackdropMode.Progressive -> rememberHazeState()
        else -> null
    }
    val density = LocalDensity.current
    val safeDrawing = WindowInsets.safeDrawing
    val direction = LocalLayoutDirection.current
    val toolbarSideInset = with(density) {
        maxOf(safeDrawing.getLeft(this, direction), safeDrawing.getRight(this, direction)).toDp()
    }
    val topInsets = safeDrawing.only(WindowInsetsSides.Top)
    var toolbarHeight by remember { mutableIntStateOf(0) }
    val toolbarInset = with(density) {
        if (toolbarHeight == 0) topInsets.getTop(this).toDp() + ToolbarControlSize + 12.dp
        else toolbarHeight.toDp()
    }

    Box(Modifier.fillMaxSize()) {
        // Keep the entire background in the source while the rows scroll under the status bar.
        Box(
            Modifier.fillMaxSize()
                .then(if (haze == null) Modifier else Modifier.hazeSource(haze))
                .background(colors.background)
                .windowInsetsPadding(safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
        ) {
            content(toolbarInset)
        }
        Box(
            Modifier.fillMaxWidth()
                .height(toolbarInset + if (mode == DinoBackdropMode.Opaque) 0.dp else TrayFadeHeight)
                .dinoToolbarBackdrop(haze, mode, colors),
        )
        Box(
            Modifier.fillMaxWidth()
                .onSizeChanged { toolbarHeight = it.height }
                .windowInsetsPadding(topInsets)
                .padding(horizontal = 12.dp + toolbarSideInset, vertical = 6.dp),
        ) {
            val glass = Modifier.dinoControlGlass(haze, mode, colors, LocalDinoGlassRim.current)
            DinoToolbarButton(
                stringResource(Res.string.back), onBack, Modifier.align(Alignment.CenterStart), glass,
            ) {
                DinoIcon(AppIcons.ArrowBackIosNew, sharedBackIconModifier(), colors.accent)
            }
            Box(
                Modifier.align(Alignment.Center)
                    .padding(horizontal = ToolbarControlSize + 8.dp)
                    .heightIn(min = ToolbarControlSize)
                    .then(glass)
                    .pointerInput(Unit) { detectTapGestures(onTap = {}) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    title,
                    modifier = Modifier.testTag("settings_toolbar_title").semantics { heading() },
                    style = dinoTextStyle(DinoTextStyle.Title).copy(color = colors.text, textAlign = TextAlign.Center),
                )
            }
            if (onRefresh != null) {
                DinoToolbarButton(
                    stringResource(Res.string.refresh), onRefresh, Modifier.align(Alignment.CenterEnd), glass,
                ) {
                    DinoIcon(AppIcons.Refresh, tint = colors.accent)
                }
            }
        }
    }
}

@OptIn(ExperimentalHazeApi::class)
private fun Modifier.dinoToolbarBackdrop(
    haze: HazeState?,
    mode: DinoBackdropMode,
    colors: DinoSettingsTokens,
): Modifier = when {
    mode == DinoBackdropMode.Opaque -> background(colors.background)
    haze == null -> background(
        Brush.verticalGradient(
            0f to colors.background,
            0.6f to colors.background.copy(alpha = 0.9f),
            1f to colors.background.copy(alpha = 0f),
        ),
    )
    else -> then(
        if (mode == DinoBackdropMode.Masked) Modifier.dinoBackdropFade() else Modifier,
    ).hazeEffect(haze) {
        backgroundColor = colors.background
        blurRadius = if (mode == DinoBackdropMode.Progressive) 22.dp else 18.dp
        inputScale = HazeInputScale.Fixed(0.5f)
        noiseFactor = 0f
        tints = listOf(HazeTint(colors.background.copy(alpha = 0.72f)))
        if (mode == DinoBackdropMode.Progressive) {
            progressive = HazeProgressive.verticalGradient(
                easing = LinearEasing,
                startIntensity = 1f,
                endIntensity = 0f,
            )
        }
    }
}

// Compose 1.11 wraps Skia shaders. Haze 1.7's Skia gradient path expects the older type.
private fun Modifier.dinoBackdropFade(): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
        val fade = Brush.verticalGradient(
            0f to Color.Black,
            0.52f to Color.Black,
            0.80f to Color.Black.copy(alpha = 0.66f),
            1f to Color.Transparent,
        )
        onDrawWithContent {
            drawContent()
            drawRect(fade, blendMode = BlendMode.DstIn)
        }
    }

@OptIn(ExperimentalHazeApi::class)
private fun Modifier.dinoControlGlass(
    haze: HazeState?,
    mode: DinoBackdropMode,
    colors: DinoSettingsTokens,
    rim: DinoGlassRim,
): Modifier = clip(CircleShape)
    .then(if (haze == null) {
        Modifier.background(colors.surface.copy(alpha = if (mode == DinoBackdropMode.Opaque) 1f else 0.94f))
    } else {
        Modifier.hazeEffect(haze) {
            backgroundColor = colors.background
            blurRadius = if (mode == DinoBackdropMode.Progressive) 14.dp else 12.dp
            inputScale = HazeInputScale.Fixed(0.5f)
            noiseFactor = 0f
            tints = listOf(HazeTint(colors.surface.copy(alpha = 0.76f)))
        }
    })
    .dinoGlassRim(colors, rim)

@Composable
private fun DinoToolbarButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
    glass: Modifier,
    content: @Composable () -> Unit,
) {
    val colors = dinoSettings
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val tint by animateColorAsState(
        if (pressed || focused) colors.divider else Color.Transparent,
        animationSpec = tween(110),
        label = "toolbar control tint",
    )
    UnstyledButton(
        onClick = onClick,
        modifier = modifier.size(ToolbarControlSize).then(glass)
            .background(tint)
            .semantics { contentDescription = label },
        interactionSource = interactions,
        indication = null,
        content = content,
    )
}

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
