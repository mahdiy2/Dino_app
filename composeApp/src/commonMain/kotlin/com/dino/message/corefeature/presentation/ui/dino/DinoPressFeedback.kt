package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance

internal val LocalDinoCommentButtonFeedback = staticCompositionLocalOf { false }

@Composable
internal fun dinoPressFeedback(interactions: MutableInteractionSource, enabled: Boolean): Boolean {
    val reduceMotion = dinoReduceMotion()
    var highlighted by remember(interactions, enabled, reduceMotion) { mutableStateOf(false) }
    if (enabled) {
        LaunchedEffect(interactions, reduceMotion) {
            var activePress: PressInteraction.Press? = null
            interactions.interactions.filterIsInstance<PressInteraction>().collectLatest { event ->
                when (event) {
                    is PressInteraction.Press -> {
                        activePress = event
                        highlighted = true
                    }
                    is PressInteraction.Release -> if (activePress == event.press) {
                        if (!reduceMotion) delay(65)
                        highlighted = false
                        activePress = null
                    }
                    is PressInteraction.Cancel -> if (activePress == event.press) {
                        highlighted = false
                        activePress = null
                    }
                }
            }
        }
    }
    return highlighted
}
