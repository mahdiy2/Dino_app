package com.dino.message.authfeature.presentation.viewmodel

import androidx.compose.runtime.mutableStateOf
import com.dino.message.corefeature.domain.model.AppStringKey
import com.dino.message.authfeature.domain.usecase.RegisterUseCase
import com.dino.message.authfeature.domain.usecase.ConfirmRegistrationUseCase
import com.dino.message.authfeature.domain.usecase.LoginUseCase
import com.dino.message.authfeature.domain.usecase.GetKeyStatusUseCase
import com.dino.message.authfeature.domain.util.RegistrationConfirmation
import com.dino.message.authfeature.domain.model.AccountKeyRecord
import com.dino.message.corefeature.domain.notification.NotificationSocketConnection
import com.dino.message.corefeature.presentation.navigation.StoredAccountKeyRecovery
import com.dino.message.corefeature.presentation.navigation.verifiedBackup
import com.dino.message.corefeature.domain.config.AppConfig
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.device.DeviceInfoProvider
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.domain.settings.AppSettingsStore
import com.dino.message.corefeature.domain.system.AppClock
import com.dino.message.corefeature.data.remote.util.CommonUuid
import com.dino.message.corefeature.presentation.util.PopBackStackLevel
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.dino.message.corefeature.presentation.navigation.AppRoute

