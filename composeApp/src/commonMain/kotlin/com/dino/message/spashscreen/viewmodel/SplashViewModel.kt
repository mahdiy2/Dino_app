package com.dino.message.spashscreen.viewmodel

import com.dino.message.corefeature.domain.config.AppConfig
import com.dino.message.corefeature.domain.settings.AppSettingsStore
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.presentation.util.PopBackStackLevel
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.spashscreen.domain.repository.SplashApiService
import com.dino.message.corefeature.domain.model.asStringResourceContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.dino.message.corefeature.presentation.navigation.AppRoute

class SplashViewModel(
    uiEventBus: UiEventBus,
    private val dataStoreUtil: AppSettingsStore,
    private val splashApiService: SplashApiService,
    private val appConfig: AppConfig,
    private val prepareSession: suspend () -> AppRoute,
) : ScopedStateHolder(),
    HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    private val _uiState = MutableStateFlow(SplashUiState())
    val uiState: StateFlow<SplashUiState> = _uiState.asStateFlow()
    private var hasLanguageSelected = false
    private var hasNavigated = false
    private var pendingRoutingDecision: RoutingDecision? = null

    init {
        initializeStartup()
    }

    fun retryVersionCheck() {
        checkVersionAndPrepareRouting()
    }

    fun onLanguageSelected(appLanguage: AppLanguage) {
        if (_uiState.value.isSavingLanguage || hasLanguageSelected) return
        _uiState.value = _uiState.value.copy(
            isSavingLanguage = true,
            errorMessage = null,
        )
        viewModelScope.launch {
            dataStoreUtil.saveLanguage(appLanguage)
            dataStoreUtil.setLanguageOnboardingCompleted(true)
            hasLanguageSelected = true
            _uiState.value = _uiState.value.copy(
                showLanguageSelection = false,
                isSavingLanguage = false,
            )
            attemptNavigateIfReady()
        }
    }

    private fun initializeStartup() {
        viewModelScope.launch {
            hasLanguageSelected = dataStoreUtil.hasCompletedLanguageOnboarding().first()
            _uiState.value = SplashUiState(
                isChecking = true,
                showLanguageSelection = !hasLanguageSelected,
            )
            checkVersionAndPrepareRouting()
        }
    }

    private fun checkVersionAndPrepareRouting() {
        _uiState.value = _uiState.value.copy(
            isChecking = true,
            errorMessage = null,
        )
        viewModelScope.launch {
            val appVersion = normalizeVersionName(appConfig.versionName)
            when (val response = splashApiService.checkAppVersion(version = appVersion)) {
                is Resource.Success -> {
                    val decision = response.data
                    pendingRoutingDecision = if (decision.action == "force" || decision.action == "optional") {
                        RoutingDecision.AppUpdate(
                            isForceUpdate = decision.action == "force",
                            title = if (decision.title.isBlank()) {
                                if (decision.action == "force") "Update required" else "Update available"
                            } else {
                                decision.title
                            },
                            message = if (decision.message.isBlank()) {
                                if (decision.action == "force") {
                                    "Please update to continue using the app."
                                } else {
                                    "A newer version is available. You can update now or later."
                                }
                            } else {
                                decision.message
                            },
                            downloadUrl = resolveDownloadUrl(decision.downloadUrl),
                        )
                    } else {
                        RoutingDecision.NextScreen
                    }
                    _uiState.value = _uiState.value.copy(
                        isChecking = false,
                        errorMessage = null,
                    )
                    attemptNavigateIfReady()
                }

                is Resource.Error -> {
                    pendingRoutingDecision = null
                    _uiState.value = _uiState.value.copy(
                        isChecking = false,
                        errorMessage = response.message,
                    )
                }

                is Resource.Loading -> {
                    _uiState.value = _uiState.value.copy(
                        isChecking = true,
                        errorMessage = null,
                    )
                }
            }
        }
    }

    private fun attemptNavigateIfReady() {
        if (hasNavigated || !hasLanguageSelected) return
        val decision = pendingRoutingDecision ?: return
        hasNavigated = true
        when (decision) {
            is RoutingDecision.AppUpdate -> {
                navigateWithPopBackStackToDestination(
                    route = AppRoute.AppUpdate(
                        isForceUpdate = decision.isForceUpdate,
                        title = decision.title,
                        message = decision.message,
                        downloadUrl = decision.downloadUrl,
                    ),
                    scope = viewModelScope,
                    level = PopBackStackLevel.ALL,
                )
            }

            RoutingDecision.NextScreen -> {
                prepareSessionAndNavigate()
            }
        }
    }

    private fun prepareSessionAndNavigate() = viewModelScope.launch {
        _uiState.value = _uiState.value.copy(isChecking = true)
        val route = try {
            prepareSession()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            hasNavigated = false
            _uiState.value = _uiState.value.copy(
                isChecking = false,
                errorMessage = "Could not restore the session. Try again.".asStringResourceContent(),
            )
            return@launch
        }
        _uiState.value = _uiState.value.copy(isChecking = false)
        navigateWithPopBackStackToDestination(route, viewModelScope, PopBackStackLevel.ALL)
    }

    private sealed interface RoutingDecision {
        data class AppUpdate(
            val isForceUpdate: Boolean,
            val title: String,
            val message: String,
            val downloadUrl: String,
        ) : RoutingDecision

        data object NextScreen : RoutingDecision
    }

    private fun resolveDownloadUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed
        }

        val path = if (trimmed.isBlank()) "download/app" else trimmed.trimStart('/')
        return appConfig.baseUrl.trimEnd('/') + "/" + path
    }

    private fun normalizeVersionName(rawVersion: String): String {
        val extracted = Regex("""\d+(?:\.\d+){0,2}""")
            .find(rawVersion)
            ?.value
            .orEmpty()

        if (extracted.isBlank()) return "0.0.0"

        val parts = extracted
            .split('.')
            .mapNotNull { it.toIntOrNull() }
            .toMutableList()

        while (parts.size < 3) {
            parts.add(0)
        }

        return parts.take(3).joinToString(".")
    }

}
