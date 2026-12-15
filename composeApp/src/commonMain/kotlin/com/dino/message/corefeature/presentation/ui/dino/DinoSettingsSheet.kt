package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.platform.PlatformBackHandler
import com.composeunstyled.DragIndication
import com.composeunstyled.Scrim
import com.composeunstyled.Sheet
import com.composeunstyled.SheetDetent
import com.composeunstyled.UnstyledModalBottomSheet
import com.composeunstyled.rememberModalBottomSheetState
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape

@Composable
internal fun DinoSettingsSheet(
    title: String,
    closeLabel: String,
    onDismiss: () -> Unit,
    avoidKeyboard: Boolean = false,
    content: @Composable (PaddingValues) -> Unit,
) {
    val reduceMotion = dinoReduceMotion()
    val state = rememberModalBottomSheetState(
        initialDetent = SheetDetent.Hidden,
        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = 0.86f, stiffness = 350f),
    )
    val scope = rememberCoroutineScope()
    val currentDismiss by rememberUpdatedState(onDismiss)
    var closeRequested by remember { mutableStateOf(false) }
    var finishRequested by remember { mutableStateOf(false) }
    fun finishAfterExit() {
        if (finishRequested) return
        finishRequested = true
        closeRequested = true
        scope.launch {
            snapshotFlow { state.currentDetent == SheetDetent.Hidden && state.isIdle }.first { it }
            currentDismiss()
        }
    }
    fun close() {
        if (closeRequested) return
        closeRequested = true
        scope.launch {
            state.animateTo(SheetDetent.Hidden)
            finishAfterExit()
        }
    }
    PlatformBackHandler(state.currentDetent != SheetDetent.Hidden) { close() }
    LaunchedEffect(state) { state.animateTo(SheetDetent.FullyExpanded) }
    val scrimTiming = if (reduceMotion) snap<Float>() else tween(220)
    UnstyledModalBottomSheet(
        state = state,
        onDismiss = ::finishAfterExit,
        overlay = { Scrim(scrimColor = Color.Black.copy(alpha = 0.36f), enter = fadeIn(scrimTiming), exit = fadeOut(scrimTiming)) },
    ) {
        val colors = dinoSettings
        val mode = LocalDinoBackdropMode.current
        val density = LocalDensity.current
        val safe = WindowInsets.safeDrawing
        val shape = remember { ContinuousRoundedCornerShape(topStart = 34.dp, topEnd = 34.dp) }
        BoxWithConstraints(
            Modifier.fillMaxSize().then(if (avoidKeyboard) Modifier.imePadding() else Modifier),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val safeHeight = maxHeight - with(density) { safe.getTop(this).toDp() }
            Sheet(
                Modifier.widthIn(max = 620.dp).fillMaxWidth().height((safeHeight - 8.dp).coerceAtLeast(1.dp))
                    .testTag("settings_sheet").clip(shape).background(colors.background)
                    .windowInsetsPadding(safe.only(WindowInsetsSides.Horizontal))
                    .semantics { paneTitle = title },
            ) {
                val haze = if (mode == DinoBackdropMode.Masked || mode == DinoBackdropMode.Progressive) rememberHazeState() else null
                var headerHeight by remember { mutableIntStateOf(0) }
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().dinoGlassSource(haze)) {
                        content(PaddingValues(
                            start = 16.dp, end = 16.dp,
                            top = with(density) { headerHeight.toDp() } + 8.dp,
                            bottom = with(density) { safe.getBottom(this).toDp() } + 16.dp,
                        ))
                    }
                    Box(Modifier.fillMaxWidth().onSizeChanged { headerHeight = it.height }) {
                        if (haze == null) Box(Modifier.matchParentSize().background(colors.background))
                        else DinoToolbarBackdrop(haze, Modifier.matchParentSize())
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.Center) {
                                DragIndication(Modifier.width(56.dp).height(4.dp).clip(CircleShape)
                                    .background(colors.secondary.copy(alpha = 0.44f)))
                            }
                            Box(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                                    .heightIn(min = DinoToolbarControlSize),
                            ) {
                                BasicText(
                                    text = title,
                                    modifier = Modifier.align(Alignment.Center)
                                        .padding(horizontal = DinoToolbarControlSize + 8.dp)
                                        .semantics { heading() },
                                    style = dinoTextStyle(DinoTextStyle.Title).copy(
                                        color = colors.text, textAlign = TextAlign.Center,
                                    ),
                                )
                                DinoGlassIconButton(
                                    label = closeLabel,
                                    onClick = ::close,
                                    material = dinoToolbarControlGlass(haze, liquid = false),
                                    modifier = Modifier.align(Alignment.CenterEnd),
                                    enabled = !closeRequested,
                                ) {
                                    DinoIcon(AppIcons.Close, tint = colors.text)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
