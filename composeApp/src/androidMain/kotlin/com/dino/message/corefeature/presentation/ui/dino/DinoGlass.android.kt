package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCombinedBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.drawPlainBackdrop
import io.github.neoruaa.glasmio.glass.render.isRuntimeShaderSupported

// Key by the exact source already passed through Dino, including through popup compositions.
private val LocalSources = staticCompositionLocalOf<MutableMap<HazeState, LayerBackdrop>?> { null }
private val LocalPage = staticCompositionLocalOf<Pair<HazeState, LayerBackdrop>?> { null }

@Composable
fun ProvideAndroidGlass(content: @Composable () -> Unit) {
    val sources = remember { mutableStateMapOf<HazeState, LayerBackdrop>() }
    CompositionLocalProvider(LocalSources provides sources, content = content)
}

@Composable
private fun canRender() = isRuntimeShaderSupported() && LocalView.current.isHardwareAccelerated &&
    LocalDinoBackdropMode.current.allowsGlass()

@Composable
internal actual fun platformGlassSource(source: HazeState): Modifier {
    val sources = LocalSources.current ?: return Modifier
    if (!canRender()) return Modifier
    val layer = rememberLayerBackdrop()
    DisposableEffect(sources, source, layer) {
        sources[source] = layer
        onDispose { if (sources[source] === layer) sources.remove(source) }
    }
    return Modifier.glassBackdropSource(layer).trackBackdropPosition(layer)
}

@Composable
internal actual fun DinoGlassHost(
    source: HazeState?,
    modifier: Modifier,
    sampled: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
) {
    if (source == null || !canRender()) {
        FallbackGlassHost(source, modifier, sampled, overlay)
        return
    }
    GlasmioBackdropHost(
        modifier = modifier,
        sampledContent = { Box(Modifier.fillMaxSize().hazeSource(source), content = sampled) },
        overlayContent = { layer ->
            CompositionLocalProvider(LocalPage provides (source to layer)) { overlay() }
        },
    )
}

@Composable
private fun layerFor(source: HazeState) =
    LocalPage.current?.takeIf { it.first === source }?.second ?: LocalSources.current?.get(source)

@Composable
internal actual fun platformGlassAvailable(source: HazeState?) = canRender() && (source == null || layerFor(source) != null)

@Composable
internal actual fun PlatformGlassSurface(source: HazeState?, spec: DinoGlassSpec, modifier: Modifier) {
    val layer = source?.let { layerFor(it) }
    val colors = dinoSettings
    val dark = colors.surface.luminance() < 0.5f
    val role = spec.role
    if (role == DinoGlassRole.Segment || role == DinoGlassRole.DockLens) {
        ControlLens(spec, modifier, checkNotNull(layer), dark)
        return
    }
    if (role == DinoGlassRole.Dock && LocalBottomControlContact.current != null) {
        // The shared field owns both lobes, including their disconnected edges.
        val member = rememberBottomControlContactMember(
            visualBounds = { Rect(Offset.Zero, it) },
            materialPressProgress = { if (spec.pressed) 1f else 0f },
            highlight = { GlassPressHighlight(if (spec.pressed) 1f else 0f) },
        )
        Box(modifier.onGloballyPositioned { member?.updateCoordinates(it) })
        return
    }
    val modal = role == DinoGlassRole.Menu || role == DinoGlassRole.Dialog
    val backdrop = when {
        spec.solidBackdrop != null -> rememberCanvasBackdrop(spec.solidBackdrop)
        modal -> rememberCrossWindowBackdrop(checkNotNull(layer))
        else -> checkNotNull(layer)
    }
    if (role == DinoGlassRole.TopEdge || role == DinoGlassRole.BottomEdge) {
        val bottom = role == DinoGlassRole.BottomEdge
        Box(modifier.progressiveBlurBackdrop(
            backdrop, active = true, alpha = { 1f }, maxRadius = 22.dp, bottomEdge = bottom,
        ).drawBehind {
            val tint = spec.tint
            drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(
                if (bottom) listOf(Color.Transparent, tint) else listOf(tint, Color.Transparent),
            ))
        })
        return
    }
    WithDinoPalette {
        GlassSurface(
            modifier = modifier,
            backdrop = backdrop,
            shape = spec.shape,
            material = if (modal) NavigationGlassMaterial.RegularMedium else NavigationGlassMaterial.RegularSmall,
            refractionHeight = if (role == DinoGlassRole.Dock) 14.dp else androidx.compose.ui.unit.Dp.Unspecified,
            refractionAmount = if (role == DinoGlassRole.Dock) 22.dp else androidx.compose.ui.unit.Dp.Unspecified,
            opticalHighlightBoost = if (spec.pressed) .4f else 0f,
            preserveBackdropColors = true,
        ) {
            Box(Modifier.fillMaxSize().clip(spec.shape).drawBehind { drawRect(spec.tint) })
        }
    }
}

