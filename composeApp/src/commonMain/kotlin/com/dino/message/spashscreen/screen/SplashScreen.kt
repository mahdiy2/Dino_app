package com.dino.message.spashscreen.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.spashscreen.viewmodel.SplashViewModel

@Composable
fun SplashScreen() {
    val viewModel = rememberStateHolder(SplashViewModel::class)
    val uiState by viewModel.uiState.collectAsState()

    SplashContent(
        uiState = uiState,
        onLanguageSelected = viewModel::onLanguageSelected,
        onRetryVersionCheck = viewModel::retryVersionCheck,
    )
}
