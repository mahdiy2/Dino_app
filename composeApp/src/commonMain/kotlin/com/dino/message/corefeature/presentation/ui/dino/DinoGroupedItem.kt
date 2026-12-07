package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

@Composable
internal fun DinoGroupedItem(first: Boolean, last: Boolean, content: @Composable () -> Unit) {
    val top = if (first) 14.dp else 0.dp
    val bottom = if (last) 14.dp else 0.dp
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(top, top, bottom, bottom))
            .background(dinoSettings.surface),
    ) {
        content()
        if (!last) DinoDivider(Modifier.padding(start = 16.dp))
    }
}
