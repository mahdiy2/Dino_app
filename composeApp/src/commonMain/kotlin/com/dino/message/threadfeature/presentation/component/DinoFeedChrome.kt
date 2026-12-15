package com.dino.message.threadfeature.presentation.component

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.RefractionProfile
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.rememberHazeState

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import androidx.compose.runtime.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextOverflow

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.profilefeature.presentation.component.ProfileAvatarMedia
import com.dino.message.threadfeature.domain.model.FeedMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DinoFeedToolbar(haze: HazeState?, onRefresh: () -> Unit, onSearch: () -> Unit) {
    val colors = dinoSettings
    Box(Modifier.fillMaxWidth()) {
        DinoToolbarBackdrop(haze, Modifier.matchParentSize())
        Row(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DinoButton("Dino", onRefresh, Modifier.testTag("feed_title"))
            DinoGlassIconButton(
                label = stringResource(Res.string.settings_history_search),
                onClick = onSearch,
                material = dinoToolbarControlGlass(haze),
                modifier = Modifier.testTag("feed_search"),
                liquidPress = true,
            ) { DinoIcon(AppIcons.Search, tint = colors.accent) }
        }
    }
}

// Adapted from SampleBottomBar and GlasmioNavigationBarWithTrailingItem (Apache-2.0).
@Composable
internal fun DinoFeedDock(
    haze: HazeState?,
    compact: Boolean,
    scrollHint: Float,
    onExpand: () -> Unit,
    unread: Int,
    profileBadge: String?,
    profileImageUrl: String?,
    profileImageShape: String?,
    profileVideoUrl: String?,
    onMessages: () -> Unit,
    onNotifications: () -> Unit,
    onPlaylist: () -> Unit,
    onProfile: () -> Unit,
    onCreate: () -> Unit,
) {
    val colors = dinoSettings
    val reduced = dinoReduceMotion()
    val progress by animateFloatAsState(
        if (compact) 1f else 0f,
        if (reduced) snap() else spring(dampingRatio = .8f, stiffness = 438.64908f),
        label = "navigation compact",
    )
    val hint by animateFloatAsState(
        if (reduced) 0f else scrollHint,
        spring(dampingRatio = .8f, stiffness = 438.64908f),
        label = "navigation scroll hint",
    )
    val phase = progress.coerceIn(0f, 1f)
    val railAlpha = (1f - phase * 1.65f).coerceIn(0f, 1f)
    val compactAlpha = ((phase - .38f) / .62f).coerceIn(0f, 1f)
    val railInteractions = remember { MutableInteractionSource() }
    val railPressed by railInteractions.collectIsPressedAsState()
    val lift by animateDpAsState(
        if (railPressed && !reduced) 4.dp else 0.dp,
        if (reduced) snap() else spring(dampingRatio = .8f, stiffness = 438.64908f),
        label = "navigation rail lift",
    )
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 8.dp)) {
        val width = maxWidth
        val capsuleWidth = (width - 70.dp).coerceAtLeast(48.dp)
        val compactWidth = 48.dp
        val animatedWidth = capsuleWidth + (compactWidth - capsuleWidth) * phase
        val animatedHeight = 62.dp - 14.dp * phase
        // The demo resolves material against each capsule's evolving contour.
        val railHeight = animatedHeight + lift * 2
        val railWidth = (animatedWidth + lift).coerceAtMost(width)
        val railShape = ContinuousRoundedCornerShape(
            topStart = railHeight / 2,
            bottomStart = railHeight / 2,
            topEnd = railHeight / 2 - lift / 2,
            bottomEnd = railHeight / 2 - lift / 2,
        )
        val createShape = ContinuousRoundedCornerShape(animatedHeight / 2)
        Box(Modifier.fillMaxWidth().height(62.dp).graphicsLayer {
            val scale = 1f - .05f * hint.coerceIn(0f, 1f)
            scaleX = scale
            scaleY = scale
        }) {
            DinoGlassGroup(haze, Modifier.align(Alignment.Center).fillMaxWidth().requiredHeight(railHeight)) {
                DinoGlassSurface(
                    feedLiquidSurface(haze, railShape, lens = false).copy(pressed = railPressed),
                    Modifier.align(Alignment.CenterStart).width(railWidth).requiredHeight(railHeight),
                )
                if (railAlpha > 0f) {
                    val glyphs = rememberDinoLensGlyphs()
                    val touch = rememberLensTouch()
                    val lensLift = feedLensLift(touch.lifted && !compact, reduced)
                    val direction = LocalLayoutDirection.current
                    val actions by rememberUpdatedState(remember(onMessages, onNotifications, onPlaylist, onProfile) {
                        listOf(onMessages, onNotifications, onPlaylist, onProfile)
                    })
                    val cell = capsuleWidth / actions.size
                    val position = feedLensOffset(touch.position, direction, actions.size)
                    Row(
                        Modifier.align(Alignment.CenterStart).width(capsuleWidth).height(62.dp)
                            .graphicsLayer { alpha = railAlpha }
                            .dockGestures(touch, direction, enabled = !compact) { actions[it]() }
                            .then(if (touch.lifted || lensLift > 0f) glyphs?.modifier ?: Modifier else Modifier),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FeedNavigationItem(
                            stringResource(Res.string.messages), onMessages, compact, railInteractions,
                            Modifier.weight(1f).testTag("feed_messages"),
                        ) { Icon(painterResource(Res.drawable.ic_message_filled), null, Modifier.size(22.dp), tint = colors.text) }
                        FeedNavigationItem(
                            stringResource(Res.string.notifications), onNotifications, compact, railInteractions,
                            Modifier.weight(1f).testTag("feed_notifications").semantics {
                                if (unread > 0) stateDescription = unread.toString()
                            },
                        ) {
                            Box {
                                Icon(painterResource(Res.drawable.ic_notifications), null, Modifier.size(22.dp), tint = colors.text)
                                if (unread > 0) Badge(
                                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 9.dp, y = (-6).dp),
                                    containerColor = colors.danger,
                                    contentColor = colors.onDanger,
                                ) { androidx.compose.material3.Text(if (unread > 99) "99+" else unread.toString()) }
                            }
                        }
                        FeedNavigationItem(stringResource(Res.string.playlist_title), onPlaylist, compact, railInteractions, Modifier.weight(1f)) {
                            DinoIcon(AppIcons.LibraryMusic, tint = colors.text)
                        }
                        FeedNavigationItem(
                            stringResource(Res.string.profile), onProfile, compact, railInteractions,
                            Modifier.weight(1f).testTag("feed_account"),
                        ) {
                            ProfileAvatarMedia(
                                profileImageUrl, profileVideoUrl, profileBadge, profileImageShape,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    if (lensLift > 0f && haze != null) {
                        DinoGlassSurface(
                            DinoGlassSpec(haze, CircleShape, colors.accent.copy(alpha = .10f),
                                DinoGlassRole.DockLens, Modifier, lift = lensLift, glyphs = glyphs,
                                lensAlpha = lensLift * railAlpha),
                            Modifier.align(Alignment.CenterStart).offset(x = capsuleWidth * position)
                                .width(cell).height(54.dp),
                        )
                    }
                }
                if (compactAlpha > 0f) {
                    DinoGlassIconButton(
                        stringResource(Res.string.settings_history_feed), onExpand, Modifier,
                        Modifier.align(Alignment.CenterStart).graphicsLayer { alpha = compactAlpha },
                        liquidPress = true, compactPress = true, enabled = compact,
                        groupInteractions = railInteractions, showPressOverlay = false,
                    ) { Icon(painterResource(Res.drawable.ic_dino), null, Modifier.size(22.dp), tint = colors.text) }
                }
                DinoGlassIconButton(
                    stringResource(Res.string.create), onCreate,
                    material = feedLiquidSurface(haze, createShape, lens = false),
                    modifier = Modifier.align(Alignment.CenterEnd).size(animatedHeight).testTag("feed_create"),
                    liquidPress = true, compactPress = true, showPressOverlay = false,
                ) { DinoIcon(AppIcons.Add, tint = colors.accent) }
            }
        }
    }
}

@Composable
private fun FeedNavigationItem(
    label: String,
    onClick: () -> Unit,
    compact: Boolean,
    interactions: MutableInteractionSource,
    modifier: Modifier,
    icon: @Composable () -> Unit,
) {
    DinoGlassIconButton(
        label, onClick, Modifier, modifier.fillMaxHeight(), liquidPress = true,
        compactPress = true, enabled = !compact, groupInteractions = interactions, showPressOverlay = false,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            icon()
            androidx.compose.foundation.text.BasicText(
                label,
                Modifier.padding(horizontal = 2.dp),
                style = dinoTextStyle(DinoTextStyle.Detail).copy(color = dinoSettings.text, fontSize = 10.sp),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// Adapted from the standard text GlasmioSegmentedControl sample (Apache-2.0).
@Composable
internal fun DinoFeedModeTabs(
    mode: FeedMode,
    onModeSelected: (FeedMode) -> Unit,
    haze: HazeState?,
    modifier: Modifier = Modifier,
) {
    val modes = listOf(
        FeedMode.FOLLOWERS to stringResource(Res.string.feed_mode_followers),
        FeedMode.MIXED to stringResource(Res.string.feed_mode_mixed),
        FeedMode.MUSIC to stringResource(Res.string.feed_mode_music),
    )
    val reduceMotion = dinoReduceMotion()
    val direction = LocalLayoutDirection.current
    val select by rememberUpdatedState(onModeSelected)
    val currentMode by rememberUpdatedState(mode)
    var preview by remember { mutableStateOf<Int?>(null) }
    val shape = ContinuousRoundedCornerShape(16.dp)
    val lensShape = ContinuousRoundedCornerShape(14.dp)
    val segmentBackdrop = if (haze == null) null else rememberHazeState()
    val glyphs = rememberDinoLensGlyphs()
    val touch = rememberLensTouch()
    val lift = feedLensLift(touch.lifted, reduceMotion)
    val nativeLens = glyphs != null && segmentBackdrop != null
    val track = if (nativeLens) modifier.background(dinoSettings.surface, shape)
        else modifier.clip(shape).background(dinoSettings.surface)
    BoxWithConstraints(track.padding(2.dp)) {
        val width = maxWidth / modes.size
        val selection = preview ?: modes.indexOfFirst { it.first == mode }.coerceAtLeast(0)
        // Snap to the live position during a drag so the release spring starts there.
        val target = if (preview != null && !reduceMotion && nativeLens) {
            maxWidth * feedLensOffset(touch.position, direction, modes.size)
        } else width * selection
        val offset by animateDpAsState(
            target,
            if (reduceMotion || preview != null) snap() else spring(dampingRatio = .8f, stiffness = 438.64908f),
            label = "feed segment lens",
        )
        // Sample only the track. Android records the original transparent glyph row separately.
        Box(Modifier.matchParentSize().dinoGlassSource(segmentBackdrop)) {
            Box(Modifier.matchParentSize().background(dinoSettings.surface, lensShape))
            if (!nativeLens) for (index in 1 until modes.size) {
                Box(
                    Modifier.align(Alignment.CenterStart).offset(x = width * index)
                        .width(1.dp).fillMaxHeight(.46f)
                        .background(dinoSettings.divider.copy(alpha = .7f)),
                )
            }
        }
        DinoGlassSurface(
            feedLiquidSurface(segmentBackdrop, lensShape, lens = true).copy(
                pressed = touch.pressed, lift = lift, glyphs = glyphs,
            ),
            Modifier.matchParentSize().wrapContentWidth(Alignment.Start, unbounded = true)
                .offset(x = offset).width(width),
        )
        Row(
            Modifier.fillMaxWidth().selectableGroup()
                .then(if (touch.lifted || lift > 0f) glyphs?.modifier ?: Modifier else Modifier)
                .observeLensPosition(touch).pointerInput(direction) {
                fun segment(x: Float): Int {
                    val logical = if (direction == LayoutDirection.Rtl) size.width - x else x
                    return (logical / size.width.coerceAtLeast(1) * modes.size).toInt().coerceIn(modes.indices)
                }
                detectHorizontalDragGestures(
                    onDragStart = { preview = segment(it.x) },
                    onDragEnd = {
                        preview?.let { if (modes[it].first != currentMode) select(modes[it].first) }
                        preview = null
                    },
                    onDragCancel = { preview = null },
                ) { change, _ ->
                    preview = segment(change.position.x)
                    change.consume()
                }
            },
        ) {
            modes.forEachIndexed { index, (item, label) ->
                Box(
                    Modifier.weight(1f).heightIn(min = 28.dp).clip(CircleShape)
                        .testTag("feed_mode_${item.name.lowercase()}")
                        .selectable(selected = item == mode, role = Role.Tab, onClick = {
                            if (item != mode) onModeSelected(item)
                        })
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    DinoText(
                        label, style = DinoTextStyle.Detail,
                        color = if (index == selection) dinoSettings.text else dinoSettings.secondary,
                    )
                }
            }
        }

    }
}


internal fun feedLensOffset(pointer: Float, direction: LayoutDirection, count: Int): Float {
    val logical = if (direction == LayoutDirection.Rtl) 1f - pointer else pointer
    val width = 1f / count
    return (logical - width / 2).coerceIn(0f, 1f - width)
}

@Composable
private fun feedLensLift(pressed: Boolean, reduced: Boolean): Float {
    val progress by animateFloatAsState(
        if (pressed && !reduced) 1f else 0f,
        if (reduced) snap() else spring(1f, 631.65468f, .001f),
        label = "feed lens lift",
    )
    return progress.coerceIn(0f, 1f)
}

// Match Glasmio's minimum lifetime from touch-down, with no extra delay after a hold.
internal class FeedLensTouch(private val scope: CoroutineScope) {
    var position by mutableFloatStateOf(0f)
    var pressed by mutableStateOf(false)
        private set
    private var minimumLift by mutableStateOf(false)
    private var timer: Job? = null
    val lifted get() = pressed || minimumLift

    fun press(x: Float) {
        position = x
        pressed = true
        timer?.cancel()
        minimumLift = true
        timer = scope.launch {
            delay(220)
            minimumLift = false
        }
    }

    fun release() { pressed = false }
}

@Composable
private fun rememberLensTouch(): FeedLensTouch {
    val scope = rememberCoroutineScope()
    return remember(scope) { FeedLensTouch(scope) }
}

// A tap belongs to the child button. Once horizontal travel passes touch slop, the
// rail consumes the gesture before the child can click and dispatches only on a valid up.
internal class DockDrag(private val origin: Offset, private val slop: Float) {
    var dragging = false
        private set
    var cancelled = false
        private set

    fun move(point: Offset) {
        if (dragging || cancelled) return
        val delta = point - origin
        if (abs(delta.x) > slop && abs(delta.x) >= abs(delta.y)) dragging = true
        else if (abs(delta.y) > slop) cancel()
    }

    private fun cancel() { cancelled = true }

    fun destination(point: Offset, size: IntSize, direction: LayoutDirection): Int? {
        if (cancelled || !dragging || point.x < 0f || point.x >= size.width ||
            point.y < 0f || point.y >= size.height) return null
        val index = (point.x * 4 / size.width).toInt().coerceIn(0, 3)
        return if (direction == LayoutDirection.Rtl) 3 - index else index
    }
}

private fun Modifier.dockGestures(
    touch: FeedLensTouch,
    direction: LayoutDirection,
    enabled: Boolean,
    onDrop: (Int) -> Unit,
) = pointerInput(touch, direction, enabled) {
    if (!enabled) return@pointerInput
    awaitEachGesture {
        val down = awaitFirstDown(pass = PointerEventPass.Initial)
        val drag = DockDrag(down.position, viewConfiguration.touchSlop)
        touch.press(down.position.x / size.width.coerceAtLeast(1))
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.isConsumed || event.changes.size > 1) {
                    change.consume()
                    break
                }
                touch.position = change.position.x / size.width.coerceAtLeast(1)
                drag.move(change.position)
                if (drag.dragging || drag.cancelled) change.consume()
                if (drag.cancelled) break
                if (!change.pressed) {
                    drag.destination(change.position, size, direction)?.let(onDrop)
                    break
                }
            }
        } finally {
            touch.release()
        }
    }
}

// Segment selection is owned by selectable and its horizontal drag detector.
private fun Modifier.observeLensPosition(touch: FeedLensTouch) = pointerInput(touch) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        touch.press(down.position.x / size.width.coerceAtLeast(1))
        try {
            do {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                touch.position = change.position.x / size.width.coerceAtLeast(1)
            } while (change.pressed)
        } finally {
            touch.release()
        }
    }
}

