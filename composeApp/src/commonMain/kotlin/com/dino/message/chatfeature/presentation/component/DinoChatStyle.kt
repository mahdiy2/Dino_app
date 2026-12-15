package com.dino.message.chatfeature.presentation.component

import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import dev.chrisbanes.haze.HazeState
import com.dino.message.corefeature.presentation.ui.dino.DinoGlassIconButton
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoComposerBackdrop
import com.dino.message.corefeature.presentation.ui.dino.dinoToolbarControlGlass

internal val LocalDinoChatStyle = staticCompositionLocalOf { false }

@Composable
internal fun ChatControl(
    label: String,
    onClick: () -> Unit,
    colors: IconButtonColors,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backdrop: HazeState? = LocalDinoComposerBackdrop.current,
    content: @Composable () -> Unit,
) {
    if (LocalDinoChatStyle.current) {
        DinoGlassIconButton(
            label = label,
            onClick = onClick,
            material = dinoToolbarControlGlass(backdrop),
            modifier = modifier,
            enabled = enabled,
            liquidPress = true,
            content = content,
        )
    } else {
        IconButton(onClick = onClick, modifier = modifier, enabled = enabled, colors = colors, content = content)
    }
}
