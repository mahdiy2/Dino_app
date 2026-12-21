package com.dino.message.corefeature.domain.session

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

interface LoginChangeSource {
    val loginChanges: Flow<Any>
}

/** An idle database need not emit again when its screen loses the login. */
fun <T> AuthSessionStore.visibleWhileLoggedIn(
    login: Any, account: String, rows: Flow<List<T>>,
): Flow<List<T>> {
    val changes = (this as? LoginChangeSource)?.loginChanges ?: flowOf(login)
    return combine(changes, rows) { active, items ->
        if (active === login && loginIdentity() === login && messagingAccount() == account) items else emptyList()
    }
}

interface AuthSessionStore {
    val verifiedPeers: com.dino.message.corefeature.data.spref.VerifiedPeers? get() = null
    fun messagingAccount(): String? = getUsername()
    fun loginIdentity(): Any = this
    fun setToken(token: String)
    fun acceptRefreshedToken(token: String): Boolean {
        setToken(token)
        return true
    }
    fun getToken(): String

    fun setRefreshToken(token: String)
    fun getRefreshToken(): String

    fun savePrivateKey(privateKey: String)
    fun getPrivateKey(): String?

    fun savePublicKey(publicKey: String)
    fun getPublicKey(): String?
    fun canSendEncryptedMessages(): Boolean = true
    fun allowsLegacyEncryptedQueue(): Boolean = true
    fun setEncryptedMessagingEnabled(enabled: Boolean) = Unit

    fun saveKeyPair(privateKey: String, publicKey: String) {
        savePrivateKey(privateKey)
        savePublicKey(publicKey)
    }

    fun setUserLogIn(isLogIn: Boolean)
    fun getUserLogIn(): Boolean

    fun setUsername(username: String)
    fun getUsername(): String?

    fun stageRegistration(username: String, privateKey: String, publicKey: String, nonce: String) {
        clearPendingRegistration()
        savePendingPrivateKey(privateKey)
        savePendingPublicKey(publicKey)
        savePendingRegistrationUsername(username)
        savePendingRegistrationNonce(nonce)
    }

    fun savePendingPrivateKey(privateKey: String)
    fun getPendingPrivateKey(): String?

    fun savePendingPublicKey(publicKey: String)
    fun getPendingPublicKey(): String?

    fun savePendingRegistrationId(registrationId: String)
    fun getPendingRegistrationId(): String?

    fun savePendingRegistrationUsername(username: String)
    fun getPendingRegistrationUsername(): String?

    fun savePendingRegistrationNonce(nonce: String)
    fun getPendingRegistrationNonce(): String?

    fun savePendingRegistrationExpiresAt(expiresAtEpochMillis: Long)
    fun getPendingRegistrationExpiresAt(): Long

    fun hasPendingRegistration(): Boolean
    fun finalizePendingRegistration()
    fun clearPendingRegistration()

    fun markThreadRefreshAfterPost()
    fun consumeThreadRefreshAfterPost(): Boolean

    fun clearAuthSession()
    fun clearAll()

    fun saveDeviceSyncUserId(userId: String)
    fun getDeviceSyncUserId(): String?

    fun saveDeviceSyncDeviceId(deviceId: String)
    fun getDeviceSyncDeviceId(): String?
}
