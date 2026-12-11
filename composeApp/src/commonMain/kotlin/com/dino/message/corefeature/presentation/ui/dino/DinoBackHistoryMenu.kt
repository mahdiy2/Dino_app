package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape

internal data class DinoBackHistoryItem(val id: String, val title: String)

internal data class DinoBackHistory(
    val items: List<DinoBackHistoryItem>,
    val onSelect: (String) -> Unit,
)

@Composable
internal fun DinoBackHistoryMenu(
    title: String,
    items: List<DinoBackHistoryItem>,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    drag: DinoBackHistoryDrag,
    glassBackdrop: HazeState? = null,
) {
    val reduceMotion = dinoReduceMotion()
    val transition = updateTransition(expanded, label = "toolbar history")
    val progress by transition.animateFloat(
        transitionSpec = { spring(dampingRatio = 0.75f, stiffness = 228.125f) },
        label = "toolbar history reveal",
    ) { if (it) 1f else 0f }
    if (items.isEmpty() || (!expanded && (reduceMotion || (!transition.currentState && !transition.isRunning)))) return

    val colors = dinoSettings
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val insets = WindowInsets.safeDrawing
    val direction = LocalLayoutDirection.current
    val margin = with(density) { 8.dp.roundToPx() }
    val left = insets.getLeft(density, direction) + margin
    val right = insets.getRight(density, direction) + margin
    val top = insets.getTop(density) + margin
    val bottom = insets.getBottom(density) + margin
    val windowSize = LocalWindowInfo.current.containerSize
    val maxWidth = with(density) {
        if (windowSize.width > 0) minOf(238.dp, (windowSize.width - left - right).coerceAtLeast(1).toDp())
        else 238.dp
    }
    val maxHeight = with(density) {
        if (windowSize.height > 0) minOf(280.dp, (windowSize.height - top - bottom).coerceAtLeast(1).toDp())
        else 280.dp
    }
    val focus = remember { FocusRequester() }
    val position = remember(left, top, right, bottom, margin) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val x = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.left
                    else anchorBounds.right - popupContentSize.width
                val maxX = (windowSize.width - right - popupContentSize.width).coerceAtLeast(left)
                val below = anchorBounds.bottom + margin
                val above = anchorBounds.top - margin - popupContentSize.height
                val maxY = (windowSize.height - bottom - popupContentSize.height).coerceAtLeast(top)
                val y = if (below <= maxY || above < top) below else above
                return IntOffset(x.coerceIn(left, maxX), y.coerceIn(top, maxY))
            }
        }
    }

    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismiss,
        // The original button keeps its pointer until lift. Once lifted, the popup takes focus.
        properties = PopupProperties(focusable = !drag.tracking),
    ) {
        val shape = remember { RoundedCornerShape(24.dp) }
        val glassShape = remember { ContinuousRoundedCornerShape(24.dp) }
        val surface = if (glassBackdrop == null) Modifier.clip(shape).background(colors.surface).border(1.dp, colors.divider, shape)
            else Modifier
        Box(
            Modifier.width(maxWidth).heightIn(max = maxHeight)
                .graphicsLayer {
                    val reveal = if (reduceMotion) 1f else progress.coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(if (rtl) 0.9f else 0.1f, 0f)
                    alpha = reveal
                    scaleX = 0.20f + 0.80f * reveal
                    scaleY = 0.20f + 0.80f * reveal
                }
                .then(surface),
        ) {
            if (glassBackdrop != null) {
                DinoGlassOverlayBackdrop(glassShape, 24.dp, glassBackdrop, Modifier.matchParentSize()) {
                    if (reduceMotion) 1f else progress
                }
            }
            Column(
                Modifier.fillMaxWidth()
                    .testTag("settings_back_history").semantics { paneTitle = title }
                    .clip(if (glassBackdrop != null) glassShape else shape)
                    .verticalScroll(rememberScrollState()).padding(4.dp),
            ) {
                items.forEachIndexed { index, item ->
                    key(item.id) {
                        val highlighted = drag.hoveredId == item.id
                        DinoRow(
                            title = item.title,
                            showsChevron = false,
                            rowHeight = 48.dp,
                            onClick = { if (expanded) onSelect(item.id) },
                            modifier = Modifier.fillMaxWidth()
                                .onGloballyPositioned { drag.setItemCoordinates(item.id, it) }
                                .then(if (highlighted) Modifier.background(colors.divider, RoundedCornerShape(10.dp)) else Modifier)
                                .then(if (index == 0) Modifier.focusRequester(focus) else Modifier),
                        )
                        if (index < items.lastIndex) DinoDivider(Modifier.padding(horizontal = 12.dp))
                    }
                }
            }
        }
        LaunchedEffect(expanded, drag.tracking, items.first().id) {
            if (expanded && !drag.tracking) focus.requestFocus()
        }
    }
}

/** Carries the initiating touch across the toolbar and the popup's separate layout root. */
internal class DinoBackHistoryDrag(
    private val touchSlop: Float,
    private val onSelect: (String) -> Unit,
) {
    var tracking by mutableStateOf(false)
        private set
    var hoveredId by mutableStateOf<String?>(null)
        private set

    private var point: Offset? = null
    private var openedAt: Offset? = null
    private val rows = mutableMapOf<String, LayoutCoordinates>()

    fun start(position: Offset) {
        point = position
    }

    fun open() {
        openedAt = point
        tracking = openedAt != null
    }

    fun move(position: Offset) {
        point = position
        if (tracking) hoveredId = hitTest(position)
    }

    fun release(position: Offset) {
        val selected = if (tracking) hitTest(position) else null
        cancel()
        if (selected != null) onSelect(selected)
    }

    fun cancel() {
        point = null
        openedAt = null
        hoveredId = null
        tracking = false
    }

    fun setItemCoordinates(id: String, coordinates: LayoutCoordinates) {
        rows[id] = coordinates
    }

    private fun hitTest(position: Offset): String? {
        val origin = openedAt ?: return null
        if ((position - origin).getDistance() <= touchSlop) return null
        return rows.entries.firstOrNull { (_, row) -> row.screenBounds()?.contains(position) == true }?.key
    }

    private fun LayoutCoordinates.screenBounds(): Rect? {
        if (!isAttached) return null
        val visible = boundsInWindow()
        if (visible.isEmpty) return null
        val start = localToScreen(windowToLocal(visible.topLeft))
        val end = localToScreen(windowToLocal(visible.bottomRight))
        return if (start.isSpecified && end.isSpecified) Rect(start, end) else null
    }
}
