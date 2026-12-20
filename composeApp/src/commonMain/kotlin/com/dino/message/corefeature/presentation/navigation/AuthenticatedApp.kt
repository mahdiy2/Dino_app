package com.dino.message.corefeature.presentation.navigation

import com.dino.message.reportfeature.presentation.screen.LocalSafetyControls
import com.dino.message.reportfeature.presentation.screen.SafetyDialogs
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.back
import com.dino.message.composeapp.generated.resources.fix_message_encryption
import org.jetbrains.compose.resources.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import com.dino.message.corefeature.data.socket.SocketOutboundQueueStore
import com.dino.message.chatfeature.presentation.component.ConversationListPlatform
import com.dino.message.chatfeature.presentation.component.LocalConversationListPlatform
import com.dino.message.chatfeature.presentation.component.LocalPlatformAudioRecorderFactory
import com.dino.message.chatfeature.presentation.component.PlatformAudioRecorderFactory
import com.dino.message.chatfeature.presentation.viewmodel.ConversationHistoryCache
import com.dino.message.chatfeature.presentation.viewmodel.AttachmentStageStorage
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation.compose.rememberNavController
import com.dino.message.authfeature.presentation.screen.LoginContent
import com.dino.message.authfeature.domain.model.AccountKeyRecord
import com.dino.message.authfeature.domain.util.RegistrationConfirmation
import com.dino.message.composeapp.generated.resources.registration_expired
import com.dino.message.groupfeature.domain.repository.GroupMessageStore
import com.dino.message.corefeature.domain.config.AppConfig
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.domain.model.AppTheme
import com.dino.message.corefeature.presentation.ui.dino.dinoSettingsValue
import com.dino.message.corefeature.domain.model.toBoolean
import com.dino.message.corefeature.domain.network.NetworkStatusProvider
import com.dino.message.corefeature.domain.settings.AppSettingsStore
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.profilefeature.domain.share.ReferralShareLauncher
import com.dino.message.threadfeature.presentation.component.LocalStoryImageCodec
import com.dino.message.threadfeature.presentation.component.StoryImageCodec
import com.dino.message.threadfeature.presentation.music.EnginePlaybackController
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController
import com.dino.message.threadfeature.presentation.music.MediaPlaybackController
import com.dino.message.threadfeature.presentation.music.MediaPlaybackEngine
import com.dino.message.threadfeature.presentation.screen.PostMediaPicker
import io.ktor.client.HttpClient
import com.dino.message.corefeature.presentation.platform.LocalPlatformMediaRenderer
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import com.dino.message.corefeature.presentation.platform.PlatformMediaRenderer
import com.dino.message.corefeature.presentation.platform.PlatformUiEffect
import com.dino.message.corefeature.presentation.ui.theme.appTypography
import com.dino.message.corefeature.presentation.ui.theme.secMessageColorScheme
import com.dino.message.corefeature.presentation.resource.rememberMobileStringResolver
import com.dino.message.corefeature.presentation.util.PopBackStackLevel
import com.dino.message.corefeature.presentation.util.UIEvent
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.LocalStateHolderFactory
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.corefeature.presentation.viewmodel.StateHolderFactory
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.spashscreen.domain.repository.SplashApiService
import com.dino.message.spashscreen.screen.SplashScreen
import com.dino.message.spashscreen.viewmodel.SplashViewModel
import com.dino.message.updatefeature.presentation.screen.AppUpdateScreen
import kotlin.reflect.KClass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first

internal class MobileStartup(
    val config: AppConfig,
    val versionCheck: SplashApiService,
)

