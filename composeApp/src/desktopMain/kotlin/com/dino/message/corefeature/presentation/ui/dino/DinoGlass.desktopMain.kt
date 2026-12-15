package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.chrisbanes.haze.HazeState

@Composable internal actual fun platformGlassSource(source: HazeState): Modifier = Modifier
@Composable internal actual fun platformGlassAvailable(source: HazeState?) = false
@Composable internal actual fun PlatformGlassSurface(source: HazeState?, spec: DinoGlassSpec, modifier: Modifier) = Unit

@Composable
internal actual fun DinoGlassHost(
    source: HazeState?,
    modifier: Modifier,
    sampled: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
) = FallbackGlassHost(source, modifier, sampled, overlay)

@Composable
internal actual fun BoxScope.DinoGlassGroup(
    source: HazeState?,
    modifier: Modifier,
    content: @Composable BoxScope.() -> Unit,
) = content()

@Composable internal actual fun rememberDinoLensGlyphs(): DinoLensGlyphs? = null
