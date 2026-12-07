package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

@Composable
internal fun DinoStatus(message: String, error: Boolean = false) {
    DinoText(
        message,
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        DinoTextStyle.Detail,
        if (error) dinoSettings.danger else dinoSettings.secondary,
    )
}
