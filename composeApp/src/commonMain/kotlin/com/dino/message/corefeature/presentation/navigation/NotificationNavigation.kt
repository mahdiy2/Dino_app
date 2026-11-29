package com.dino.message.corefeature.presentation.navigation

import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute

fun NavDestination.acceptsMobileNotification(): Boolean =
    !hasRoute<AppRoute.Splash>() &&
        !hasRoute<AppRoute.Login>() &&
        !hasRoute<AppRoute.Register>() &&
        !hasRoute<AppRoute.PrivateKeyAlert>() &&
        !hasRoute<AppRoute.AppUpdate>()
