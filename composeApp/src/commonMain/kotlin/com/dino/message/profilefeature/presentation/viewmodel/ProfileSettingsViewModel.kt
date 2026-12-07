package com.dino.message.profilefeature.presentation.viewmodel

import com.dino.message.corefeature.domain.settings.AppSettingsStore
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.presentation.util.PopBackStackLevel
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.profilefeature.domain.usecase.DeleteMyAccountUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.dino.message.corefeature.presentation.navigation.AppRoute

class ProfileSettingsViewModel constructor(
    private val stringResolver: StringResolver,
    uiEventBus: UiEventBus,
    private val deleteMyAccountUseCase: DeleteMyAccountUseCase,
    private val endSession: suspend () -> Unit,
    private val dataStoreUtil: AppSettingsStore,
    private val endSessionNavigates: Boolean = false,
) : ScopedStateHolder(),
    HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    private val accountActions = MutableStateFlow(ProfileSettingsUiState())
    internal val uiState = combine(accountActions, dataStoreUtil.getLanguage()) { state, language ->
        state.copy(language = language)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ProfileSettingsUiState())

    fun openBlockList() {
        navigateToDestination(AppRoute.BlockList, viewModelScope)
    }

    fun openPrivateKeyResetDialog() {
        navigateToDestination(AppRoute.PrivateKeyResetDialog, viewModelScope)
    }

    fun openAboutUs() {
        navigateToDestination(AppRoute.AboutUs, viewModelScope)
    }

    fun openDeleteAccountDialog() {
        accountActions.update { state ->
            if (state.accountActionInProgress) state
            else state.copy(showDeleteAccountDialog = true, deleteAccountError = null)
        }
    }

    fun dismissDeleteAccountDialog() {
        accountActions.update { state ->
            if (state.accountActionInProgress) state
            else state.copy(showDeleteAccountDialog = false, deleteAccountError = null)
        }
    }

    fun confirmDeleteAccount() {
        val state = accountActions.value
        if (state.accountActionInProgress) return
        if (!accountActions.compareAndSet(state, state.copy(deleteAccountLoading = true, deleteAccountError = null))) return
        viewModelScope.launch {
            try {
                deleteMyAccountUseCase.execute().collect { result ->
                    when (result) {
                        is Resource.Loading -> Unit
                        is Resource.Success -> {
                            accountActions.update { it.copy(showDeleteAccountDialog = false) }
                            logoutAndClearSession()
                        }
                        is Resource.Error -> accountActions.update {
                            it.copy(deleteAccountError = result.message.resolveWith(stringResolver))
                        }
                    }
                }
            } finally {
                accountActions.update { it.copy(deleteAccountLoading = false) }
            }
        }
    }

    fun logout() {
        val state = accountActions.value
        if (state.accountActionInProgress) return
        if (!accountActions.compareAndSet(state, state.copy(logoutLoading = true, showDeleteAccountDialog = false))) return
        viewModelScope.launch {
            try {
                logoutAndClearSession()
            } finally {
                accountActions.update { it.copy(logoutLoading = false) }
            }
        }
    }

    fun setLanguage(appLanguage: AppLanguage) {
        viewModelScope.launch {
            dataStoreUtil.saveLanguage(appLanguage)
        }
    }

    private suspend fun logoutAndClearSession() {
        try {
            endSession()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            accountActions.update { it.copy(deleteAccountError = "Could not sign out. Try again.") }
            return
        }
        if (endSessionNavigates) return
        navigateWithPopBackStackToDestination(
            AppRoute.Login,
            viewModelScope,
            PopBackStackLevel.ALL
        )
    }

    fun navigateUp() {
        navigateUp(viewModelScope)
    }
}
