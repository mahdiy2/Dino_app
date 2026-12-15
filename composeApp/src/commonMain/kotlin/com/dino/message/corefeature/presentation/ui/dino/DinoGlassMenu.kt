package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.platform.PlatformBackHandler
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import kotlin.math.roundToInt

@Composable
internal fun DinoGlassMenu(
    expanded: Boolean,
    anchor: Rect?,
    title: String,
    haze: HazeState?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dismiss by rememberUpdatedState(onDismiss)
    val reduceMotion = dinoReduceMotion()
    val shape = remember { ContinuousRoundedCornerShape(26.dp) }
    PlatformBackHandler(expanded) { dismiss() }
    AnimatedVisibility(
        expanded && anchor != null,
        enter = fadeIn(tween(if (reduceMotion) 0 else 160)),
        exit = fadeOut(tween(if (reduceMotion) 0 else 120)),
    ) {
        val location = anchor ?: return@AnimatedVisibility
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val insets = WindowInsets.safeDrawing
        val margin = with(density) { 8.dp.roundToPx() }
        val left = insets.getLeft(density, direction) + margin
        val top = insets.getTop(density) + margin
        var origin by remember { mutableStateOf(Offset.Zero) }
        var menuSize by remember { mutableStateOf(IntSize.Zero) }
        BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
            val right = constraints.maxWidth - insets.getRight(density, direction) - margin
            val bottom = constraints.maxHeight - insets.getBottom(density) - margin
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
            Box(
                modifier.absoluteOffset {
                    val x = (location.center.x - origin.x - menuSize.width / 2f).roundToInt()
                    val below = (location.bottom - origin.y).roundToInt() + margin
                    val above = (location.top - origin.y).roundToInt() - menuSize.height - margin
                    val y = if (below + menuSize.height <= bottom || above < top) below else above
                    IntOffset(x.coerceIn(left, (right - menuSize.width).coerceAtLeast(left)),
                        y.coerceIn(top, (bottom - menuSize.height).coerceAtLeast(top)))
                }
                    .width(with(density) { (right - left).coerceAtLeast(1).toDp().coerceAtMost(238.dp) })
                    .heightIn(max = with(density) { (bottom - top).coerceAtLeast(1).toDp().coerceAtMost(320.dp) })
                    .onSizeChanged { menuSize = it }
                    .semantics { paneTitle = title }
                    .onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) {
                            dismiss()
                            true
                        } else false
                    }
                    .then(if (reduceMotion) Modifier else Modifier.animateEnterExit(
                        enter = scaleIn(tween(190), initialScale = 0.9f, transformOrigin = TransformOrigin(0.5f, 0f)),
                    ))
                    .clip(shape),
                propagateMinConstraints = true,
            ) {
                DinoMenuMaterial(shape, haze, Modifier.matchParentSize())
                Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp), content = content)
            }
        }
    }
}
