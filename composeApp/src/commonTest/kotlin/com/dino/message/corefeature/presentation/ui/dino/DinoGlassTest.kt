package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.chrisbanes.haze.HazeState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.dino.message.threadfeature.presentation.component.DockDrag
import com.dino.message.threadfeature.presentation.component.feedLensOffset
import com.dino.message.threadfeature.presentation.component.FeedLensTouch
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.test.assertEquals

class DinoGlassTest {
    @Test
    fun solidControlsNeverSampleTheirContainingList() {
        val list = HazeState()
        val live = DinoGlassSpec(list, CircleShape, Color.White, DinoGlassRole.Button, Modifier)
        val solid = live.copy(solidBackdrop = Color.Black)
        assertEquals(list, live.liveSource)
        assertEquals(null, solid.liveSource)
        for (mode in DinoBackdropMode.entries) {
            assertEquals(mode.allowsGlass(), live.hasInput(mode))
            assertEquals(mode.allowsGlass(), solid.copy(backdrop = null).hasInput(mode))
            assertFalse(live.copy(backdrop = null).hasInput(mode))
        }
    }

    @Test
    fun toolbarEdgesRequireAnIndependentSource() {
        for (role in listOf(DinoGlassRole.TopEdge, DinoGlassRole.BottomEdge)) {
            val edge = DinoGlassSpec(null, CircleShape, Color.White, role, Modifier)
            assertFalse(edge.hasInput(DinoBackdropMode.Progressive))
            assertTrue(edge.copy(backdrop = HazeState()).hasInput(DinoBackdropMode.Masked))
        }
    }

    private val rail = IntSize(400, 60)

    @Test
    fun dockDropFollowsReleaseAcrossTheRailInBothDirections() {
        for (index in 0..3) {
            val end = Offset(index * 100f + 50f, 30f)
            val drag = DockDrag(Offset(400f - end.x, 30f), 10f)
            drag.move(end)
            assertEquals(index, drag.destination(end, rail, LayoutDirection.Ltr))
            assertEquals(3 - index, drag.destination(end, rail, LayoutDirection.Rtl))
        }
    }

    @Test
    fun dockIgnoresTapsVerticalGesturesAndOutOfBoundsDrops() {
        val drag = DockDrag(Offset(50f, 30f), 10f)
        fun target(x: Float, y: Float) = drag.destination(Offset(x, y), rail, LayoutDirection.Ltr)
        drag.move(Offset(58f, 30f))
        assertEquals(null, target(58f, 30f))
        drag.move(Offset(50f, 55f))
        drag.move(Offset(250f, 30f))
        assertTrue(drag.cancelled)
        assertEquals(null, target(250f, 30f))
        val active = DockDrag(Offset(50f, 30f), 10f)
        active.move(Offset(200f, 30f))
        assertTrue(active.dragging)
        for (point in listOf(Offset(-1f, 20f), Offset(400f, 20f), Offset(200f, -1f), Offset(200f, 60f))) {
            assertEquals(null, active.destination(point, rail, LayoutDirection.Ltr))
        }
    }

    @Test
    fun shortTapStaysLiftedAndNewPressSupersedesRelease() = runTest {
        val touch = FeedLensTouch(this)
        touch.press(.2f)
        touch.release()
        assertFalse(touch.pressed)
        delay(150)
        assertTrue(touch.lifted)
        touch.press(.8f)
        touch.release()
        delay(219)
        assertTrue(touch.lifted)
        assertEquals(.8f, touch.position)
        delay(2)
        assertFalse(touch.lifted)
        touch.press(.5f)
        delay(300)
        assertTrue(touch.lifted)
        touch.release()
        assertFalse(touch.lifted)
    }

    @Test
    fun onlyLiveBackdropModesCanUseThePlatformRenderer() {
        assertEquals(
            listOf(DinoBackdropMode.Masked, DinoBackdropMode.Progressive),
            DinoBackdropMode.entries.filter { it.allowsGlass() },
        )
    }

    @Test
    fun segmentLensFollowsThePointerAndStaysInsideTheTrack() {
        for (direction in LayoutDirection.entries) {
            fun offset(x: Float) = feedLensOffset(if (direction == LayoutDirection.Rtl) 1f - x else x, direction, 3)
            assertEquals(0f, offset(-.1f))
            assertEquals(1f / 3f, offset(.5f), .00001f)
            assertEquals(.6f - 1f / 6f, offset(.6f), .00001f)
            assertEquals(2f / 3f, offset(1.1f), .00001f)
        }
    }
}
