package com.dino.message.profilefeature.presentation.viewmodel

import com.dino.message.corefeature.domain.model.AppLanguage

internal data class ProfileSettingsUiState(
    val language: AppLanguage = AppLanguage.Farsi,
    val showDeleteAccountDialog: Boolean = false,
    val deleteAccountLoading: Boolean = false,
    val deleteAccountError: String? = null,
    val logoutLoading: Boolean = false,
) {
    val accountActionInProgress: Boolean get() = deleteAccountLoading || logoutLoading
}
