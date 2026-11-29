package com.dino.message.corefeature.presentation.viewmodel

import com.dino.message.corefeature.presentation.navigation.PhoneMessagingStatus
import com.dino.message.corefeature.presentation.navigation.StoredAccountKeyRecovery
import com.dino.message.corefeature.presentation.util.UiEventBus

class PrivateKeyResetDialogViewModel(
    uiEventBus: UiEventBus,
    private val keyRecovery: StoredAccountKeyRecovery,
) : ScopedStateHolder(), HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    internal suspend fun loadStatus(): PhoneMessagingStatus {
        keyRecovery.refreshMessagingKey()
        return PhoneMessagingStatus(keyRecovery.sendingAccount.value != null, keyRecovery.currentServerKey())
    }

    suspend fun completeReset(expected: String?, password: String) = keyRecovery.completeReset(expected, password)

    fun dismissDialog() {
        navigateUp(scope)
    }
}
