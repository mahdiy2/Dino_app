package com.dino.message.spashscreen.viewmodel

import com.dino.message.authfeature.domain.usecase.SyncDeviceIdUseCase
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.domain.settings.AppSettingsStore
import com.dino.message.corefeature.domain.system.AppClock
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.navigation.StoredAccountKeyRecovery
import kotlinx.coroutines.CancellationException
import com.dino.message.profilefeature.domain.usecase.GetMyProfileUseCase
import com.dino.message.updatefeature.presentation.viewmodel.startupDestination
import kotlinx.coroutines.flow.first

internal class AndroidStartupSession(
    private val settings: AppSettingsStore,
    private val session: AuthSessionStore,
    private val getMyProfile: GetMyProfileUseCase,
    private val syncDeviceId: SyncDeviceIdUseCase,
    private val clock: AppClock,
    private val keyRecovery: StoredAccountKeyRecovery,
) {
    suspend fun prepare(): AppRoute {
        if (session.getUserLogIn()) {
            try {
                keyRecovery.refreshMessagingKey()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the staged key for retry when the account key becomes available.
            }
            refreshBadgeCacheIfNeeded()
            syncDeviceId.execute().collect { }
        } else {
            settings.clearBadgeAccessCache()
        }
        return startupDestination(session)
    }

    private suspend fun refreshBadgeCacheIfNeeded() {
        val lastSync = settings.getBadgeAccessLastSyncEpochMillis().first()
        val now = clock.currentTimeMillis()
        if (now - lastSync in 0 until BADGE_CACHE_TTL_MILLIS) return
        val result = getMyProfile.execute().first { it !is Resource.Loading }
        if (result is Resource.Success) {
            settings.saveBadgeAccessCache(!result.data.badge.isNullOrBlank(), now)
        }
    }

    private companion object {
        const val BADGE_CACHE_TTL_MILLIS = 24L * 60L * 60L * 1000L
    }
}
