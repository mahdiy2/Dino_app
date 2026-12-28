package com.dino.message.corefeature.domain.usecase

import com.dino.message.corefeature.domain.coroutine.AppDispatchers
import com.dino.message.corefeature.domain.filesystem.FileSystemProvider
import com.dino.message.corefeature.domain.notification.AppNotificationController
import com.dino.message.corefeature.domain.session.ActiveConversationStateCleaner
import com.dino.message.corefeature.domain.session.LocalMessageStoreCleaner
import com.dino.message.corefeature.domain.session.LocalSessionCleaner
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class ClearLocalSessionUseCase constructor(
    private val session: com.dino.message.corefeature.domain.session.AuthSessionStore,
    private val localSessionCleaner: LocalSessionCleaner,
    private val localMessageStoreCleaner: LocalMessageStoreCleaner,
    private val activeConversationStateCleaner: ActiveConversationStateCleaner,
    private val appNotificationController: AppNotificationController,
    private val fileSystemProvider: FileSystemProvider,
    private val dispatchers: AppDispatchers,
) {
    suspend fun execute() = withContext(NonCancellable) {
        // Retire authorization and listeners before suspending for disk cleanup.
        val account = session.messagingAccount()
        runCatching { appNotificationController.unregisterAndroidPush(session.getToken()) }
        localSessionCleaner.clearAll()
        appNotificationController.disconnectInAppNotifications()
        activeConversationStateCleaner.clearActiveConversations()
        runCatching { appNotificationController.clearAll() }
        runCatching { appNotificationController.clearPrivateMessageDedupe() }
        withContext(dispatchers.io) {
            if (!account.isNullOrBlank()) localMessageStoreCleaner.clearConversationCache(account)
            runCatching { fileSystemProvider.clearAppCacheDirectories() }
        }
        Unit
    }
}
