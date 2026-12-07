package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.composeunstyled.UnstyledProgress

@Composable
internal fun DinoProgress(modifier: Modifier = Modifier.size(24.dp), color: Color = dinoSettings.accent) {
    val transition = rememberInfiniteTransition(label = "progress")
    val rotation by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(850, easing = LinearEasing)), label = "rotation",
    )
    UnstyledProgress(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            drawArc(color.copy(alpha = 0.20f), 0f, 360f, false, style = stroke)
            drawArc(color, rotation, 95f, false, style = stroke)
        }
    }
}
