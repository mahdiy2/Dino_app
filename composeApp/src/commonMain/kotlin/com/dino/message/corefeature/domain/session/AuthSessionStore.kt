package com.dino.message.corefeature.domain.session

interface AuthSessionStore {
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
