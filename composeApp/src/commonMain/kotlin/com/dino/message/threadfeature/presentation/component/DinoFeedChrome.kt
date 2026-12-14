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
import androidx.compose.runtime.*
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
        Box(Modifier.matchParentSize().dinoToolbarBackdrop(haze, LocalDinoBackdropMode.current, colors))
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
                glass = Modifier.dinoToolbarControlGlass(haze),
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
            Box(
                Modifier.align(Alignment.CenterStart).width(railWidth).requiredHeight(railHeight)
                    .feedLiquidSurface(haze, railShape, lens = false),
            )
            if (railAlpha > 0f) {
                Row(
                    Modifier.align(Alignment.CenterStart).width(capsuleWidth).height(62.dp)
                        .graphicsLayer { alpha = railAlpha },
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
            }
            if (compactAlpha > 0f) {
                DinoGlassIconButton(
                    stringResource(Res.string.settings_history_feed), onExpand, Modifier,
                    Modifier.align(Alignment.CenterStart).graphicsLayer { alpha = compactAlpha },
                    liquidPress = true, compactPress = true, enabled = compact,
                    groupInteractions = railInteractions,
                ) { Icon(painterResource(Res.drawable.ic_dino), null, Modifier.size(22.dp), tint = colors.text) }
            }
            DinoGlassIconButton(
                stringResource(Res.string.create), onCreate,
                Modifier.feedLiquidSurface(haze, createShape, lens = false),
                Modifier.align(Alignment.CenterEnd).size(animatedHeight).testTag("feed_create"),
                liquidPress = true, compactPress = true,
            ) { DinoIcon(AppIcons.Add, tint = colors.accent) }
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
        compactPress = true, enabled = !compact, groupInteractions = interactions,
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
    BoxWithConstraints(modifier.clip(shape).background(dinoSettings.surface).padding(2.dp)) {
        val width = maxWidth / modes.size
        val selection = preview ?: modes.indexOfFirst { it.first == mode }.coerceAtLeast(0)
        val offset by animateDpAsState(
            width * selection,
            if (reduceMotion || preview != null) snap() else spring(dampingRatio = .8f, stiffness = 438.64908f),
            label = "feed segment lens",
        )
        // A stationary optical layer lets the lens refract the track without blurring the labels.
        Box(Modifier.matchParentSize().conversationToolbarBackdropSource(segmentBackdrop)) {
            Box(Modifier.matchParentSize().background(dinoSettings.surface))
            for (index in 1 until modes.size) {
                Box(
                    Modifier.align(Alignment.CenterStart).offset(x = width * index)
                        .width(1.dp).fillMaxHeight(.46f)
                        .background(dinoSettings.divider.copy(alpha = .7f)),
                )
            }
        }
        Box(Modifier.matchParentSize()) {
            Box(
                Modifier.offset(x = offset).fillMaxHeight().width(width)
                    .feedLiquidSurface(segmentBackdrop, lensShape, lens = true),
            )
        }
        Row(
            Modifier.fillMaxWidth().selectableGroup().pointerInput(direction) {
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


// Haze renders the capsule optics on each lobe. The demo's native contact
// shader couples lobes in one field, which the Haze style API does not expose.
@Composable
private fun Modifier.feedLiquidSurface(
    backdrop: HazeState?,
    shape: ContinuousRoundedCornerShape,
    lens: Boolean,
): Modifier {
    val colors = dinoSettings
    if (backdrop == null) {
        return clip(shape).background(if (lens) colors.divider else colors.surface)
    }
    val input = remember(backdrop) {
        HazeInput.Sources(backdrop, retention = HazeSourceRetention.ClearWhenUnavailable)
    }
    val style = remember(colors, shape, lens) {
        GlassStyle.clear.then {
            shape(shape)
            backgroundColor(colors.surface)
            fallbackColor(if (lens) colors.divider else colors.surface)
            tint(if (lens) colors.accent.copy(alpha = .06f) else colors.surface.copy(alpha = .13f))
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
    return hazeGlass(input, style)
}
