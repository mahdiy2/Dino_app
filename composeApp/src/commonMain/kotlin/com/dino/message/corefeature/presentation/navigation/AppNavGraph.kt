package com.dino.message.corefeature.presentation.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.composeunstyled.ModalBottomSheetHost
import com.dino.message.corefeature.presentation.ui.dino.DinoAlertDurationMillis
import com.dino.message.corefeature.presentation.ui.dino.DinoAlertTiming
import com.dino.message.corefeature.presentation.ui.dino.DinoBackdropMode
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoAlertBackdrop
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoBackdropMode
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoSettings
import com.dino.message.corefeature.presentation.ui.dino.dinoReduceMotion
import dev.chrisbanes.haze.rememberHazeState

internal val LocalSettingsEncryptionAlert = staticCompositionLocalOf<Boolean?> { null }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavGraph(
    navController: NavHostController,
    activeModalRoute: MutableState<AppRoute?>,
    overlay: @Composable () -> Unit = {},
    render: @Composable (AppRoute) -> Unit,
) {
    val backdrop = when (LocalDinoBackdropMode.current) {
        DinoBackdropMode.Masked, DinoBackdropMode.Progressive ->
            if (LocalDinoSettings.current != null) rememberHazeState() else null
        else -> null
    }
    CompositionLocalProvider(LocalDinoAlertBackdrop provides backdrop) {
        AppDestinations(navController, activeModalRoute, render)
        overlay()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppDestinations(
    navController: NavHostController,
    activeModalRoute: MutableState<AppRoute?>,
    render: @Composable (AppRoute) -> Unit,
) {
    NavHost(navController = navController, startDestination = AppRoute.Splash) {
        composable<AppRoute.Splash> { render(AppRoute.Splash) }
        composable<AppRoute.Main> { render(AppRoute.Main) }
        composable<AppRoute.Inbox> { render(AppRoute.Inbox) }
        composable<AppRoute.Login> { render(AppRoute.Login) }
        composable<AppRoute.Register> { render(it.toRoute<AppRoute.Register>()) }
        composable<AppRoute.PrivateKeyAlert> { render(AppRoute.PrivateKeyAlert) }
        composable<AppRoute.Thread> { render(AppRoute.Thread) }
        composable<AppRoute.ThreadWithStory> { render(it.toRoute<AppRoute.ThreadWithStory>()) }
        composable<AppRoute.Search> { render(AppRoute.Search) }
        composable<AppRoute.ActivityNotification> { entry ->
            SettingsDestination(navController, entry, activeModalRoute) {
                render(AppRoute.ActivityNotification)
            }
        }
        composable<AppRoute.Chat> { render(it.toRoute<AppRoute.Chat>()) }
        composable<AppRoute.CreateGroup> { render(AppRoute.CreateGroup) }
        composable<AppRoute.GroupChat> { render(it.toRoute<AppRoute.GroupChat>()) }
        composable<AppRoute.GroupMembers> { render(it.toRoute<AppRoute.GroupMembers>()) }
        composable<AppRoute.AddGroupMembers> { render(it.toRoute<AppRoute.AddGroupMembers>()) }
        composable<AppRoute.Profile> { render(it.toRoute<AppRoute.Profile>()) }
        composable<AppRoute.EditProfile> { render(AppRoute.EditProfile) }
        composable<AppRoute.ProfileSettings> { entry ->
            SettingsDestination(navController, entry, activeModalRoute, hostsModals = true) {
                render(AppRoute.ProfileSettings)
            }
        }
        composable<AppRoute.BlockList> { entry ->
            SettingsDestination(navController, entry, activeModalRoute) { render(AppRoute.BlockList) }
        }
        composable<AppRoute.AboutUs> { entry ->
            SettingsDestination(navController, entry, activeModalRoute) { render(AppRoute.AboutUs) }
        }
        composable<AppRoute.Referral> { render(AppRoute.Referral) }
        composable<AppRoute.ProfileFollowList> { entry ->
            SettingsDestination(navController, entry, activeModalRoute) {
                render(entry.toRoute<AppRoute.ProfileFollowList>())
            }
        }
        composable<AppRoute.SharedPostDetails> { render(it.toRoute<AppRoute.SharedPostDetails>()) }
        composable<AppRoute.CreatePost> { render(it.toRoute<AppRoute.CreatePost>()) }
        composable<AppRoute.PostMusic> { render(it.toRoute<AppRoute.PostMusic>()) }
        composable<AppRoute.AppUpdate> { render(it.toRoute<AppRoute.AppUpdate>()) }
    }

    val modal = activeModalRoute.value as? AppRoute.Modal
    val onSettings = LocalDinoSettings.current != null &&
        navController.currentBackStackEntry?.destination?.hasRoute<AppRoute.ProfileSettings>() == true
    val showSettingsEncryption = onSettings && modal == AppRoute.PrivateKeyResetDialog
    if (onSettings) {
        AnimatedVisibility(
            visible = showSettingsEncryption,
            enter = EnterTransition.None,
            exit = fadeOut(tween(if (dinoReduceMotion()) 0 else DinoAlertDurationMillis, easing = DinoAlertTiming)),
        ) {
            CompositionLocalProvider(LocalSettingsEncryptionAlert provides showSettingsEncryption) {
                ModalBottomSheetHost(Modifier.fillMaxSize()) { render(AppRoute.PrivateKeyResetDialog) }
            }
        }
    }
    if (modal == null || showSettingsEncryption) return
    val dismiss = { activeModalRoute.value = null }
    when (modal) {
        AppRoute.PrivateKeyResetDialog -> {
            if (LocalDinoSettings.current != null) render(modal)
            else Dialog(onDismissRequest = dismiss) { render(modal) }
        }
        is AppRoute.ThreadCommentsSheet -> {
            if (LocalDinoSettings.current != null) {
                ModalBottomSheetHost(Modifier.fillMaxSize()) { render(modal) }
            } else {
                ModalBottomSheet(onDismissRequest = dismiss, modifier = Modifier.fillMaxWidth()) { render(modal) }
            }
        }
        is AppRoute.TrackPlaylistAddersDialog -> {
            Dialog(onDismissRequest = dismiss) { render(modal) }
        }
        else -> {
            ModalBottomSheet(onDismissRequest = dismiss, modifier = Modifier.fillMaxWidth()) {
                render(modal)
            }
        }
    }
}


@Composable
private fun SettingsDestination(
    navController: NavHostController,
    entry: NavBackStackEntry,
    activeModalRoute: MutableState<AppRoute?>,
    hostsModals: Boolean = false,
    content: @Composable () -> Unit,
) {
    val mobile = LocalDinoSettings.current != null
    val history = if (mobile) settingsBackHistory(navController, entry) { activeModalRoute.value != null } else null
    CompositionLocalProvider(LocalSettingsBackHistory provides history) {
        if (mobile && hostsModals) ModalBottomSheetHost(Modifier.fillMaxSize(), content) else content()
    }
}
