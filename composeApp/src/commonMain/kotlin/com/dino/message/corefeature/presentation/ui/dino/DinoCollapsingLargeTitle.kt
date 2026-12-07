package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
internal fun DinoCollapsingLargeTitle(title: String, scroll: DinoSettingsHeaderScroll, testTag: String) {
    val direction = LocalLayoutDirection.current
    val allowBlur = LocalDinoBackdropMode.current.let {
        it == DinoBackdropMode.Progressive || it == DinoBackdropMode.Masked
    }
    val semantics = if (scroll.collapsed.value) {
        Modifier.clearAndSetSemantics { hideFromAccessibility() }
    } else {
        Modifier.testTag(testTag).semantics { heading() }
    }
    DinoText(
        text = title,
        modifier = Modifier.fillMaxWidth()
            .graphicsLayer {
                val progress = scroll.titleProgress.value.coerceIn(0f, 1f)
                alpha = 1f - progress
                scaleX = 1f - 0.04f * progress
                scaleY = scaleX
                transformOrigin = TransformOrigin(
                    pivotFractionX = if (direction == LayoutDirection.Ltr) 0f else 1f,
                    pivotFractionY = 0.5f,
                )
                val radius = 6.dp.toPx() * progress
                renderEffect = if (allowBlur && radius >= 0.5f && progress < 1f) {
                    BlurEffect(radius, radius, TileMode.Clamp)
                } else null
            }
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .then(semantics),
        style = DinoTextStyle.LargeTitle,
    )
}