class RegisterScreenViewModel constructor(
    uiEventBus: UiEventBus,
    private val registerUseCase: RegisterUseCase,
    private val authSessionStore: AuthSessionStore,
    private val appSettingsStore: AppSettingsStore,
    private val deviceIdProvider: DeviceInfoProvider,
    private val appConfig: AppConfig,
    private val stringResolver: StringResolver,
    private val messageCrypto: MessageCrypto,
    private val appClock: AppClock,
    private val confirmUseCase: ConfirmRegistrationUseCase,
    private val loginUseCase: LoginUseCase,
    private val keyStatus: GetKeyStatusUseCase,
    private val keyRecovery: StoredAccountKeyRecovery,
    private val notificationSocket: NotificationSocketConnection,
) : ScopedStateHolder(),
    HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    val userName = mutableStateOf("")
    val password = mutableStateOf("")
    val referralCode = mutableStateOf("")

    val registerLoadingState = mutableStateOf(false)
    val registerErrorMessage = mutableStateOf<String?>(null)
    val currentLanguage: Flow<AppLanguage> = appSettingsStore.getLanguage()

    private val usernameAllowedPattern = Regex("^[A-Za-z0-9._-]+$")
    private val passwordLetterPattern = Regex("[A-Za-z]")
    private val passwordDigitPattern = Regex("\\d")
    private val passwordSymbolPattern = Regex("[^A-Za-z0-9]")

    init {
        userName.value = authSessionStore.getPendingRegistrationUsername().orEmpty()
    }

    private suspend fun register(
        username: String,
        pass: String,
        publicKey: String,
        clientNonce: String,
        referralCode: String?,
        deviceId: String
    ) {
        registerUseCase.execute(
            username,
            pass,
            publicKey,
            clientNonce,
            referralCode,
            deviceId
        ).collect { res ->
            when (res) {
                is Resource.Success -> {
                    registerErrorMessage.value = null
                    withContext(Dispatchers.Default) { authSessionStore.savePendingRegistrationId(res.data.registrationId) }
                    val expiresAt =
                        appClock.currentTimeMillis() + (res.data.expiresInSeconds * 1000L)
                    authSessionStore.savePendingRegistrationExpiresAt(expiresAt)
                    confirmAndSignIn(username, pass, res.data.registrationId)
                }
                is Resource.Loading -> {
                    registerLoadingState.value = true
                }
                is Resource.Error -> {
                    registerLoadingState.value = false
                    registerErrorMessage.value = res.message.resolveWith(stringResolver)
                }
            }
        }
    }

    private suspend fun confirmAndSignIn(username: String, password: String, id: String) {
        val confirmation = confirmUseCase.execute(id).first { it !is Resource.Loading }
        if (confirmation is Resource.Error &&
            RegistrationConfirmation.fromStatus(confirmation.httpStatus) == RegistrationConfirmation.Expired
        ) {
            authSessionStore.clearPendingRegistration()
            navigateWithPopBackStackToDestination(AppRoute.Register(expiredUsername = username), viewModelScope, PopBackStackLevel.ALL)
            return
        }
        // A lost confirmation response can leave a committed account.
        val login = loginUseCase.execute(username, password).first { it !is Resource.Loading }
        if (login !is Resource.Success) {
            registerErrorMessage.value = (confirmation as? Resource.Error)?.message?.resolveWith(stringResolver)
                ?: (login as? Resource.Error)?.message?.resolveWith(stringResolver)
                ?: stringResolver.resolve(AppStringKey.UnknownErrorOccurred)
            return
        }
        val identity = keyStatus.execute(login.data.accessToken).first { it !is Resource.Loading }
        val serverKey = (identity as? Resource.Success)?.data?.takeIf { it.username == username }?.publicKey
        val privateKey = authSessionStore.getPendingPrivateKey()
        if (serverKey == null || privateKey == null || verifiedBackup(messageCrypto, serverKey, privateKey) == null) {
            registerErrorMessage.value = stringResolver.resolve(AppStringKey.LoginKeyRecoveryFailed)
            return
        }
        keyRecovery.adoptRegisteredKey(username, AccountKeyRecord(privateKey, serverKey), login.data.accessToken)
        authSessionStore.setUsername(username)
        authSessionStore.setToken(login.data.accessToken)
        authSessionStore.setRefreshToken(login.data.refreshToken)
        authSessionStore.setUserLogIn(true)
        authSessionStore.clearPendingRegistration()
        this.password.value = ""
        notificationSocket.connect(login.data.accessToken)
        navigateWithPopBackStackToDestination(AppRoute.Thread, viewModelScope, PopBackStackLevel.ALL)
    }

    fun onClickBtnRegister() {
        if (registerLoadingState.value) return
        registerErrorMessage.value = null

        val trimmedUsername = userName.value.trim()
        val rawPassword = password.value
        if (trimmedUsername.length < 7) {
            registerErrorMessage.value = stringResolver.resolve(AppStringKey.ErrorUsernameMinLength)
            return
        }
        if (!isUsernameFormatValid(trimmedUsername)) {
            registerErrorMessage.value = stringResolver.resolve(AppStringKey.ErrorUsernameAllowedChars)
            return
        }
        if (rawPassword.length < 10) {
            registerErrorMessage.value = stringResolver.resolve(AppStringKey.ErrorPasswordMinLength)
            return
        }
        if (!passwordLetterPattern.containsMatchIn(rawPassword)) {
            registerErrorMessage.value = stringResolver.resolve(AppStringKey.ErrorPasswordRequireLetter)
            return
        }
        if (!passwordDigitPattern.containsMatchIn(rawPassword)) {
            registerErrorMessage.value = stringResolver.resolve(AppStringKey.ErrorPasswordRequireNumber)
            return
        }
        if (appConfig.authPasswordRequireSymbol && !passwordSymbolPattern.containsMatchIn(rawPassword)) {
            registerErrorMessage.value = stringResolver.resolve(AppStringKey.ErrorPasswordRequireSymbol)
            return
        }

        registerLoadingState.value = true
        val normalizedReferralCode = referralCode.value.trim().uppercase().ifBlank { null }
        scope.launch {
            try {
                val storedPublicKey = authSessionStore.getPendingPublicKey()
                val storedNonce = authSessionStore.getPendingRegistrationNonce()
                val reuseDraft = authSessionStore.getPendingRegistrationUsername() == trimmedUsername &&
                    !authSessionStore.getPendingPrivateKey().isNullOrBlank() &&
                    !storedPublicKey.isNullOrBlank() &&
                    !storedNonce.isNullOrBlank()
                val (publicKey, nonce) = if (reuseDraft) {
                    checkNotNull(storedPublicKey) to checkNotNull(storedNonce)
                } else {
                    val keyPair = messageCrypto.generateRsaKeyPair()
                    val clientNonce = CommonUuid.randomUuidString()
                    withContext(Dispatchers.Default) {
                        authSessionStore.stageRegistration(trimmedUsername, keyPair.privateKeyBase64, keyPair.publicKeyBase64, clientNonce)
                    }
                    keyPair.publicKeyBase64 to clientNonce
                }
                val registrationId = authSessionStore.getPendingRegistrationId().takeIf { reuseDraft }
                if (registrationId == null) {
                    register(trimmedUsername, rawPassword, publicKey, nonce, normalizedReferralCode, deviceIdProvider.getDeviceId())
                } else {
                    confirmAndSignIn(trimmedUsername, rawPassword, registrationId)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                registerErrorMessage.value = stringResolver.resolve(AppStringKey.UnknownErrorOccurred)
            } finally {
                registerLoadingState.value = false
            }
        }
    }

    fun onUsernameValueChange(value: String) {
        userName.value = value
        registerErrorMessage.value = null
    }

    fun onPasswordValueChange(value: String) {
        password.value = value
        registerErrorMessage.value = null
    }

    fun onReferralCodeValueChange(value: String) {
        referralCode.value = value
        registerErrorMessage.value = null
    }

    fun isUsernameFormatValid(username: String): Boolean {
        return usernameAllowedPattern.matches(username)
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

    fun navigateToLoginScreen() {
        navigateToDestination(AppRoute.Login, viewModelScope)
    }

}
