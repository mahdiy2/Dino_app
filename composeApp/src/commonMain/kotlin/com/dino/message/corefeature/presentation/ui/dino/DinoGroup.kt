package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

internal val DinoGroupShape = RoundedCornerShape(14.dp)

@Composable
internal fun DinoGroup(
    title: String? = null,
    shape: Shape = DinoGroupShape,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        if (title != null) DinoSectionTitle(title)
        Column(Modifier.fillMaxWidth().clip(shape).background(dinoSettings.surface), content = content)
    }
}
