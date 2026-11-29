package com.dino.message.authfeature.presentation.viewmodel

import androidx.compose.runtime.mutableStateOf
import com.dino.message.authfeature.domain.usecase.ConfirmRegistrationUseCase
import com.dino.message.authfeature.domain.usecase.GetKeyStatusUseCase
import com.dino.message.authfeature.domain.usecase.LoginUseCase
import com.dino.message.authfeature.domain.util.RegistrationConfirmation
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.model.AppStringKey
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.navigation.verifiedBackup
import com.dino.message.corefeature.presentation.util.PopBackStackLevel
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class PrivateKeyAlertScreenViewModel constructor(
    private val stringResolver: StringResolver,
    uiEventBus: UiEventBus,
    private val confirmRegistrationUseCase: ConfirmRegistrationUseCase,
    private val authSessionStore: AuthSessionStore,
    private val loginUseCase: LoginUseCase,
    private val getKeyStatusUseCase: GetKeyStatusUseCase,
    private val messageCrypto: MessageCrypto,
) : ScopedStateHolder(), HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    val confirmLoadingState = mutableStateOf(false)
    val confirmErrorMessage = mutableStateOf<String?>(null)
    val requiresPassword = mutableStateOf(false)

    fun getPendingPrivateKey() = authSessionStore.getPendingPrivateKey()

    fun confirm(password: String) {
        if (confirmLoadingState.value) return
        val registrationId = authSessionStore.getPendingRegistrationId()
        if (registrationId.isNullOrBlank() || getPendingPrivateKey().isNullOrBlank()) {
            navigateToRegisterScreenAndResetPending()
            return
        }

        confirmLoadingState.value = true
        confirmErrorMessage.value = null
        viewModelScope.launch {
            try {
                if (requiresPassword.value) {
                    verifyConfirmedAccount(password)
                } else {
                    val result = confirmRegistrationUseCase.execute(registrationId).first { it !is Resource.Loading }
                    when (result) {
                        is Resource.Success -> finishRegistration()
                        is Resource.Error -> when (RegistrationConfirmation.fromStatus(result.httpStatus)) {
                            RegistrationConfirmation.Expired -> {
                                val username = authSessionStore.getPendingRegistrationUsername().orEmpty()
                                openRegistration(AppRoute.Register(expiredUsername = username))
                            }
                            RegistrationConfirmation.VerifyAccount -> {
                                requiresPassword.value = true
                                confirmErrorMessage.value = result.message.resolveWith(stringResolver)
                            }
                            else -> confirmErrorMessage.value = result.message.resolveWith(stringResolver)
                        }
                        is Resource.Loading -> Unit
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                confirmErrorMessage.value = stringResolver.resolve(AppStringKey.UnknownErrorOccurred)
            } finally {
                confirmLoadingState.value = false
            }
        }
    }

    private suspend fun verifyConfirmedAccount(password: String) {
        val username = authSessionStore.getPendingRegistrationUsername()
        val privateKey = getPendingPrivateKey()
        if (username.isNullOrBlank() || privateKey.isNullOrBlank()) {
            confirmErrorMessage.value = stringResolver.resolve(AppStringKey.LoginKeyRecoveryFailed)
            return
        }
        when (val login = loginUseCase.execute(username, password).first { it !is Resource.Loading }) {
            is Resource.Success -> {
                val result = getKeyStatusUseCase.execute(login.data.accessToken).first { it !is Resource.Loading }
                val serverKey = (result as? Resource.Success)?.data
                    ?.takeIf { it.username == username }?.publicKey
                if (serverKey != null && verifiedBackup(messageCrypto, serverKey, privateKey) != null) {
                    authSessionStore.savePendingPublicKey(serverKey)
                    finishRegistration()
                } else {
                    confirmErrorMessage.value = (result as? Resource.Error)?.message?.resolveWith(stringResolver)
                        ?: stringResolver.resolve(AppStringKey.LoginKeyRecoveryFailed)
                }
            }
            is Resource.Error -> confirmErrorMessage.value = login.message.resolveWith(stringResolver)
            is Resource.Loading -> Unit
        }
    }

    fun navigateToRegisterScreenAndResetPending() {
        if (confirmLoadingState.value) return
        openRegistration(AppRoute.Register())
    }

    private fun openRegistration(route: AppRoute.Register) {
        authSessionStore.clearPendingRegistration()
        navigateWithPopBackStackToDestination(route, viewModelScope, PopBackStackLevel.ALL)
    }

    private suspend fun finishRegistration() {
        withContext(Dispatchers.Default) { authSessionStore.finalizePendingRegistration() }
        navigateWithPopBackStackToDestination(AppRoute.Login, viewModelScope, PopBackStackLevel.ALL)
    }
}
