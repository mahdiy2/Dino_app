package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.settings_icon_back
import com.dino.message.corefeature.presentation.util.sharedBackIconModifier
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun DinoSettingsPage(
    title: String,
    listState: LazyListState,
    onBack: () -> Unit,
    backHistory: DinoBackHistory?,
    onRefresh: (() -> Unit)? = null,
    captureAlertBackdrop: Boolean = false,
    glassBackHistory: Boolean = false,
    compactTitleTag: String = "settings_toolbar_title",
    bottomEdgeToEdge: Boolean = false,
    content: @Composable (Dp, DinoSettingsHeaderScroll) -> Unit,
) {
    val header = rememberDinoSettingsHeaderScroll(listState)
    DinoToolbarScreen(
        title = title,
        onBack = onBack,
        onRefresh = onRefresh,
        collapsingTitle = header,
        liquidControls = true,
        backHistory = backHistory,
        captureAlertBackdrop = captureAlertBackdrop,
        glassBackHistory = glassBackHistory,
        compactTitleTag = compactTitleTag,
        bottomEdgeToEdge = bottomEdgeToEdge,
        backIcon = {
            Image(
                painterResource(Res.drawable.settings_icon_back),
                contentDescription = null,
                modifier = sharedBackIconModifier().size(22.dp),
                colorFilter = ColorFilter.tint(dinoSettings.accent),
            )
        },
    ) { inset -> content(inset, header) }
}
