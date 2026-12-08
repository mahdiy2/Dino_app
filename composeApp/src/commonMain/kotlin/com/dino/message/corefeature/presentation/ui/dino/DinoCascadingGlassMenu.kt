package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.platform.PlatformBackHandler
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun DinoCascadingGlassMenu(
    expanded: Boolean,
    anchor: Rect,
    title: String,
    haze: HazeState?,
    itemCount: Int,
    onDismiss: () -> Unit,
    onClosed: () -> Unit,
    modifier: Modifier = Modifier,
    anchorIcon: @Composable () -> Unit,
    item: @Composable (index: Int, enabled: Boolean) -> Unit,
) {
    val reduceMotion = dinoReduceMotion()
    val travel = remember { Animatable(0f) }
    val widthGrowth = remember { Animatable(0f) }
    val heightGrowth = remember { Animatable(0f) }
    val rows = remember { Animatable(0f) }
    val recoil = remember { Animatable(0f) }
    val dismiss by rememberUpdatedState(onDismiss)
    val closed by rememberUpdatedState(onClosed)
    val shape = remember { ContinuousRoundedCornerShape(26.dp) }
    val colors = dinoSettings
    val frostedSource = if (haze == null) null else rememberHazeState()
    val menuBlur = remember(colors) {
        HazeBlurStyle {
            backgroundColor(colors.background)
            blurRadius(13.dp)
            noiseFactor(0f)
        }
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val panelClip = remember { mutableStateOf(Rect.Zero) }
    val panelOutline = remember { Path() }
    val insets = WindowInsets.safeDrawing
    val interactive by remember(expanded, reduceMotion) {
        derivedStateOf { expanded && (reduceMotion || rows.value >= 0.83f) }
    }

    PlatformBackHandler(expanded) { dismiss() }
    LaunchedEffect(expanded, reduceMotion) {
        val target = if (expanded) 1f else 0f
        if (reduceMotion) {
            travel.snapTo(target)
            widthGrowth.snapTo(target)
            heightGrowth.snapTo(target)
            rows.snapTo(target)
            recoil.snapTo(0f)
        } else {
            coroutineScope {
                launch { travel.animateTo(target, spring(dampingRatio = 0.77f, stiffness = 365f)) }
                launch { widthGrowth.animateTo(target, spring(dampingRatio = 0.71f, stiffness = 460f)) }
                launch { heightGrowth.animateTo(target, spring(dampingRatio = 0.83f, stiffness = 305f)) }
                launch {
                    if (expanded) delay(45)
                    rows.animateTo(target, tween(if (expanded) 230 else 115, easing = FastOutSlowInEasing))
                }
                launch {
                    recoil.animateTo(if (expanded) 1f else -0.55f, tween(65))
                    recoil.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 410f))
                }
            }
        }
        if (!expanded) closed()
    }

    SubcomposeLayout(
        Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() },
    ) { constraints ->
        val margin = 8.dp.roundToPx()
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val safeLeft = insets.getLeft(this, layoutDirection) + margin
        val safeRight = width - insets.getRight(this, layoutDirection) - margin
        val safeTop = insets.getTop(this) + margin
        val safeBottom = height - insets.getBottom(this) - margin
        val menuWidth = (safeRight - safeLeft).coerceIn(1, 238.dp.roundToPx())
        val menuHeightLimit = (safeBottom - safeTop).coerceIn(1, 320.dp.roundToPx())
        val position = travel.value.coerceIn(0f, 1.035f)
        val panel = subcompose("rows") {
            Column(
                modifier.fillMaxWidth()
                    .semantics { paneTitle = title }
                    .onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) {
                            dismiss()
                            true
                        } else false
                    }
                    .drawWithContent {
                        panelOutline.rewind()
                        panelOutline.addRoundRect(RoundRect(panelClip.value, CornerRadius(26.dp.toPx())))
                        clipPath(panelOutline) { this@drawWithContent.drawContent() }
                    }
                    .verticalScroll(rememberScrollState()).padding(8.dp),
            ) {
                repeat(itemCount) { index ->
                    Box(
                        Modifier.fillMaxWidth().graphicsLayer {
                            val delay = 0.23f * index / itemCount.coerceAtLeast(1)
                            val reveal = if (reduceMotion) 1f else ((rows.value - delay) / (1f - delay))
                                .coerceIn(0f, 1f)
                            alpha = reveal
                            translationY = -8.dp.toPx() * (1f - reveal)
                        },
                    ) {
                        item(index, interactive)
                    }
                }
            }
        }.single().measure(Constraints(minWidth = menuWidth, maxWidth = menuWidth, maxHeight = menuHeightLimit))

        val below = (anchor.bottom - origin.y).roundToInt() + margin
        val above = (anchor.top - origin.y).roundToInt() - panel.height - margin
        val panelY = (if (below + panel.height <= safeBottom || above < safeTop) below else above)
            .coerceIn(safeTop, (safeBottom - panel.height).coerceAtLeast(safeTop))
        val panelX = (anchor.center.x - origin.x - menuWidth / 2f).roundToInt()
            .coerceIn(safeLeft, (safeRight - menuWidth).coerceAtLeast(safeLeft))
        val shield = subcompose("dismiss") {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
        }.single().measure(Constraints.fixed(width, height))
        val lensWidth = interpolate(anchor.width, menuWidth, widthGrowth.value.coerceIn(0f, 1.05f)).coerceAtLeast(1)
        val lensHeight = interpolate(anchor.height, panel.height, heightGrowth.value.coerceIn(0f, 1.035f)).coerceAtLeast(1)
        val targetCenterX = panelX + menuWidth / 2f
        val targetCenterY = panelY + panel.height / 2f
        val lensX = (interpolate(anchor.center.x - origin.x, targetCenterX, position) - lensWidth / 2f).roundToInt()
        val sourceCenterY = anchor.center.y - origin.y
        val direction = if (targetCenterY < sourceCenterY) -1f else 1f
        val verticalRecoil = direction * 11.dp.toPx() * recoil.value
        val lensY = (interpolate(sourceCenterY, targetCenterY, position) - lensHeight / 2f - verticalRecoil).roundToInt()
        val lens = subcompose("glass") {
            Box(Modifier.fillMaxSize().clip(shape), contentAlignment = Alignment.Center) {
                if (frostedSource != null && haze != null) {
                    val screenInput = remember(haze) {
                        HazeInput.Sources(haze, retention = HazeSourceRetention.ClearWhenUnavailable)
                    }
                    // Capture the blurred screen pixels for the moving lens to refract.
                    Box(
                        Modifier.matchParentSize().hazeSource(frostedSource)
                            .hazeBlur(screenInput, style = menuBlur, performanceMode = HazePerformanceMode.Balanced),
                    )
                }
                Box(Modifier.matchParentSize().then(dinoMenuSurface(shape, frostedSource, luminous = true)))
                Box(
                    Modifier.graphicsLayer {
                        val retained = (1f - widthGrowth.value / 0.55f).coerceIn(0f, 1f)
                        alpha = if (reduceMotion) 0f else retained
                        scaleX = 0.72f + retained * 0.28f
                        scaleY = scaleX
                    },
                ) { anchorIcon() }
            }
        }.single().measure(Constraints.fixed(lensWidth, lensHeight))
        layout(width, height) {
            panelClip.value = Rect(
                left = (lensX - panelX).toFloat(),
                top = (lensY - panelY).toFloat(),
                right = (lensX - panelX + lensWidth).toFloat(),
                bottom = (lensY - panelY + lensHeight).toFloat(),
            )
            shield.place(0, 0)
            lens.place(lensX, lensY)
            panel.place(panelX, panelY)
        }
    }
}

private fun interpolate(start: Float, end: Int, fraction: Float): Int =
    interpolate(start, end.toFloat(), fraction).roundToInt()

private fun interpolate(start: Float, end: Float, fraction: Float): Float = start + (end - start) * fraction
