package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

internal val DinoToolbarControlSize = 48.dp

@Composable
internal fun DinoGlassIconButton(
    label: String,
    onClick: () -> Unit,
    glass: Modifier,
    modifier: Modifier = Modifier,
    liquidPress: Boolean = false,
    longClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    historyDrag: DinoBackHistoryDrag? = null,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colors = dinoSettings
    val reduceMotion = dinoReduceMotion()
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    var touch by remember { mutableStateOf<Offset?>(null) }
    var displacement by remember { mutableStateOf(Offset.Zero) }
    val animatePress = liquidPress && !reduceMotion
    val currentDrag by rememberUpdatedState(historyDrag)
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val lift = animateFloatAsState(
        if (animatePress && pressed) 1f else 0f,
        spring(dampingRatio = 0.5f, stiffness = 300f, visibilityThreshold = 0.001f),
        label = "toolbar glass lift",
    )
    val travel = animateOffsetAsState(
        if (animatePress && pressed) displacement else Offset.Zero,
        spring(dampingRatio = 0.5f, stiffness = 300f),
        label = "toolbar glass travel",
    )
    val tintTarget = if (focused || (pressed && !animatePress)) colors.divider else Color.Transparent
    val tint = animateColorAsState(tintTarget, tween(110), label = "toolbar control tint")

    Box(
        modifier.size(DinoToolbarControlSize)
            .semantics { contentDescription = label }
            .then(if (historyDrag != null) Modifier.onGloballyPositioned { coordinates = it } else Modifier)
            .then(if (animatePress || historyDrag != null) Modifier.pointerInput(Unit) {
                // Observe the active pointer without owning the tap or long press.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val drag = currentDrag
                    val origin = coordinates?.takeIf { it.isAttached }
                    fun screenPosition(position: Offset): Offset? =
                        origin?.takeIf { it.isAttached }?.localToScreen(position)?.takeIf { it.isSpecified }

                    touch = down.position
                    displacement = Offset.Zero
                    screenPosition(down.position)?.let { drag?.start(it) }
                    try {
                        do {
                            val change = awaitPointerEvent(PointerEventPass.Initial)
                                .changes.firstOrNull { it.id == down.id } ?: break
                            touch = change.position
                            displacement = change.position - down.position
                            screenPosition(change.position)?.let {
                                if (change.pressed) drag?.move(it)
                                else drag?.release(it)
                            }
                        } while (change.pressed)
                    } finally {
                        touch = null
                        displacement = Offset.Zero
                        drag?.cancel()
                    }
                }
            } else Modifier)
            .combinedClickable(
                interactionSource = interactions,
                indication = null,
                role = Role.Button,
                enabled = enabled,
                onClick = onClick,
                onLongClickLabel = longClickLabel,
                onLongClick = onLongClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.matchParentSize()
                .then(if (animatePress) Modifier.graphicsLayer {
                    // Adapted from the grouped toolbar transform in Glasmio. See the bundled notice.
                    val offset = travel.value
                    val dimension = size.minDimension.coerceAtLeast(1f)
                    val scale = 1f + 16.dp.toPx() / dimension * lift.value.coerceIn(0f, 1f)
                    val stretch = 4.dp.toPx() / dimension
                    val angle = atan2(offset.y, offset.x)
                    translationX = dimension * tanh(0.05f * offset.x / dimension)
                    translationY = dimension * tanh(0.05f * offset.y / dimension)
                    scaleX = scale + stretch * abs(cos(angle) * offset.x / dimension)
                    scaleY = scale + stretch * abs(sin(angle) * offset.y / dimension)
                } else Modifier)
                .then(glass)
                .drawWithContent {
                    val shade = if (reduceMotion) tintTarget else tint.value
                    if (shade != Color.Transparent) drawCircle(shade)
                    val point = touch
                    if (animatePress && pressed && point != null) {
                        drawCircle(
                            Brush.radialGradient(
                                listOf(Color.White.copy(alpha = 0.30f), Color.Transparent),
                                center = point,
                                radius = size.minDimension * 0.72f,
                            ),
                        )
                    }
                    drawContent()
                },
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}
