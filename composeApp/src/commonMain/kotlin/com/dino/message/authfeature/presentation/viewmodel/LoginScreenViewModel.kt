package com.dino.message.authfeature.presentation.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dino.message.corefeature.domain.model.AppStringKey
import com.dino.message.authfeature.domain.model.LoginUser
import com.dino.message.authfeature.domain.usecase.LoginUseCase
import com.dino.message.authfeature.domain.usecase.SyncDeviceIdUseCase
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.domain.notification.NotificationSocketConnection
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.domain.settings.AppSettingsStore
import com.dino.message.corefeature.presentation.util.PopBackStackLevel
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.navigation.ActiveMessagingKeyChanged
import com.dino.message.corefeature.presentation.navigation.StoredAccountKeyRecovery
import kotlinx.coroutines.CancellationException

class LoginScreenViewModel constructor(
    private val stringResolver: StringResolver,
    uiEventBus: UiEventBus,
    private val authSessionStore: AuthSessionStore,
    private val appSettingsStore: AppSettingsStore,
    private val loginUseCase: LoginUseCase,
    private val keyRecovery: StoredAccountKeyRecovery,
    private val syncDeviceIdUseCase: SyncDeviceIdUseCase,
    private val notificationSocketConnection: NotificationSocketConnection,
    ) : ScopedStateHolder(),
    HaveUIEvent by HaveUIEventImpl(uiEventBus){

    val userName = mutableStateOf("")
    val password = mutableStateOf("")

    val loginLoadingState = mutableStateOf(false)
    val loginErrorMessage = mutableStateOf<String?>(null)

    val usernameTextFieldIsError = mutableStateOf(false)
    val passwordTextFieldIsError = mutableStateOf(false)
    val currentLanguage: Flow<AppLanguage> = appSettingsStore.getLanguage()

    private data class PendingLogin(
        val username: String,
        val tokens: LoginUser,
        val expectedKey: String?,
        val password: String,
    )

    private var pendingLogin by mutableStateOf<PendingLogin?>(null)
    val needsKeySwitch: Boolean get() = pendingLogin != null

    private fun login(username: String, pass: String) = runLogin {
        when (val result = loginUseCase.execute(username, pass).first { it !is Resource.Loading }) {
            is Resource.Success -> {
                password.value = ""
                val expected = try {
                    keyRecovery.checkForSignIn(username, result.data.accessToken)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    keyRecovery.openReadOnlySession(username, result.data.accessToken)
                    null
                }
                val candidate = PendingLogin(username, result.data, expected, pass)
                if (expected == null) finishLogin(candidate) else pendingLogin = candidate
            }
            is Resource.Error -> {
                loginErrorMessage.value = result.message.resolveWith(stringResolver)
                usernameTextFieldIsError.value = true
                passwordTextFieldIsError.value = true
            }
            is Resource.Loading -> Unit
        }
    }

    fun useThisPhone() {
        val candidate = pendingLogin ?: return
        runLogin {
            try {
                keyRecovery.replaceOnSignIn(
                    candidate.username, candidate.tokens.accessToken, checkNotNull(candidate.expectedKey), candidate.password,
                )
                finishLogin(candidate)
            } catch (_: ActiveMessagingKeyChanged) {
                val current = keyRecovery.checkForSignIn(candidate.username, candidate.tokens.accessToken)
                if (current == null) finishLogin(candidate)
                else {
                    pendingLogin = candidate.copy(expectedKey = current)
                    loginErrorMessage.value = stringResolver.resolve(AppStringKey.LoginKeyRecoveryFailed)
                }
            }
        }
    }

    fun continueWithoutSwitch() {
        val candidate = pendingLogin ?: return
        runLogin {
            keyRecovery.openReadOnlySession(candidate.username, candidate.tokens.accessToken)
            finishLogin(candidate)
        }
    }

    private fun runLogin(operation: suspend () -> Unit) {
        if (loginLoadingState.value) return
        loginLoadingState.value = true
        loginErrorMessage.value = null
        viewModelScope.launch {
            try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                loginErrorMessage.value = stringResolver.resolve(AppStringKey.LoginKeyRecoveryFailed)
            } finally {
                loginLoadingState.value = false
            }
        }
    }

    private fun finishLogin(candidate: PendingLogin) {
        authSessionStore.setUsername(candidate.username)
        authSessionStore.setToken(candidate.tokens.accessToken)
        authSessionStore.setRefreshToken(candidate.tokens.refreshToken)
        authSessionStore.setUserLogIn(true)
        pendingLogin = null
        syncDeviceIdBestEffort()
        notificationSocketConnection.connect(candidate.tokens.accessToken)
        navigateToMainScreen()
    }

    fun usernameOnValueChange(value: String){
        usernameTextFieldIsError.value = false
        passwordTextFieldIsError.value = false
        loginErrorMessage.value = null
        userName.value = value
    }

    fun passwordOnValueChange(value: String){
        usernameTextFieldIsError.value = false
        passwordTextFieldIsError.value = false
        loginErrorMessage.value = null
        password.value = value
    }

    fun onLoginBtnClicked(){
        if (loginLoadingState.value) return
        loginErrorMessage.value = null
        login(userName.value.trim(), password.value)
    }

    fun toggleLanguage() {
        viewModelScope.launch {
            val nextLanguage = when (appSettingsStore.getLanguage().first()) {
                AppLanguage.Farsi -> AppLanguage.English
                AppLanguage.English -> AppLanguage.Farsi
            }
            appSettingsStore.saveLanguage(nextLanguage)
        }
    }

    fun navigateToRegisterScreen(){
        navigateToDestination(AppRoute.Register(), viewModelScope)
    }

    fun navigateToMainScreen(){
        navigateWithPopBackStackToDestination(
            AppRoute.Thread,
            viewModelScope,
            PopBackStackLevel.ALL
        )
    }

    private fun syncDeviceIdBestEffort() = viewModelScope.launch {
        syncDeviceIdUseCase.execute().collect { _ -> }
    }
}
