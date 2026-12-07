package com.dino.message.profilefeature.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.ui.dino.*
import kotlinx.coroutines.delay

@Composable
internal fun CenteredProgress() {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { DinoProgress() }
}

@Composable
internal fun SettingsFeedback(state: SnackbarHostState, modifier: Modifier) {
    val data = state.currentSnackbarData ?: return
    LaunchedEffect(data) {
        delay(4000)
        data.dismiss()
    }
    Box(modifier.padding(12.dp).widthIn(max = 440.dp)
        .clip(DinoGroupShape).background(dinoSettings.surface).padding(16.dp)) {
        DinoStatus(data.visuals.message)
    }
}
