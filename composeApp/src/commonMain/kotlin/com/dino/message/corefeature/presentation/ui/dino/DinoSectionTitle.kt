package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun DinoSectionTitle(title: String) {
    DinoText(
        title,
        Modifier.padding(start = 4.dp, bottom = 8.dp).semantics { heading() },
        DinoTextStyle.Detail,
        dinoSettings.secondary,
    )
}