@Composable
internal fun AuthenticatedApp(
    session: ShellSession,
    keys: AccountKeyWorkflow,
    http: HttpClient,
    baseUrl: String,
    settings: AppSettingsStore,
    picker: UploadMediaPicker,
    mediaRenderer: PlatformMediaRenderer,
    canPickProfileVideo: Boolean = false,
    currentTimeMillis: () -> Long,
    outboundQueue: SocketOutboundQueueStore? = null,
    historyCache: ConversationHistoryCache? = null,
    attachmentStage: AttachmentStageStorage? = null,
    createPlaybackEngine: (() -> MediaPlaybackEngine?)? = null,
    playbackControls: @Composable (MediaPlaybackController) -> Unit = {},
    conversationListPlatform: @Composable () -> ConversationListPlatform = { LocalConversationListPlatform.current },
    audioRecorderFactory: PlatformAudioRecorderFactory? = null,
    storyImageCodec: StoryImageCodec? = null,
    mobileAppearance: Boolean = false,
    mobileStartup: MobileStartup? = null,
    networkStatus: NetworkStatusProvider? = null,
    groupMessageStore: GroupMessageStore? = null,
    createConversationServices: ((String) -> MobileConversationServices)? = null,
    referralShare: ReferralShareLauncher? = null,
    postMediaPicker: PostMediaPicker? = null,
    observeResume: @Composable (() -> Unit) -> Unit = {},
    platformAccountSettings: (@Composable (String) -> Unit)? = null,
    bindMediaRecovery: ((suspend () -> Boolean)?) -> Unit = {},
    bindNavigation: @Composable (androidx.navigation.NavHostController, Boolean) -> Unit = { _, _ -> },
) {
    val navigator = rememberNavController()
    val events = remember { UiEventBus() }
    val factory = remember(session, settings, mobileStartup, keys) {
        SessionHolderFactory(session, events, settings, mobileStartup != null, keys)
    }

    val dark = if (mobileAppearance) {
        val theme by remember(settings) { settings.getTheme() }.collectAsState(AppTheme.SystemSettings)
        theme.toBoolean(isSystemInDarkTheme())
    } else false
    val colors = if (mobileAppearance) secMessageColorScheme(dark) else MaterialTheme.colorScheme
    val language by remember(settings) { settings.getLanguage() }.collectAsState(AppLanguage.English)
    val typography = if (mobileAppearance) appTypography(language) else MaterialTheme.typography
    val layoutDirection = when {
        !mobileAppearance -> LocalLayoutDirection.current
        language == AppLanguage.Farsi -> LayoutDirection.Rtl
        else -> LayoutDirection.Ltr
    }
    MaterialTheme(colorScheme = colors, typography = typography) {
        Surface(Modifier.fillMaxSize()) {
            CompositionLocalProvider(
                LocalStateHolderFactory provides factory,
                LocalPlatformMediaRenderer provides mediaRenderer,
                LocalLayoutDirection provides layoutDirection,
                dinoSettingsValue(dark, language, enabled = mobileAppearance),
            ) {
                val holder = rememberStateHolder(SessionHolder::class)
                val resourceStrings = if (mobileAppearance) rememberMobileStringResolver() else FeatureStrings
                if (mobileStartup == null) LaunchedEffect(holder) { holder.restore() }
                val startupFactory = remember(mobileStartup, holder) {
                    mobileStartup?.let { startup ->
                        object : StateHolderFactory {
                            override fun <T : Any> create(holderClass: KClass<T>, parameters: List<Any?>): T {
                                require(holderClass == SplashViewModel::class)
                                @Suppress("UNCHECKED_CAST")
                                return SplashViewModel(events, settings, startup.versionCheck, startup.config, holder::prepareStartup) as T
                            }
                        }
                    }
                }
                val login = remember(session) { session.featureLogins }.collectAsState(session.featureLogin()).value
                val account = holder.account?.takeIf {
                    login === session.featureLogin() && session.ownsFeatureSession(it) && session.messagingAccount(it) != null
                }
                LaunchedEffect(account, login) {
                    if (account != null) holder.refreshUpgradedLogin(account, login)
                }
                val clipboard = rememberUpdatedState(LocalClipboardManager.current)
                val uriHandler = rememberUpdatedState(LocalUriHandler.current)
                val snackbar = remember { SnackbarHostState() }
                val uiScope = rememberCoroutineScope()
                val uiEffect = remember {
                    object : PlatformUiEffect {
                        override fun showToast(message: String) {
                            uiScope.launch { snackbar.showSnackbar(message) }
                        }

                        override fun copyPlainText(label: String, text: String) {
                            clipboard.value.setText(AnnotatedString(text))
                        }

                        override fun openUrl(url: String): Boolean =
                            runCatching { uriHandler.value.openUri(url) }.isSuccess
                    }
                }
                val featureFactory = remember(account, session, login, http, settings, picker) {
                    account?.let {
                        SignedInFeatures(http, baseUrl, session, it, settings, events,
                            referralShare ?: object : ReferralShareLauncher {
                                override fun shareInvite(text: String) {
                                    clipboard.value.setText(AnnotatedString(text))
                                }
                            },
                            currentTimeMillis, holder::restore, holder::endFeatureSession, outboundQueue, historyCache,
                            attachmentStage, networkStatus, groupMessageStore, resourceStrings,
                            conversationServices = createConversationServices?.invoke(it),
                            previousDraftKey = keys::previousDraftKey,
                            accountKey = { holder.messagingKey.takeIf { holder.ownsKeys(session.featureLogin()) } },
                            canSendEncrypted = { holder.ownsKeys(session.featureLogin()) && (!mobileAppearance || holder.phoneKeyActive) },
                            onAccountKeyChanged = if (mobileAppearance) holder::refreshPhoneKey else null,
                        )
                    }
                }
                DisposableEffect(featureFactory) {
                    featureFactory?.startMessaging()
                    if (mobileAppearance) bindMediaRecovery(featureFactory?.let { it::waitForPendingMedia })
                    onDispose {
                        if (mobileAppearance) bindMediaRecovery(null)
                        featureFactory?.close()
                    }
                }
                if (mobileAppearance && featureFactory != null) {
                    key(featureFactory) {
                        observeResume {
                            holder.refreshPhoneKey()
                            featureFactory.retryPendingMedia()
                        }
                    }
                }
                val playbackFactory by rememberUpdatedState(createPlaybackEngine)
                val player = remember(account, login) {
                    if (account == null) null else playbackFactory?.invoke()?.let { EnginePlaybackController(it) }
                }
                DisposableEffect(player) { onDispose { player?.dispose() } }
                if (player != null) playbackControls(player)
                CompositionLocalProvider(
                    LocalSafetyControls provides featureFactory?.safetyControls,
                    LocalConversationListPlatform provides conversationListPlatform(),
                    LocalMediaPlaybackController provides player,
                    LocalPlatformUiEffect provides uiEffect,
                    LocalStoryImageCodec provides storyImageCodec,
                    LocalPlatformAudioRecorderFactory provides audioRecorderFactory,
                ) {
                    AppShell(
                        navigator, events, featureFactory ?: factory,
                        overlay = {
                            featureFactory?.safetyControls?.let {
                                SafetyDialogs(it, account, language == AppLanguage.Farsi)
                            }
                        },
                    ) { route ->
                        val accountSettings: @Composable () -> Unit = {
                            if (account != null) {
                                Text("Signed in as @$account")
                                holder.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                AccountKeyControls(
                                    keys, holder.messagingKey.takeIf { holder.ownsKeys(login) },
                                    { if (login === session.featureLogin()) holder.updateMessagingKey(it) }, holder::restore,
                                    showReset = !mobileAppearance,
                                )
                                if (route == AppRoute.ProfileSettings) platformAccountSettings?.invoke(account)
                            }
                        }
                        if (mobileAppearance && holder.pendingPhoneSwitch != null) {
                            UsePhoneForMessagingDialog(
                                busy = holder.busy,
                                error = holder.error,
                                needsPassword = false,
                                onDismiss = holder::dismissPhoneSwitch,
                                onConfirm = { holder.confirmPhoneSwitch() },
                            )
                        }
                        val isAccountRoute = when (route) {
                            AppRoute.Splash, AppRoute.Login, is AppRoute.Register, AppRoute.PrivateKeyAlert,
                            is AppRoute.AppUpdate -> true
                            else -> false
                        }
                        key(account) {
                            if (mobileAppearance && (isAccountRoute || account != null)) {
                                MobileRouteContent(
                                    route, { picker }, observeResume,
                                    mediaSubmissions = { dismiss ->
                                        MobilePendingMediaDialog(checkNotNull(featureFactory), dismiss)
                                    },
                                    postPicker = { checkNotNull(postMediaPicker) { "Mobile post creation requires a picker" } },
                                    encryptedMessagingReady = holder.phoneKeyActive,
                                    conversationGate = { _, content -> key(holder.messagingKey) { content() } },
                                    accountRoute = { destination ->
                                        when (destination) {
                                            AppRoute.Splash -> CompositionLocalProvider(
                                                LocalStateHolderFactory provides checkNotNull(startupFactory),
                                            ) { SplashScreen() }
                                            is AppRoute.AppUpdate -> AppUpdateScreen(
                                                destination.isForceUpdate, destination.title, destination.message,
                                                destination.downloadUrl, onContinueWithoutUpdate = holder::skipOptionalUpdate,
                                            )
                                            AppRoute.PrivateKeyResetDialog -> PhoneMessagingSettingsDialog(
                                                load = holder::loadPhoneKeyStatus,
                                                replace = holder::useThisPhone,
                                                dismiss = holder::goBack,
                                            )
                                            else -> SessionContent(destination, holder, keys, mobileAppearance, language)
                                        }
                                    },
                                )
                            } else if (account != null && !isAccountRoute) {
                                SignedInFeatureContent(
                                    route, account, picker, canPickProfileVideo, holder::goBack,
                                    holder.messagingKey, featureFactory, mobileAppearance, accountSettings,
                                )
                            } else {
                                SessionContent(route, holder, keys, mobileAppearance, language)
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    SnackbarHost(snackbar, Modifier.navigationBarsPadding())
                }
                bindNavigation(navigator, holder.account != null)
            }
        }
    }
}

private class SessionHolderFactory(
    private val session: ShellSession,
    private val events: UiEventBus,
    private val settings: AppSettingsStore,
    private val mobile: Boolean,
    private val keys: AccountKeyWorkflow,
) : StateHolderFactory {
    override fun <T : Any> create(holderClass: KClass<T>, parameters: List<Any?>): T {
        require(holderClass == SessionHolder::class)
        @Suppress("UNCHECKED_CAST")
        return SessionHolder(session, events, settings, mobile, keys) as T
    }
}

private class SessionHolder(
    private val session: ShellSession,
    private val events: UiEventBus,
    private val settings: AppSettingsStore,
    private val mobile: Boolean,
    private val keys: AccountKeyWorkflow,
) : ScopedStateHolder() {
    var account by mutableStateOf<String?>(null)
        private set
    var messagingKey by mutableStateOf<AccountKeyRecord?>(null)
        private set
    var phoneKeyActive by mutableStateOf(false)
        private set
    var pendingPhoneSwitch by mutableStateOf<PhoneMessagingStatus?>(null)
        private set
    private var phoneSwitchPassword = ""
    private val phoneKeyMutations = Mutex()
    private var accountLogin by mutableStateOf<Any?>(null)
    fun ownsKeys(login: Any?) = login != null && login === accountLogin

    suspend fun refreshUpgradedLogin(username: String, login: Any?) {
        if (login == null || login !== session.featureLogin() || username != account || ownsKeys(login)) return
        setAccount(username)
        if (mobile && ownsKeys(login)) refreshPhoneKey()
    }

    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    var pendingRegistration by mutableStateOf<PendingRegistration?>(null)
        private set
    var expiredRegistrationUsername by mutableStateOf<String?>(null)
        private set

    fun restore() = update { session.restore() }

    suspend fun prepareStartup(): AppRoute {
        setAccount(session.restore())
        if (account == null) return registrationRoute()
        if (mobile) refreshPhoneKey()
        return AppRoute.Thread
    }

    fun skipOptionalUpdate() = update(signedOutRoute = ::registrationRoute) { session.restore() }

    private suspend fun registrationRoute(): AppRoute {
        pendingRegistration = keys.pendingRegistration()
        return AppRoute.Register()
    }

    fun openLogin() {
        expiredRegistrationUsername = null
        scope.launch { replaceRoute(AppRoute.Login) }
    }

    fun finishMobileSignup(username: String, password: String, key: AccountKeyRecord) {
        expiredRegistrationUsername = null
        pendingRegistration = PendingRegistration(username, key)
        confirmRegistration(password)
    }

    private fun confirmRegistration(password: String) {
        val pending = pendingRegistration ?: return
        if (busy || password.isEmpty()) return
        update(signedOutRoute = { AppRoute.Register(expiredUsername = pending.username) }) {
            val confirmation = try {
                RegistrationConfirmation.fromStatus(keys.confirmRegistration(pending.username, ""))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                RegistrationConfirmation.VerifyAccount
            }
            when (confirmation) {
                RegistrationConfirmation.Confirmed, RegistrationConfirmation.VerifyAccount -> {
                    val username = session.signIn(pending.username, password)
                    val key = try {
                        keys.finishRegistration(username)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        session.signOut()
                        throw failure
                    }
                    setAccount(username)
                    updateMessagingKey(key)
                    phoneKeyActive = true
                    pendingRegistration = null
                    username
                }
                RegistrationConfirmation.Expired -> {
                    expiredRegistrationUsername = pending.username
                    pendingRegistration = null
                    null
                }
                RegistrationConfirmation.Retry -> error("Registration confirmation failed")
            }
        }
    }

    private suspend fun replaceRoute(route: AppRoute) {
        events.mutableUIEventFlow.subscriptionCount.first { it > 0 }
        events.mutableUIEventFlow.emit(UIEvent.NavigateWithPopBackStack(route, PopBackStackLevel.ALL))
    }

    fun selectLanguage(language: AppLanguage) {
        scope.launch { settings.saveLanguage(language) }
    }

    fun signIn(username: String, password: String) = update {
        val signedIn = session.signIn(username, password)
        if (mobile) {
            setAccount(signedIn)
            try {
                val status = loadPhoneKeyStatus()
                if (!status.active && status.expectedKey != null) {
                    phoneSwitchPassword = password
                    pendingPhoneSwitch = status
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed key check leaves encrypted sending disabled.
            }
        }
        signedIn
    }

    fun refreshPhoneKey() {
        scope.launch {
            try {
                loadPhoneKeyStatus()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Do not interpret a failed request as a missing key.
            }
        }
    }

    suspend fun loadPhoneKeyStatus(): PhoneMessagingStatus = phoneKeyMutations.withLock {
        val username = checkNotNull(account)
        val login = session.featureLogin()
        fun current() = account == username && ownsKeys(login) && login === session.featureLogin()
        check(current())
        val local = keys.localKey(username)
        check(current())
        updateMessagingKey(local)
        val identity = keys.identity()
        check(identity.username == username && current())
        val verified = keys.open("", identity) ?: if (identity.publicKey == null) keys.usePhone(identity, "") else null
        check(current())
        if (verified != null) updateMessagingKey(verified)
        phoneKeyActive = verified != null
        PhoneMessagingStatus(phoneKeyActive, identity.publicKey)
    }

    suspend fun useThisPhone(expected: String?, password: String) = phoneKeyMutations.withLock {
        val username = checkNotNull(account)
        val login = session.featureLogin()
        check(ownsKeys(login))
        val key = keys.usePhone(AccountPublicKey(username, expected), password)
        if (account == username && ownsKeys(login) && login === session.featureLogin()) {
            updateMessagingKey(key)
            phoneKeyActive = true
        }
        Unit
    }

    fun dismissPhoneSwitch() {
        pendingPhoneSwitch = null
        phoneSwitchPassword = ""
        error = null
    }

    fun confirmPhoneSwitch() {
        val pending = pendingPhoneSwitch ?: return
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                useThisPhone(pending.expectedKey, phoneSwitchPassword)
                dismissPhoneSwitch()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: ActiveMessagingKeyChanged) {
                try {
                    val current = loadPhoneKeyStatus()
                    if (current.active) dismissPhoneSwitch() else pendingPhoneSwitch = current
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Keep the confirmation visible while the server status is unavailable.
                }
                error = "Encrypted messaging changed on another phone. Confirm again to use this phone."
            } catch (_: Exception) {
                error = "Could not set up encrypted messaging. Check your connection and try again."
            } finally {
                busy = false
            }
        }
    }
    fun endFeatureSession(clearFeatures: suspend () -> Unit) {
        update {
            session.signOut()
            clearFeatures()
            null
        }
    }

    fun updateMessagingKey(key: AccountKeyRecord?) {
        messagingKey = key
    }

    fun openKeyReset() {
        scope.launch { events.mutableUIEventFlow.emit(UIEvent.Navigate(AppRoute.PrivateKeyResetDialog)) }
    }

    fun openRegistration() {
        scope.launch { events.mutableUIEventFlow.emit(UIEvent.Navigate(AppRoute.Register())) }
    }

    fun goBack() {
        scope.launch { events.mutableUIEventFlow.emit(UIEvent.NavigateUp) }
    }

    private suspend fun setAccount(nextAccount: String?) {
        val login = nextAccount?.let { session.featureLogin() }
        if (account != nextAccount || accountLogin !== login) {
            accountLogin = login
            messagingKey = null
            phoneKeyActive = false
            dismissPhoneSwitch()
            settings.clearBadgeAccessCache()
        }
        account = nextAccount
    }

    private fun update(
        signedOutRoute: suspend () -> AppRoute = { AppRoute.Login },
        operation: suspend () -> String?,
    ) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                setAccount(operation())
                replaceRoute(
                    when {
                        account == null -> signedOutRoute()
                        mobile -> AppRoute.Thread
                        else -> AppRoute.Main
                    },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "The request failed. Check your credentials or backend connection and try again."
            } finally {
                busy = false
            }
        }
    }
}