@Composable
internal actual fun BoxScope.DinoGlassGroup(
    source: HazeState?,
    modifier: Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val page = source?.let { layerFor(it) }
    if (page == null || !canRender()) {
        content()
        return
    }
    WithDinoPalette {
        BottomNavigationContact(page, Modifier.matchParentSize()) {
            Box(Modifier.fillMaxSize(), content = content)
        }
    }
}

@Composable
private fun WithDinoPalette(content: @Composable () -> Unit) {
    val colors = dinoSettings
    val dark = colors.surface.luminance() < .5f
    val palette = remember(colors) {
        defaultGlassColors(dark, colors.accent).copy(
            container = colors.surface, groupedBackground = colors.background,
            content = colors.text, secondaryContent = colors.secondary,
            separator = colors.divider, destructive = colors.danger,
        )
    }
    CompositionLocalProvider(LocalGlassColors provides palette, content = content)
}

private class AndroidGlyphs(val layer: LayerBackdrop) : DinoLensGlyphs {
    override val modifier = Modifier.layerBackdrop(layer, reuseContent = true)
}

@Composable
internal actual fun rememberDinoLensGlyphs(): DinoLensGlyphs? {
    if (!canRender()) return null
    val layer = rememberLayerBackdrop()
    return remember(layer) { AndroidGlyphs(layer) }
}

// Adapted from Glasmio GlassControls.kt and GlassBottomBar.kt (Apache-2.0).
// The same Compose row is both the visible foreground and the transparent lens input.
@Composable
private fun ControlLens(spec: DinoGlassSpec, modifier: Modifier, layer: LayerBackdrop, dark: Boolean) {
    val segment = spec.role == DinoGlassRole.Segment
    val resting = if (dark) Color(0xFF636366) else Color.White
    if (spec.lift <= .0001f) {
        if (segment) Box(modifier.background(resting, CircleShape))
        return
    }
    val glyphs = (spec.glyphs as? AndroidGlyphs)?.layer
    val contact = LocalBottomControlContact.current
    val source = if (segment) {
        rememberCombinedBackdrop(rememberCanvasBackdrop(dinoSettings.background), layer)
    } else if (contact != null) {
        rememberCombinedBackdrop(layer, contact.materialBackdrop)
    } else layer
    Box(modifier.zIndex(1f).layout { measurable, constraints ->
        // Enlarge the optical pass only. Hit bounds and sibling layout stay stationary.
        val dx = ((if (segment) 24.dp else 16.dp) * spec.lift).roundToPx()
        val dy = (16.dp * spec.lift).roundToPx()
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val lens = measurable.measure(Constraints.fixed(width + dx, height + dy))
        layout(width, height) { lens.place(-dx / 2, -dy / 2) }
    // A translucent layer clips to its own bounds. Fade the expanded lens, never its cell.
    }.graphicsLayer { alpha = spec.lensAlpha }.drawPlainBackdrop(
        backdrop = source,
        shape = { CircleShape },
        effects = {
            nativeControlLens(
                style = if (segment) NativeControlLensStyle.SegmentedIndicator else NativeControlLensStyle.TabBarIndicator,
                liftProgress = spec.lift,
                isDark = dark,
                liftedContent = glyphs,
                restingColor = if (segment) resting else Color.Unspecified,
            )
        },
    ))
}
