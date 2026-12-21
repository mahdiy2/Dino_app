package com.dino.message.corefeature.data.spref

import com.dino.message.corefeature.data.remote.util.CommonUuid
import com.dino.message.corefeature.data.util.Constants.REFRESH_TOKEN_KEY
import com.dino.message.corefeature.data.util.Constants.TOKEN_KEY
import com.dino.message.corefeature.domain.session.AuthSessionStore

/**
 * The `SPrefManager` class provides a shared preferences manager for
 * storing and retrieving data using a platform secure key-value store.
 *
 * @param secureStore The secure storage implementation supplied by the platform layer.
 */
class SPrefManager constructor(
    private val secureStore: SecureKeyValueStore
) : AuthSessionStore, com.dino.message.corefeature.domain.session.LoginChangeSource {
    override val verifiedPeers = VerifiedPeers(secureStore)

    // Process-local identity changes even when a new login reuses the same name and token.
    private val login = kotlinx.coroutines.flow.MutableStateFlow(Any())
    override fun loginIdentity(): Any = login.value
    override val loginChanges: kotlinx.coroutines.flow.Flow<Any> get() = login

    init {
        // Upgrade an already signed-in old-server session once, before concurrent recovery starts.
        if (getUserLogIn() && existingMediaSubmissionSessionId() == null) {
            secureStore.putString(MEDIA_SUBMISSION_SESSION_ID, CommonUuid.randomUuidString())
        }
    }

    override fun messagingAccount(): String? {
        val identity = loginIdentity()
        val name = getUsername()?.trim() ?: return null
        val token = getToken()
        if (!getUserLogIn()) return null
        if (token.isBlank()) return secureStore.getString(SUSPENDED_PARTITION)?.takeIf {
            identity === loginIdentity() && com.dino.message.corefeature.domain.session.wireUsername(it) == name
        }
        val partition = com.dino.message.corefeature.domain.session.messagingPartition(
            name, token, existingMediaSubmissionSessionId().orEmpty()
        ) ?: return null
        return partition.takeIf { identity === loginIdentity() && token == getToken() }
    }

    private companion object {
        const val SUSPENDED_PARTITION = "messaging_suspended_partition"
        const val KEY_OWNER = "phone_key_owner"
        const val PRIVATE_KEY = "PRIVATE_KEY"
        const val PUBLIC_KEY = "PUBLIC_KEY"
        const val USER_LOG_IN = "USER_LOG_IN"
        const val USER_NAME = "USER_NAME"

        const val PENDING_PRIVATE_KEY = "PENDING_PRIVATE_KEY"
        const val PENDING_PUBLIC_KEY = "PENDING_PUBLIC_KEY"
        const val PENDING_REGISTRATION_ID = "PENDING_REGISTRATION_ID"
        const val PENDING_REGISTRATION_USERNAME = "PENDING_REGISTRATION_USERNAME"
        const val PENDING_REGISTRATION_NONCE = "PENDING_REGISTRATION_NONCE"
        const val PENDING_REGISTRATION_EXPIRES_AT = "PENDING_REGISTRATION_EXPIRES_AT"
        const val THREAD_REFRESH_AFTER_POST = "THREAD_REFRESH_AFTER_POST"
        const val MEDIA_SUBMISSION_SESSION_ID = "media_submission_session_id"
        const val DEVICE_SYNC_USER_ID = "device_sync_user_id"
        const val DEVICE_SYNC_DEVICE_ID = "device_sync_device_id"
    }

    fun upgradedLogins(account: String): Set<String> =
        if (account == messagingAccount()) secureStore.verifiedLogins(account) else emptySet()

    fun credentialPartition(token: String, type: String): String? {
        val name = getUsername() ?: return null
        return com.dino.message.corefeature.domain.session.messagingPartition(
            name, token, existingMediaSubmissionSessionId().orEmpty(), type,
        )
    }

    fun verifiedMediaRefresh(token: String, access: String = getToken()): Boolean {
        val account = messagingAccount() ?: return false
        val credential = credentialPartition(token, "refresh") ?: return false
        if (credential == account) return true
        if (!credential.startsWith("login:") || !account.startsWith("acct:")) return false
        // Previous login UUIDs prove ownership of staged bytes, not of a refresh
        // credential. The current server-issued access token must name this exact JTI.
        return com.dino.message.corefeature.domain.session.verifiedUpgrade(
            getUsername() ?: return false, credential, token, access,
        ) == account
    }

    fun verifiedReplacement(token: String): Boolean {
        val account = messagingAccount() ?: return false
        if (credentialPartition(token, "access") == account) return true
        return com.dino.message.corefeature.domain.session.verifiedUpgrade(
            getUsername() ?: return false, account, getRefreshToken(), token,
        ) != null
    }

    override fun acceptRefreshedToken(token: String): Boolean {
        val previous = messagingAccount() ?: return false
        val next = credentialPartition(token, "access") ?: return false
        if (previous != next && !previous.startsWith("login:")) return false
        if (previous != next) {
            val verified = com.dino.message.corefeature.domain.session.verifiedUpgrade(
                checkNotNull(getUsername()), previous, getRefreshToken(), token,
            )
            if (verified == next) secureStore.rememberUpgrade(next, previous)
        }
        setToken(token)
        if (previous != next) onMessagingLogin?.invoke()
        return true
    }

    override fun setToken(token: String) {
        val name = getUsername()
        if (name != null && getUserLogIn()) {
            fun partition(value: String) = com.dino.message.corefeature.domain.session.messagingPartition(name, value, "legacy")
            val previous = if (getToken().isBlank()) secureStore.getString(SUSPENDED_PARTITION) else partition(getToken())
            if (token.isNotBlank() && previous != partition(token) &&
                !(previous?.startsWith("login:") == true && partition(token)?.startsWith("login:") == true)) {
                invalidateMediaSubmissionSession()
                secureStore.putString(MEDIA_SUBMISSION_SESSION_ID, CommonUuid.randomUuidString())
            }
        }
        if (token.isBlank() && getUserLogIn()) {
            messagingAccount()?.let { secureStore.putString(SUSPENDED_PARTITION, it) }
        } else secureStore.remove(SUSPENDED_PARTITION)
        secureStore.putString(TOKEN_KEY, token)
    }

    /**
     * Retrieves the token from the shared preferences.
     *
     * @return The token as a String. If the value is not found,
     * returns an empty string.
     */
    override fun getToken(): String {
        return secureStore.getString(TOKEN_KEY, "") ?: ""
    }

    /**
     * Sets the refresh token in the shared preferences.
     *
     * @param token The refresh token to be set.
     */
    override fun setRefreshToken(token: String) {
        secureStore.putString(REFRESH_TOKEN_KEY, token)
    }

    /**
     * Retrieves the refresh token from the shared preferences.
     *
     * @return The refresh token as a String. If the value is not found,
     * returns an empty string.
     */
    override fun getRefreshToken(): String {
        return secureStore.getString(REFRESH_TOKEN_KEY, "") ?: ""
    }

    private val encryptedMessagingEnabled = kotlinx.coroutines.flow.MutableStateFlow(false)

    override fun setEncryptedMessagingEnabled(enabled: Boolean) {
        encryptedMessagingEnabled.value = enabled
    }

    override fun allowsLegacyEncryptedQueue(): Boolean =
        !secureStore.getBoolean("phone_key_replaced:${getUsername().orEmpty()}", false)

    // A verified server upgrade or a replacement login must re-establish key
    // ownership before the new partition can read the previous active pair.
    private fun ownsActivePair(): Boolean {
        val owner = secureStore.getString(KEY_OWNER) ?: return true
        if (!getUserLogIn()) return true // sign-in may stage a pair before installing credentials
        val partition = messagingAccount() ?: return false
        return owner == partition || (partition.startsWith("login:") && owner == getUsername())
    }

    override fun canSendEncryptedMessages(): Boolean =
        encryptedMessagingEnabled.value && getUserLogIn() && ownsActivePair()

    internal fun saveOwnedKeyPair(login: Any, owner: String, privateKey: String, publicKey: String) {
        check(login === loginIdentity())
        setEncryptedMessagingEnabled(false)
        secureStore.putStringsDurably(mapOf(KEY_OWNER to owner, PRIVATE_KEY to privateKey, PUBLIC_KEY to publicKey))
        check(login === loginIdentity())
    }

    override fun savePrivateKey(privateKey: String) {
        secureStore.putString(PRIVATE_KEY, privateKey)
    }

    override fun getPrivateKey(): String? {
        return if (ownsActivePair()) secureStore.getString(PRIVATE_KEY, null) else null
    }

    override fun savePublicKey(publicKey: String) {
        secureStore.putString(PUBLIC_KEY, publicKey)
    }

    override fun saveKeyPair(privateKey: String, publicKey: String) {
        secureStore.putStringsDurably(mapOf(PRIVATE_KEY to privateKey, PUBLIC_KEY to publicKey))
    }

    override fun getPublicKey(): String? {
        return if (ownsActivePair()) secureStore.getString(PUBLIC_KEY, null) else null
    }

    override fun setUserLogIn(isLogIn: Boolean){
        if (!isLogIn) {
            setEncryptedMessagingEnabled(false)
            invalidateMediaSubmissionSession()
        }
        if (isLogIn && existingMediaSubmissionSessionId() == null) {
            secureStore.putString(MEDIA_SUBMISSION_SESSION_ID, CommonUuid.randomUuidString())
        }
        secureStore.putBoolean(USER_LOG_IN, isLogIn)
        if (isLogIn) onMessagingLogin?.invoke()
    }

    override fun getUserLogIn(): Boolean {
        return secureStore.getBoolean(USER_LOG_IN, false)
    }

    override fun setUsername(username: String){
        if (getUsername() != username) invalidateMediaSubmissionSession()
        secureStore.putString(USER_NAME, username)
    }
    override fun getUsername(): String?{
        return secureStore.getString(USER_NAME, null)
    }

    override fun stageRegistration(username: String, privateKey: String, publicKey: String, nonce: String) {
        secureStore.putStringsDurably(mapOf(
            PENDING_REGISTRATION_USERNAME to username,
            PENDING_PRIVATE_KEY to privateKey,
            PENDING_PUBLIC_KEY to publicKey,
            PENDING_REGISTRATION_NONCE to nonce,
            PENDING_REGISTRATION_ID to "",
        ))
    }

    override fun savePendingPrivateKey(privateKey: String) {
        secureStore.putString(PENDING_PRIVATE_KEY, privateKey)
    }

    override fun getPendingPrivateKey(): String? {
        return secureStore.getString(PENDING_PRIVATE_KEY, null)
    }

    override fun savePendingPublicKey(publicKey: String) {
        secureStore.putString(PENDING_PUBLIC_KEY, publicKey)
    }

    override fun getPendingPublicKey(): String? {
        return secureStore.getString(PENDING_PUBLIC_KEY, null)
    }

    override fun savePendingRegistrationId(registrationId: String) {
        secureStore.putStringsDurably(mapOf(PENDING_REGISTRATION_ID to registrationId))
    }

    override fun getPendingRegistrationId(): String? {
        return secureStore.getString(PENDING_REGISTRATION_ID, null)?.takeIf { it.isNotBlank() }
    }

    override fun savePendingRegistrationUsername(username: String) {
        secureStore.putString(PENDING_REGISTRATION_USERNAME, username)
    }

    override fun getPendingRegistrationUsername(): String? {
        return secureStore.getString(PENDING_REGISTRATION_USERNAME, null)
    }

    override fun savePendingRegistrationNonce(nonce: String) {
        secureStore.putString(PENDING_REGISTRATION_NONCE, nonce)
    }

    override fun getPendingRegistrationNonce(): String? {
        return secureStore.getString(PENDING_REGISTRATION_NONCE, null)
    }

    override fun savePendingRegistrationExpiresAt(expiresAtEpochMillis: Long) {
        secureStore.putLong(PENDING_REGISTRATION_EXPIRES_AT, expiresAtEpochMillis)
    }

    override fun getPendingRegistrationExpiresAt(): Long {
        return secureStore.getLong(PENDING_REGISTRATION_EXPIRES_AT, 0L)
    }

    override fun hasPendingRegistration(): Boolean {
        return !getPendingPrivateKey().isNullOrBlank() &&
            !getPendingPublicKey().isNullOrBlank() &&
            !getPendingRegistrationId().isNullOrBlank()
    }

    override fun finalizePendingRegistration() {
        val pendingPrivateKey = getPendingPrivateKey()
        val pendingPublicKey = getPendingPublicKey()
        if (!pendingPrivateKey.isNullOrBlank() && !pendingPublicKey.isNullOrBlank()) {
            saveKeyPair(pendingPrivateKey, pendingPublicKey)
        }
        clearPendingRegistration()
    }

    override fun clearPendingRegistration() {
        secureStore
            .remove(PENDING_PRIVATE_KEY)
            .remove(PENDING_PUBLIC_KEY)
            .remove(PENDING_REGISTRATION_ID)
            .remove(PENDING_REGISTRATION_USERNAME)
            .remove(PENDING_REGISTRATION_NONCE)
            .remove(PENDING_REGISTRATION_EXPIRES_AT)
            .apply()
    }

    override fun markThreadRefreshAfterPost() {
        secureStore.putBoolean(THREAD_REFRESH_AFTER_POST, true)
    }

    override fun consumeThreadRefreshAfterPost(): Boolean {
        val shouldRefresh = secureStore.getBoolean(THREAD_REFRESH_AFTER_POST, false)
        if (shouldRefresh) {
            secureStore.putBoolean(THREAD_REFRESH_AFTER_POST, false)
        }
        return shouldRefresh
    }

    override fun clearAuthSession() {
        setEncryptedMessagingEnabled(false)
        invalidateMediaSubmissionSession()
        secureStore
            .remove(TOKEN_KEY)
            .remove(REFRESH_TOKEN_KEY)
            .remove(USER_NAME)
            .remove(DEVICE_SYNC_USER_ID)
            .remove(DEVICE_SYNC_DEVICE_ID)
        secureStore.putBoolean(USER_LOG_IN, false)
        secureStore
            .apply()
    }

    override fun clearAll() {
        setEncryptedMessagingEnabled(false)
        invalidateMediaSubmissionSession()
        secureStore.clear()
    }

    var onMessagingLogin: (() -> Unit)? = null

    fun existingMediaSubmissionSessionId(): String? =
        secureStore.getString(MEDIA_SUBMISSION_SESSION_ID, null)

    private fun invalidateMediaSubmissionSession() {
        login.value = Any()
        secureStore.remove(SUSPENDED_PARTITION).remove(MEDIA_SUBMISSION_SESSION_ID).apply()
    }

    override fun saveDeviceSyncUserId(userId: String) {
        secureStore.putString(DEVICE_SYNC_USER_ID, userId)
    }

    override fun getDeviceSyncUserId(): String? {
        return secureStore.getString(DEVICE_SYNC_USER_ID, null)
    }

    override fun saveDeviceSyncDeviceId(deviceId: String) {
        secureStore.putString(DEVICE_SYNC_DEVICE_ID, deviceId)
    }

    override fun getDeviceSyncDeviceId(): String? {
        return secureStore.getString(DEVICE_SYNC_DEVICE_ID, null)
    }

    fun clearDeviceSyncState() {
        secureStore.remove(DEVICE_SYNC_USER_ID).remove(DEVICE_SYNC_DEVICE_ID).apply()
    }

}


// AS stored a single predecessor. Keep that evidence readable across upgrades.
// Only the verified refresh paths below may add links.
internal fun SecureKeyValueStore.verifiedLogins(account: String): Set<String> {
    if (!account.startsWith("acct:")) return emptySet()
    val saved = getString("upgrades:$account")?.let {
        kotlinx.serialization.json.Json.decodeFromString<List<String>>(it)
    }.orEmpty()
    return (saved + listOfNotNull(getString("upgrade:$account"))).filterTo(linkedSetOf()) {
        it.startsWith("login:") && it.substringAfter(':').substringBefore(':').isNotBlank() &&
            com.dino.message.corefeature.domain.session.wireUsername(it) ==
                com.dino.message.corefeature.domain.session.wireUsername(account)
    }
}

internal fun SecureKeyValueStore.rememberUpgrade(account: String, previous: String) {
    val links = listOf(previous) + verifiedLogins(account)
    putStringsDurably(mapOf("upgrades:$account" to
        kotlinx.serialization.json.Json.encodeToString(links.distinct())))
}
