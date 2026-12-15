package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

internal enum class DinoGlassRole { Dock, DockLens, Segment, Control, Button, Menu, Dialog, TopEdge, BottomEdge }

internal data class DinoGlassSpec(
    val backdrop: HazeState?,
    val shape: CornerBasedShape,
    val tint: Color,
    val role: DinoGlassRole,
    val fallback: Modifier,
    val pressed: Boolean = false,
    val lift: Float = 0f,
    val glyphs: DinoLensGlyphs? = null,
    val lensAlpha: Float = 1f,
    // Set only when the entire sampled plane is this flat color.
    val solidBackdrop: Color? = null,
) {
    // A flat plane is independent of its containing list, even inside a captured row.
    val liveSource get() = backdrop.takeIf { solidBackdrop == null }
    fun hasInput(mode: DinoBackdropMode) = mode.allowsGlass() && (solidBackdrop != null || backdrop != null)
}

@Composable
private fun DinoGlassSpec.canRender() = hasInput(LocalDinoBackdropMode.current) && platformGlassAvailable(liveSource)

internal fun DinoBackdropMode.allowsGlass() =
    this == DinoBackdropMode.Masked || this == DinoBackdropMode.Progressive

// The source is always retained for edge fades, older OS versions and unhosted overlays.
@Composable
internal fun Modifier.dinoGlassSource(state: HazeState?): Modifier =
    if (state == null) this else hazeSource(state).then(platformGlassSource(state))

@Composable
internal fun DinoGlassSurface(spec: DinoGlassSpec, modifier: Modifier = Modifier) {
    if (spec.canRender()) {
        PlatformGlassSurface(spec.liveSource, spec, modifier)
    } else {
        Box(modifier.then(spec.fallback))
    }
}

// A fixed-size sampling plane. Foreground labels and gesture handlers stay outside the capture.
@Composable
internal expect fun DinoGlassHost(
    source: HazeState?,
    modifier: Modifier,
    sampled: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
)

@Composable internal expect fun platformGlassSource(source: HazeState): Modifier
@Composable internal expect fun platformGlassAvailable(source: HazeState?): Boolean
@Composable internal expect fun PlatformGlassSurface(source: HazeState?, spec: DinoGlassSpec, modifier: Modifier)

@Composable
internal fun FallbackGlassHost(
    source: HazeState?,
    modifier: Modifier,
    sampled: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
) {
    Box(modifier) {
        Box(Modifier.matchParentSize().dinoGlassSource(source), content = sampled)
        overlay()
    }
}

// A group changes only material ownership. Its children keep the parent's BoxScope.
@Composable
internal expect fun BoxScope.DinoGlassGroup(
    source: HazeState?,
    modifier: Modifier,
    content: @Composable BoxScope.() -> Unit,
)

// Press scale belongs to Compose. The original Haze modifier already animates the whole
// control, so apply the equivalent transform only when a platform material is mounted.
@Composable
internal fun DinoPressableGlass(
    spec: DinoGlassSpec,
    modifier: Modifier,
    reduceMotion: Boolean,
    postAction: Boolean = false,
    content: @Composable (Modifier) -> Unit,
) {
    if (!spec.canRender()) {
        content(modifier.then(spec.fallback))
        return
    }
    val progress = animateFloatAsState(
        if (spec.pressed && !reduceMotion) 1f else 0f,
        if (reduceMotion) snap() else if (postAction) spring(.75f, 228f) else spring(.68f, 300f),
        label = "glass press",
    )
    val material = Modifier.graphicsLayer {
        scaleX = 1f + progress.value * if (postAction) .035f else .055f
        scaleY = 1f + progress.value * .055f
    }
    Box(modifier.then(material), propagateMinConstraints = true) {
        DinoGlassSurface(spec, Modifier.matchParentSize())
        content(Modifier)
    }
}

// Only the optical renderer needs the actual transparent foreground. It never owns input.
internal interface DinoLensGlyphs { val modifier: Modifier }
@Composable internal expect fun rememberDinoLensGlyphs(): DinoLensGlyphs?
