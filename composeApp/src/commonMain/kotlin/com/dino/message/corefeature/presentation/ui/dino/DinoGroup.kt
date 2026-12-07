package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape

internal val DinoGroupShape = ContinuousRoundedCornerShape(26.dp)

@Composable
internal fun DinoGroup(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier) {
        if (title != null) DinoSectionTitle(title)
        Column(Modifier.fillMaxWidth().clip(DinoGroupShape).background(dinoSettings.surface), content = content)
    }
}
