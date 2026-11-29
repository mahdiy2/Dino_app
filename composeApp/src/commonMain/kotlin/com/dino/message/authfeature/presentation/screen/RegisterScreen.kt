package com.dino.message.authfeature.presentation.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.registration_expired
import com.dino.message.corefeature.presentation.navigation.AppRoute
import org.jetbrains.compose.resources.stringResource
import com.dino.message.authfeature.presentation.viewmodel.RegisterScreenViewModel
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder

@Composable
fun RegisterScreen(route: AppRoute.Register) {
    val viewModel = rememberStateHolder(RegisterScreenViewModel::class)
    val registerErrorMessage by viewModel.registerErrorMessage
    val currentLanguage by viewModel.currentLanguage.collectAsState(initial = AppLanguage.Farsi)

    var showExpiry by remember(route) { mutableStateOf(route.expiredUsername != null) }

    LaunchedEffect(route) {
        route.expiredUsername?.let(viewModel::onUsernameValueChange)
    }

    RegisterContent(
        username = if (showExpiry) route.expiredUsername.orEmpty() else viewModel.userName.value,
        password = viewModel.password.value,
        referralCode = viewModel.referralCode.value,
        registerErrorMessage = registerErrorMessage
            ?: if (showExpiry) stringResource(Res.string.registration_expired) else null,
        registerLoading = viewModel.registerLoadingState.value,
        currentLanguage = currentLanguage,
        isUsernameFormatValid = viewModel::isUsernameFormatValid,
        onUsernameChange = {
            showExpiry = false
            viewModel.onUsernameValueChange(it)
        },
        onPasswordChange = {
            showExpiry = false
            viewModel.onPasswordValueChange(it)
        },
        onReferralCodeChange = {
            showExpiry = false
            viewModel.onReferralCodeValueChange(it)
        },
        onRegisterClick = viewModel::onClickBtnRegister,
        onAlreadyHaveAccountClick = viewModel::navigateToLoginScreen,
        onToggleLanguage = viewModel::toggleLanguage,
    )
}
