package com.dino.message.updatefeature.presentation.viewmodel

import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.presentation.util.PopBackStackLevel
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.util.UiEventBus

class AppUpdateViewModel constructor(
    uiEventBus: UiEventBus,
    private val sPrefManager: AuthSessionStore,
) : ScopedStateHolder(),
    HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    fun continueWithoutUpdate() {
        navigateWithPopBackStackToDestination(startupDestination(sPrefManager), scope, PopBackStackLevel.ALL)
    }
}

fun startupDestination(session: AuthSessionStore): AppRoute = when {
    session.getUserLogIn() -> AppRoute.Thread
    else -> AppRoute.Register()
}
