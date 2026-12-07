package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composeunstyled.DialogPanel
import com.composeunstyled.Scrim
import com.composeunstyled.UnstyledDialog
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.platform.PlatformBackHandler
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass
import kotlin.math.exp

internal val LocalDinoAlertBackdrop = staticCompositionLocalOf<HazeState?> { null }
internal const val DinoAlertDurationMillis = 404

// Glasmio's critically damped alert curve, expressed as a finite settling interval.
internal val DinoAlertTiming = Easing { fraction ->
    if (fraction <= 0f || fraction >= 1f) fraction else {
        val position = 22.854984466344746 * DinoAlertDurationMillis / 1000.0 * fraction
        (1.0 - (1.0 + position) * exp(-position)).toFloat()
    }
}

internal enum class DinoAlertRole { Default, Cancel, Destructive }

internal data class DinoAlertAction(
    val label: String,
    val onClick: () -> Unit,
    val role: DinoAlertRole = DinoAlertRole.Default,
    val enabled: Boolean = true,
    val busy: Boolean = false,
    val modifier: Modifier = Modifier,
    val icon: ImageVector = when (role) {
        DinoAlertRole.Default -> AppIcons.Check
        DinoAlertRole.Cancel -> AppIcons.Close
        DinoAlertRole.Destructive -> AppIcons.Delete
    },
)

@Composable
internal fun DinoSettingsAlert(
    title: String,
    onDismiss: () -> Unit,
    actions: List<DinoAlertAction>,
    visible: Boolean = true,
    busy: Boolean = false,
    body: @Composable ColumnScope.() -> Unit,
) {
    val reduceMotion = dinoReduceMotion()
    val timing = if (reduceMotion) snap<Float>() else tween(DinoAlertDurationMillis, easing = DinoAlertTiming)
    var presented by remember { mutableStateOf(false) }
    LaunchedEffect(visible) { presented = visible }
    PlatformBackHandler(presented) { if (!busy && visible) onDismiss() }
    val shape = remember { ContinuousRoundedCornerShape(34.dp) }
    UnstyledDialog(
        visible = presented,
        onDismissRequest = { if (!busy && visible) onDismiss() },
        overlay = { Scrim(scrimColor = Color.Black.copy(alpha = 0.22f), enter = fadeIn(timing), exit = fadeOut(timing)) },
    ) {
        BoxWithConstraints(
            Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            val availableHeight = maxHeight
            DialogPanel(
                modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth().heightIn(max = availableHeight)
                    .testTag("settings_alert").clip(shape).then(dinoAlertSurface(shape)),
                paneTitle = title,
                enter = fadeIn(timing) + if (reduceMotion) EnterTransition.None
                    else scaleIn(timing, initialScale = 1.2f),
                exit = fadeOut(timing),
            ) {
                Column(Modifier.padding(10.dp)) {
                    Column(
                        Modifier.weight(1f, fill = false).fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DinoText(title, Modifier.semantics { heading() }, DinoTextStyle.Title)
                        body()
                    }
                    if (actions.isNotEmpty()) {
                        DinoDivider(Modifier.padding(horizontal = 16.dp, vertical = 5.dp))
                        Column(
                            Modifier.heightIn(max = availableHeight * 0.6f)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            actions.forEach { action ->
                                DinoMenuAction(
                                    label = action.label,
                                    icon = action.icon,
                                    onClick = action.onClick,
                                    modifier = action.modifier,
                                    destructive = action.role == DinoAlertRole.Destructive,
                                    enabled = visible && !busy && action.enabled,
                                    busy = action.busy,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun dinoAlertSurface(shape: ContinuousRoundedCornerShape): Modifier {
    val colors = dinoSettings
    val haze = LocalDinoAlertBackdrop.current
    val mode = LocalDinoBackdropMode.current
    if (haze == null || mode == DinoBackdropMode.Tinted || mode == DinoBackdropMode.Opaque) {
        return Modifier.background(colors.surface.copy(alpha = if (mode == DinoBackdropMode.Opaque) 1f else 0.97f))
            .border(1.dp, colors.divider, shape)
    }
    val input = remember(haze) { HazeInput.Sources(haze, retention = HazeSourceRetention.ClearWhenUnavailable) }
    // Let Haze choose its blur fallback when the canvas cannot run the glass shader.
    val style = remember(shape, colors) {
        GlassStyle.regular.then {
            shape(shape)
            backgroundColor(colors.background)
            optics { copy(blurRadius = OpticalSizeValue.Fixed(16.dp)) }
            tint(colors.surface.copy(alpha = 0.54f))
            fallbackColor(colors.surface)
        }
    }
    return Modifier.hazeGlass(input = input, style = style)
}
