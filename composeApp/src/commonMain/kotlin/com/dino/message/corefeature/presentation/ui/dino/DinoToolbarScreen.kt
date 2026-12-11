package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.back
import com.dino.message.composeapp.generated.resources.refresh
import com.dino.message.composeapp.generated.resources.settings_back_history
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.util.sharedBackIconModifier
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import org.jetbrains.compose.resources.stringResource

enum class DinoBackdropMode { Tinted, Opaque, Masked, Progressive }

val LocalDinoBackdropMode = compositionLocalOf { DinoBackdropMode.Tinted }

internal enum class DinoGlassRim { Uniform, Directional, Feathered }

internal val LocalDinoGlassRim = staticCompositionLocalOf { DinoGlassRim.Directional }

private val TrayFadeHeight = 24.dp

internal data class DinoToolbarAction(
    val label: String,
    val onClick: () -> Unit,
    val modifier: Modifier = Modifier,
    val icon: @Composable () -> Unit,
)

@Composable
internal fun DinoToolbarScreen(
    title: String,
    onBack: () -> Unit,
    onRefresh: (() -> Unit)? = null,
    collapsingTitle: DinoSettingsHeaderScroll? = null,
    liquidControls: Boolean = false,
    backHistory: DinoBackHistory? = null,
    captureAlertBackdrop: Boolean = false,
    glassBackHistory: Boolean = false,
    trailingAction: DinoToolbarAction? = null,
    compactTitleTag: String = "settings_toolbar_title",
    compactTitleMaxLines: Int = Int.MAX_VALUE,
    bottomEdgeToEdge: Boolean = false,
    overlay: @Composable (HazeState?) -> Unit = {},
    backIcon: @Composable () -> Unit = {
        DinoIcon(AppIcons.ArrowBackIosNew, sharedBackIconModifier(), dinoSettings.accent)
    },
    content: @Composable (toolbarInset: Dp) -> Unit,
) {
    val colors = dinoSettings
    val mode = LocalDinoBackdropMode.current
    val alertBackdrop = LocalDinoAlertBackdrop.current.takeIf { captureAlertBackdrop }
    val haze = when (mode) {
        DinoBackdropMode.Masked, DinoBackdropMode.Progressive -> alertBackdrop ?: rememberHazeState()
        else -> null
    }
    val rim = LocalDinoGlassRim.current
    val liquidInput = if (liquidControls && haze != null) {
        remember(haze) { HazeInput.Sources(haze, retention = HazeSourceRetention.ClearWhenUnavailable) }
    } else null
    val liquidStyle = remember(colors) {
        GlassStyle.regular.then {
            shape(CircleShape)
            backgroundColor(colors.background)
            tint(colors.surface.copy(alpha = 0.30f))
            fallbackColor(colors.surface.copy(alpha = 0.94f))
        }
    }
    val density = LocalDensity.current
    val safeDrawing = WindowInsets.safeDrawing
    val direction = LocalLayoutDirection.current
    val toolbarSideInset = with(density) {
        maxOf(safeDrawing.getLeft(this, direction), safeDrawing.getRight(this, direction)).toDp()
    }
    val topInsets = safeDrawing.only(WindowInsetsSides.Top)
    val contentInsetSides = if (bottomEdgeToEdge) WindowInsetsSides.Horizontal
        else WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
    var toolbarHeight by remember { mutableIntStateOf(0) }
    val toolbarInset = with(density) {
        if (toolbarHeight == 0) topInsets.getTop(this).toDp() + DinoToolbarControlSize + 12.dp
        else toolbarHeight.toDp()
    }

    Box(Modifier.fillMaxSize()) {
        // Keep the entire background in the source while the rows scroll under the status bar.
        Box(
            Modifier.fillMaxSize()
                .then(if (haze == null) Modifier else Modifier.hazeSource(haze))
                .background(colors.background)
                .windowInsetsPadding(safeDrawing.only(contentInsetSides)),
        ) {
            content(toolbarInset)
        }
        Box(
            Modifier.fillMaxWidth()
                .height(toolbarInset + if (mode == DinoBackdropMode.Opaque) 0.dp else TrayFadeHeight)
                .then(if (collapsingTitle != null && mode != DinoBackdropMode.Opaque) {
                    Modifier.graphicsLayer { alpha = collapsingTitle.edgeProgress.value }
                } else Modifier)
                .dinoToolbarBackdrop(haze, mode, colors),
        )
        Box(
            Modifier.fillMaxWidth()
                .onSizeChanged { toolbarHeight = it.height }
                .windowInsetsPadding(topInsets)
                .padding(horizontal = 12.dp + toolbarSideInset, vertical = 6.dp),
        ) {
            val glass = if (liquidInput != null) {
                Modifier.hazeGlass(input = liquidInput, style = liquidStyle)
            } else {
                Modifier.dinoControlGlass(haze, mode, colors, rim)
            }
            val backLabel = stringResource(Res.string.back)
            val historyLabel = stringResource(Res.string.settings_back_history)
            val history = backHistory?.takeIf { it.items.isNotEmpty() }
            var historyOpen by remember { mutableStateOf(false) }
            val currentHistory by rememberUpdatedState(history)
            val touchSlop = LocalViewConfiguration.current.touchSlop
            val drag = remember(touchSlop) {
                DinoBackHistoryDrag(touchSlop) { id ->
                    if (historyOpen) {
                        historyOpen = false
                        currentHistory?.onSelect?.invoke(id)
                    }
                }
            }
            LaunchedEffect(history == null) {
                if (history == null) {
                    historyOpen = false
                    drag.cancel()
                }
            }
            Box(Modifier.align(Alignment.CenterStart)) {
                DinoGlassIconButton(
                    label = backLabel,
                    onClick = onBack,
                    liquidPress = liquidControls,
                    glass = glass,
                    longClickLabel = historyLabel.takeIf { history != null },
                    onLongClick = if (history != null) ({
                        drag.open()
                        historyOpen = true
                    }) else null,
                    historyDrag = drag.takeIf { history != null },
                    content = backIcon,
                )
                if (history != null) {
                    DinoBackHistoryMenu(
                        title = historyLabel,
                        items = history.items,
                        expanded = historyOpen,
                        glassBackdrop = haze.takeIf { glassBackHistory },
                        onDismiss = {
                            historyOpen = false
                            drag.cancel()
                        },
                        drag = drag,
                        onSelect = { entry ->
                            historyOpen = false
                            history.onSelect(entry)
                        },
                    )
                }
            }
            Box(
                Modifier.align(Alignment.Center)
                    .padding(horizontal = DinoToolbarControlSize + 8.dp)
                    .heightIn(min = DinoToolbarControlSize)
                    .then(if (collapsingTitle == null) glass else Modifier.graphicsLayer {
                        val progress = collapsingTitle.titleProgress.value.coerceIn(0f, 1f)
                        alpha = progress
                        translationY = 4.dp.toPx() * (1f - progress)
                    })
                    .then(if (collapsingTitle == null || collapsingTitle.collapsed.value) {
                        Modifier.pointerInput(Unit) { detectTapGestures(onTap = {}) }
                    } else Modifier)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    title,
                    modifier = if (collapsingTitle == null || collapsingTitle.collapsed.value) {
                        Modifier.testTag(compactTitleTag).semantics { heading() }
                    } else {
                        Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    },
                    style = dinoTextStyle(DinoTextStyle.Title).copy(color = colors.text, textAlign = TextAlign.Center),
                    maxLines = compactTitleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val action = trailingAction ?: onRefresh?.let {
                DinoToolbarAction(stringResource(Res.string.refresh), it) {
                    DinoIcon(AppIcons.Refresh, tint = colors.accent)
                }
            }
            if (action != null) {
                DinoGlassIconButton(
                    label = action.label,
                    onClick = action.onClick,
                    glass = glass,
                    modifier = Modifier.align(Alignment.CenterEnd).then(action.modifier),
                    liquidPress = liquidControls,
                    content = action.icon,
                )
            }
        }
        overlay(haze)
    }
}
