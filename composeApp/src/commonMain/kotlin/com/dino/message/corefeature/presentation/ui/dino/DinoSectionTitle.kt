package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun DinoSectionTitle(title: String) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 39.dp).padding(horizontal = 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.BottomStart,
    ) {
        DinoText(title, Modifier.semantics { heading() }, DinoTextStyle.Detail, dinoSettings.secondary)
    }
}