@Composable
private fun feedLiquidSurface(
    backdrop: HazeState?,
    shape: ContinuousRoundedCornerShape,
    lens: Boolean,
): DinoGlassSpec {
    val colors = dinoSettings
    val tint = if (lens) colors.accent.copy(alpha = .06f) else colors.surface.copy(alpha = .13f)
    val role = if (lens) DinoGlassRole.Segment else DinoGlassRole.Dock
    if (backdrop == null) {
        return DinoGlassSpec(null, shape, tint, role,
            Modifier.clip(shape).background(if (lens) colors.divider else colors.surface))
    }
    val input = remember(backdrop) {
        HazeInput.Sources(backdrop, retention = HazeSourceRetention.ClearWhenUnavailable)
    }
    val style = remember(colors, shape, lens) {
        GlassStyle.clear.then {
            shape(shape)
            backgroundColor(colors.surface)
            fallbackColor(if (lens) colors.divider else colors.surface)
            tint(tint)
            optics {
                copy(
                    blurRadius = OpticalSizeValue.Fixed(if (lens) 1.25.dp else 2.5.dp),
                    refractionProfile = RefractionProfile.Edge(if (lens) 5.dp else 14.dp),
                    refractionDisplacement = if (lens) 7.dp else 22.dp,
                )
            }
            specularIntensity(if (lens) .72f else .85f)
            rimHighlight(.65f, 1.dp, .72f)
        }
    }
    return DinoGlassSpec(backdrop, shape, tint, role, Modifier.hazeGlass(input, style))
}
