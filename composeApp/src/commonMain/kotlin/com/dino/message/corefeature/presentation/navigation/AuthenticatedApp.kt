package com.dino.message.corefeature.presentation.navigation

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import com.dino.message.corefeature.data.socket.SocketOutboundQueueStore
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import com.dino.message.authfeature.presentation.screen.LoginContent
import com.dino.message.authfeature.domain.model.AccountKeyRecord
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.domain.settings.AppSettingsStore
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.profilefeature.domain.share.ReferralShareLauncher
import com.dino.message.threadfeature.presentation.component.LocalStoryImageCodec
import com.dino.message.threadfeature.presentation.component.StoryImageCodec
import com.dino.message.threadfeature.presentation.music.EnginePlaybackController
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController
import com.dino.message.threadfeature.presentation.music.MediaPlaybackEngine
import io.ktor.client.HttpClient
import com.dino.message.corefeature.presentation.platform.LocalPlatformMediaRenderer
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import com.dino.message.corefeature.presentation.platform.PlatformMediaRenderer
import com.dino.message.corefeature.presentation.platform.PlatformUiEffect
import com.dino.message.corefeature.presentation.util.PopBackStackLevel
import com.dino.message.corefeature.presentation.util.UIEvent
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.LocalStateHolderFactory
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.corefeature.presentation.viewmodel.StateHolderFactory
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import kotlin.reflect.KClass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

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
    audioRecorderFactory: PlatformAudioRecorderFactory? = null,
    storyImageCodec: StoryImageCodec? = null,
    bindNavigation: @Composable (androidx.navigation.NavHostController, Boolean) -> Unit = { _, _ -> },
) {
    val navigator = rememberNavController()
    val events = remember { UiEventBus() }
    val factory = remember(session, settings) { SessionHolderFactory(session, events, settings) }

    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalStateHolderFactory provides factory, LocalPlatformMediaRenderer provides mediaRenderer) {
                val holder = rememberStateHolder(SessionHolder::class)
                LaunchedEffect(holder) { holder.restore() }
                val account = holder.account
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
                val featureFactory = remember(account, session, http, settings, picker) {
                    account?.let {
                        SignedInFeatures(http, baseUrl, session, it, settings, events,
                            object : ReferralShareLauncher {
                                override fun shareInvite(text: String) {
                                    clipboard.value.setText(AnnotatedString(text))
                                }
                            },
                            currentTimeMillis, holder::restore, holder::endFeatureSession, outboundQueue, historyCache, attachmentStage,
                        )
                    }
                }
                DisposableEffect(featureFactory) {
                    featureFactory?.startMessaging()
                    onDispose { featureFactory?.close() }
                }
                val player = remember(account, createPlaybackEngine) {
                    if (account == null) null else createPlaybackEngine?.invoke()?.let { EnginePlaybackController(it) }
                }
                DisposableEffect(player) { onDispose { player?.dispose() } }
                CompositionLocalProvider(
                    LocalMediaPlaybackController provides player,
                    LocalPlatformUiEffect provides uiEffect,
                    LocalStoryImageCodec provides storyImageCodec,
                    LocalPlatformAudioRecorderFactory provides audioRecorderFactory,
                ) {
                    AppShell(navigator, events, featureFactory ?: factory) { route ->
                        if (account != null && route != AppRoute.Splash && route != AppRoute.Login &&
                            route != AppRoute.Register) {
                            key(account) {
                                SignedInFeatureContent(route, account, picker, canPickProfileVideo, holder::goBack, holder.messagingKey, featureFactory) {
                                    Text("Signed in as @$account")
                                    holder.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                    AccountKeyControls(keys, holder.messagingKey, holder::updateMessagingKey, holder::restore)
                                }
                            }
                        } else {
                            SessionContent(route, holder, keys)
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
) : StateHolderFactory {
    override fun <T : Any> create(holderClass: KClass<T>, parameters: List<Any?>): T {
        require(holderClass == SessionHolder::class)
        @Suppress("UNCHECKED_CAST")
        return SessionHolder(session, events, settings) as T
    }
}

private class SessionHolder(
    private val session: ShellSession,
    private val events: UiEventBus,
    private val settings: AppSettingsStore,
) : ScopedStateHolder() {
    var account by mutableStateOf<String?>(null)
        private set
    var messagingKey by mutableStateOf<AccountKeyRecord?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun restore() = update { session.restore() }
    fun signIn(username: String, password: String) = update { session.signIn(username, password) }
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

    fun openRegistration() {
        scope.launch { events.mutableUIEventFlow.emit(UIEvent.Navigate(AppRoute.Register)) }
    }

    fun goBack() {
        scope.launch { events.mutableUIEventFlow.emit(UIEvent.NavigateUp) }
    }

    private fun update(operation: suspend () -> String?) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val nextAccount = operation()
                if (account != nextAccount) {
                    messagingKey = null
                    settings.clearBadgeAccessCache()
                }
                account = nextAccount
                events.mutableUIEventFlow.subscriptionCount.first { it > 0 }
                events.mutableUIEventFlow.emit(
                    UIEvent.NavigateWithPopBackStack(
                        if (account == null) AppRoute.Login else AppRoute.Main,
                        PopBackStackLevel.ALL,
                    )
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
private fun SessionContent(route: AppRoute, holder: SessionHolder, keys: AccountKeyWorkflow) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val account = holder.account
    if (account == null && route == AppRoute.Register) {
        RegistrationControls(keys, holder::goBack, holder::signIn)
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
            currentLanguage = AppLanguage.English,
            onUsernameChange = { username = it },
            onPasswordChange = { password = it },
            onLoginClick = {
                if (username.isNotBlank() && password.isNotEmpty() && !holder.busy) {
                    holder.signIn(username.trim(), password)
                    password = ""
                }
            },
            onCreateAccountClick = holder::openRegistration,
            onToggleLanguage = {},
            showLanguageToggle = false,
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
