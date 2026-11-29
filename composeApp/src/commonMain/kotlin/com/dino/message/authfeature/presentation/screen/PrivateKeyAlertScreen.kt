package com.dino.message.authfeature.presentation.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.dino.message.authfeature.presentation.viewmodel.PrivateKeyAlertScreenViewModel
import com.dino.message.corefeature.presentation.navigation.MobileRegistrationConfirmation
import com.dino.message.corefeature.presentation.platform.PlatformBackHandler
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder

@Composable
fun PrivateKeyAlertScreen() {
    val viewModel = rememberStateHolder(PrivateKeyAlertScreenViewModel::class)
    val error by viewModel.confirmErrorMessage
    val busy by viewModel.confirmLoadingState
    val requiresPassword by viewModel.requiresPassword
    var privateKey by remember { mutableStateOf(viewModel.getPendingPrivateKey()) }

    PlatformBackHandler(enabled = true) {
        // Require a backup acknowledgment or an explicit return to registration.
    }

    MobileRegistrationConfirmation(
        privateKey = privateKey,
        requiresPassword = requiresPassword,
        busy = busy,
        error = error,
        onConfirm = viewModel::confirm,
        onBack = viewModel::navigateToRegisterScreenAndResetPending,
        onRetryPrivateKey = { privateKey = viewModel.getPendingPrivateKey() },
    )
}
