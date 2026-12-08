package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Adapted from Glasmio's IosPinnedListPage.kt and sample title. Copyright 2026 NEORUAA,
// Apache License 2.0. See glasmio-settings-header-notice.txt.
private val CollapseEnter = 56.dp
private val CollapseExit = 24.dp

internal val LocalDinoReduceMotion = staticCompositionLocalOf { false }

@Composable
internal fun dinoReduceMotion(): Boolean {
    val context = rememberCoroutineScope().coroutineContext
    return LocalDinoReduceMotion.current || context[MotionDurationScale]?.scaleFactor == 0f
}

internal class DinoSettingsHeaderScroll(
    val collapsed: State<Boolean>,
    val titleProgress: State<Float>,
    val edgeProgress: State<Float>,
)

internal fun nextSettingsTitleCollapsed(
    collapsed: Boolean,
    firstItemIndex: Int,
    scrollOffset: Int,
    enter: Float,
    exit: Float,
): Boolean = when {
    firstItemIndex > 0 -> true
    collapsed -> scrollOffset > exit
    else -> scrollOffset >= enter
}

@Composable
internal fun rememberDinoSettingsHeaderScroll(
    list: LazyListState,
    collapseEnter: Dp = CollapseEnter,
    collapseExit: Dp = CollapseExit,
): DinoSettingsHeaderScroll {
    val density = LocalDensity.current
    val enter = with(density) { collapseEnter.toPx() }.coerceAtLeast(1f)
    val exit = with(density) { collapseExit.toPx() }
    val collapsed = remember(list) {
        mutableStateOf(
            nextSettingsTitleCollapsed(false, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, enter, exit),
        )
    }
    LaunchedEffect(list, enter, exit) {
        snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.collect { (index, offset) ->
            collapsed.value = nextSettingsTitleCollapsed(collapsed.value, index, offset, enter, exit)
        }
    }
    val titleProgress = if (dinoReduceMotion()) {
        remember(collapsed) { derivedStateOf { if (collapsed.value) 1f else 0f } }
    } else {
        animateFloatAsState(
            targetValue = if (collapsed.value) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.75f, stiffness = 228.125f),
            label = "Toolbar title collapse",
        )
    }
    val edgeProgress = remember(list, enter) {
        derivedStateOf {
            if (list.firstVisibleItemIndex > 0) 1f
            else (list.firstVisibleItemScrollOffset / enter).coerceIn(0f, 1f)
        }
    }
    return remember(collapsed, titleProgress, edgeProgress) {
        DinoSettingsHeaderScroll(collapsed, titleProgress, edgeProgress)
    }
}
