package com.dino.message.corefeature.presentation.screen

import androidx.compose.runtime.Composable
import com.dino.message.corefeature.presentation.navigation.PhoneMessagingSettingsDialog
import com.dino.message.corefeature.presentation.viewmodel.PrivateKeyResetDialogViewModel
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder

@Composable
fun PrivateKeyResetDialogScreen() {
    val viewModel = rememberStateHolder(PrivateKeyResetDialogViewModel::class)
    PhoneMessagingSettingsDialog(
        load = viewModel::loadStatus,
        replace = viewModel::completeReset,
        dismiss = viewModel::dismissDialog,
    )
}
