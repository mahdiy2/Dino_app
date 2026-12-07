package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun DinoPullToRefresh(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    indicatorInset: Dp,
    content: @Composable () -> Unit,
) {
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    val startRefresh by rememberUpdatedState(onRefresh)
    val inProgress by rememberUpdatedState(refreshing)
    var pull by remember { mutableFloatStateOf(0f) }
    val connection = remember(threshold) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f || pull == 0f) return Offset.Zero
                val consumed = available.y.coerceAtLeast(-pull)
                pull += consumed
                return Offset(0f, consumed)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (inProgress || source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                pull = (pull + available.y).coerceAtMost(threshold * 2)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val pulled = pull
                pull = 0f
                if (!inProgress && pulled >= threshold) startRefresh()
                return if (pulled > 0) Velocity(0f, available.y) else Velocity.Zero
            }
        }
    }
    Box(Modifier.fillMaxSize().nestedScroll(connection)) {
        content()
        if (refreshing || pull > threshold * 0.6f) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = indicatorInset + 8.dp)
                .background(dinoSettings.surface, CircleShape).padding(8.dp)) {
                DinoProgress()
            }
        }
    }
}
