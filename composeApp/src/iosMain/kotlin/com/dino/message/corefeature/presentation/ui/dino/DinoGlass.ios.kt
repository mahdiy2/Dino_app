package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitViewController
import androidx.compose.ui.window.ComposeUIViewController
import dev.chrisbanes.haze.*
import platform.UIKit.UIColor
import platform.UIKit.UIViewController

// Keep all iOS 26 symbols in Swift's availability-guarded implementation. Direct Kotlin/Native
// references would strongly link those classes even when launched on an older OS.
interface DinoGlassFactory {
    fun makeController(backdrop: UIViewController, grouped: Boolean): UIViewController
    fun update(controller: UIViewController, surfaces: List<DinoGlassFrame>)
}

class DinoGlassFrame(
    val x: Double, val y: Double, val width: Double, val height: Double,
    val topLeft: Double, val topRight: Double, val bottomLeft: Double, val bottomRight: Double,
    val red: Double, val green: Double, val blue: Double, val alpha: Double,
    val clearGlass: Boolean,
    val dockLens: Boolean,
    val topEdge: Boolean,
    val bottomEdge: Boolean,
)

internal class IosGlassContext(val factory: DinoGlassFactory) {
    val owners = mutableStateMapOf<HazeState, UIViewController>()
}
internal val LocalDinoGlassContext = staticCompositionLocalOf<IosGlassContext?> { null }

@Composable
internal actual fun platformGlassSource(source: HazeState): Modifier {
    val context = LocalDinoGlassContext.current ?: return Modifier
    val owner = LocalUIViewController.current
    DisposableEffect(context, owner, source) {
        context.owners[source] = owner
        onDispose { if (context.owners[source] === owner) context.owners.remove(source) }
    }
    return Modifier
}

@Composable
internal actual fun platformGlassAvailable(source: HazeState?): Boolean {
    val context = LocalDinoGlassContext.current ?: return false
    if (source == null) return true
    val owner = context.owners[source] ?: return false
    val destination = LocalUIViewController.current
    // A replay cannot assume a shared coordinate space across separate UIKit windows.
    return owner === destination || owner.view.window?.let { it === destination.view.window } == true
}

@Composable
internal actual fun DinoGlassHost(
    source: HazeState?,
    modifier: Modifier,
    sampled: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
) = FallbackGlassHost(source, modifier, sampled, overlay)

// UIKit interop clears the parent canvas at its position. Replay only the live source into
// a child Compose layer below UIKit, never the controls or a bitmap of the completed screen.
private val liveSource = HazeEffectFactory {
    object : HazeEffectRenderer<Unit> {
        override fun HazeEffectDrawScope.draw(style: Unit) = drawInput()
    }
}

private data class Member(val spec: DinoGlassSpec, val bounds: Rect)
private class GlassGroup {
    var coordinates: LayoutCoordinates? = null
    val members = mutableStateMapOf<Any, Member>()
}
private val LocalGroup = staticCompositionLocalOf<GlassGroup?> { null }

@Composable
internal actual fun BoxScope.DinoGlassGroup(
    source: HazeState?,
    modifier: Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    if (source == null || !LocalDinoBackdropMode.current.allowsGlass() || !platformGlassAvailable(source)) {
        content()
        return
    }
    val group = remember(source) { GlassGroup() }
    NativeMaterial(source, modifier.onGloballyPositioned { group.coordinates = it }, grouped = true) {
        group.members.values.sortedBy { it.spec.role == DinoGlassRole.DockLens }
    }
    CompositionLocalProvider(LocalGroup provides group) { content() }
}

@Composable
internal actual fun PlatformGlassSurface(source: HazeState?, spec: DinoGlassSpec, modifier: Modifier) {
    val group = LocalGroup.current.takeIf { spec.role == DinoGlassRole.Dock || spec.role == DinoGlassRole.DockLens }
    if (group != null) {
        val token = remember { Any() }
        var bounds by remember { mutableStateOf(Rect.Zero) }
        Box(modifier.onGloballyPositioned { child ->
            group.coordinates?.takeIf { it.isAttached }?.let {
                bounds = it.localBoundingBoxOf(child, clipBounds = false)
            }
        })
        DisposableEffect(group, token) { onDispose { group.members.remove(token) } }
        SideEffect { group.members[token] = Member(spec, bounds) }
    } else {
        var bounds by remember { mutableStateOf(Rect.Zero) }
        NativeMaterial(source, modifier.clip(spec.shape).onGloballyPositioned {
            bounds = Rect(0f, 0f, it.size.width.toFloat(), it.size.height.toFloat())
        }, grouped = false, solidBackdrop = spec.solidBackdrop) { listOf(Member(spec, bounds)) }
    }
}

@Composable
private fun NativeMaterial(
    source: HazeState?,
    modifier: Modifier,
    grouped: Boolean,
    solidBackdrop: Color? = null,
    members: () -> List<Member>,
) {
    val factory = checkNotNull(LocalDinoGlassContext.current).factory
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val background by rememberUpdatedState(dinoSettings.background)
    // Inline controls can sample a single paint fill. Avoid a Metal renderer and a
    // second Compose scene for each capsule in a scrolling list.
    key(source, factory, grouped, solidBackdrop) {
        UIKitViewController(
            modifier = modifier,
            properties = UIKitInteropProperties(interactionMode = null, isNativeAccessibilityEnabled = false),
            factory = {
                val backdrop = if (solidBackdrop != null) UIViewController().apply {
                    view.backgroundColor = UIColor(
                        red = solidBackdrop.red.toDouble(), green = solidBackdrop.green.toDouble(),
                        blue = solidBackdrop.blue.toDouble(), alpha = solidBackdrop.alpha.toDouble(),
                    )
                } else ComposeUIViewController {
                    val input = remember { HazeInput.Sources(checkNotNull(source), retention = HazeSourceRetention.ClearWhenUnavailable) }
                    Box(Modifier.fillMaxSize().background(background)
                        .hazeEffect(liveSource, input, Unit, sampling = HazeSampling.FullResolution))
                }
                factory.makeController(backdrop, grouped)
            },
            update = { controller ->
                factory.update(controller, members().filterNot { it.bounds.isEmpty }.map { it.frame(density, direction) })
            },
        )
    }
}

private fun Member.frame(density: Density, direction: LayoutDirection): DinoGlassFrame {
    fun Float.points() = (this / density.density).toDouble()
    val shape = spec.shape
    val ltr = direction == LayoutDirection.Ltr
    val tint = spec.tint
    val corners = listOf(shape.topStart, shape.topEnd, shape.bottomStart, shape.bottomEnd).map {
        it.toPx(bounds.size, density).coerceIn(0f, bounds.size.minDimension / 2f).points()
    }
    return DinoGlassFrame(
        bounds.left.points(), bounds.top.points(), bounds.width.points(), bounds.height.points(),
        corners[if (ltr) 0 else 1], corners[if (ltr) 1 else 0],
        corners[if (ltr) 2 else 3], corners[if (ltr) 3 else 2],
        tint.red.toDouble(), tint.green.toDouble(), tint.blue.toDouble(),
        (tint.alpha + if (spec.pressed) .08f else 0f).coerceAtMost(1f).toDouble(),
        spec.role == DinoGlassRole.Segment || spec.role == DinoGlassRole.DockLens,
        spec.role == DinoGlassRole.DockLens,
        spec.role == DinoGlassRole.TopEdge,
        spec.role == DinoGlassRole.BottomEdge,
    )
}

@Composable internal actual fun rememberDinoLensGlyphs(): DinoLensGlyphs? = null
