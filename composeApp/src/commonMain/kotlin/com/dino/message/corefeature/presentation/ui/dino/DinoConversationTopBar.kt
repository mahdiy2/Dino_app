package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.back
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.util.sharedBackIconModifier
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import org.jetbrains.compose.resources.stringResource

internal val LocalDinoComposerBackdrop = staticCompositionLocalOf<HazeState?> { null }

@Composable
internal fun Modifier.conversationToolbarBackdropSource(haze: HazeState?): Modifier =
    dinoGlassSource(haze)

@Composable
internal fun DinoConversationTopBar(
    onBack: () -> Unit,
    haze: HazeState?,
    action: DinoToolbarAction,
    centered: Boolean = false,
    actionEnabled: Boolean = true,
    onActionAnchor: ((Rect) -> Unit)? = null,
    title: @Composable () -> Unit,
) {
    val colors = dinoSettings
    val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    val glass = dinoToolbarControlGlass(haze)
    Box(
        Modifier.fillMaxWidth().then(if (centered) Modifier.heightIn(min = 146.dp) else Modifier),
    ) {
        DinoToolbarBackdrop(haze, Modifier.matchParentSize())
        Row(
            Modifier.fillMaxWidth().align(Alignment.Center).windowInsetsPadding(insets)
                .heightIn(min = if (centered) 104.dp else 64.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DinoGlassIconButton(
                label = stringResource(Res.string.back),
                onClick = onBack,
                material = glass,
                liquidPress = true,
            ) { DinoIcon(AppIcons.ArrowBackIosNew, sharedBackIconModifier(), colors.accent) }
            Box(
                Modifier.weight(1f),
                contentAlignment = if (centered) Alignment.Center else Alignment.CenterStart,
            ) { title() }
            DinoGlassIconButton(
                label = action.label,
                onClick = action.onClick,
                material = glass,
                modifier = action.modifier.onGloballyPositioned { onActionAnchor?.invoke(it.boundsInRoot()) },
                liquidPress = true,
                enabled = actionEnabled,
                content = action.icon,
            )
        }
    }
}

@Composable
internal fun DinoComposerMaterial(
    modifier: Modifier,
    backdrop: HazeState? = LocalDinoComposerBackdrop.current,
    solidBackdrop: Color? = null,
) {
    val colors = dinoSettings
    val shape = ContinuousRoundedCornerShape(24.dp)
    DinoGlassSurface(
        DinoGlassSpec(
            backdrop, shape, colors.surface.copy(alpha = .64f), DinoGlassRole.Control,
            Modifier.background(colors.surface, shape), solidBackdrop = solidBackdrop,
        ),
        modifier,
    )
}

@Composable
internal fun DinoConversationComposerBackdrop(
    haze: HazeState?,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxWidth()) {
        DinoToolbarBackdrop(haze, Modifier.matchParentSize(), bottomEdge = true)
        CompositionLocalProvider(LocalDinoComposerBackdrop provides haze, content = content)
    }
}
