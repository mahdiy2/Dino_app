package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape

@Composable
internal fun DinoGroupedItem(first: Boolean, last: Boolean, content: @Composable () -> Unit) {
    val shape = if (first && last) DinoGroupShape else ContinuousRoundedCornerShape(
        topStart = if (first) 26.dp else 0.dp,
        topEnd = if (first) 26.dp else 0.dp,
        bottomStart = if (last) 26.dp else 0.dp,
        bottomEnd = if (last) 26.dp else 0.dp,
    )
    Column(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(dinoSettings.surface),
    ) {
        content()
        if (!last) DinoDivider(Modifier.padding(start = 16.dp))
    }
}