@Composable
private fun SessionContent(
    route: AppRoute,
    holder: SessionHolder,
    keys: AccountKeyWorkflow,
    mobileAppearance: Boolean,
    language: AppLanguage,
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val account = holder.account
    if (account == null && (route is AppRoute.Register || (mobileAppearance && route == AppRoute.PrivateKeyAlert))) {
        val expiredUsername = (route as? AppRoute.Register)?.expiredUsername ?: holder.expiredRegistrationUsername
        RegistrationControls(
            keys, if (mobileAppearance) holder::openLogin else holder::goBack, holder::signIn, mobileAppearance,
            initialUsername = expiredUsername ?: holder.pendingRegistration?.username.orEmpty(),
            initialError = holder.error ?: expiredUsername?.let { stringResource(Res.string.registration_expired) },
            onRegistrationStarted = if (mobileAppearance) holder::finishMobileSignup else null,
            registrationInProgress = mobileAppearance && holder.busy,
            currentLanguage = language, onToggleLanguage = {
                holder.selectLanguage(if (language == AppLanguage.Farsi) AppLanguage.English else AppLanguage.Farsi)
            },
        )
        return
    }
    if (account == null && route != AppRoute.Splash) {
        LoginContent(
            username = username,
            password = password,
            usernameIsError = false,
            passwordIsError = holder.error != null,
            loginErrorMessage = holder.error,
            loginLoading = holder.busy,
            currentLanguage = if (mobileAppearance) language else AppLanguage.English,
            onUsernameChange = { username = it },
            onPasswordChange = { password = it },
            onLoginClick = {
                if (username.isNotBlank() && password.isNotEmpty() && !holder.busy) {
                    holder.signIn(username.trim(), password)
                    password = ""
                }
            },
            onCreateAccountClick = holder::openRegistration,
            onToggleLanguage = {
                holder.selectLanguage(if (language == AppLanguage.Farsi) AppLanguage.English else AppLanguage.Farsi)
            },
            showLanguageToggle = mobileAppearance,
        )
        return
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text("SecMessage", style = MaterialTheme.typography.headlineLarge)
        holder.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (route == AppRoute.Splash) {
            if (holder.error == null) Text("Checking session…")
            else Button(onClick = holder::restore, enabled = !holder.busy) { Text("Retry") }
        }
    }
}
