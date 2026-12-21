package com.dino.message.preview

import com.dino.message.corefeature.data.spref.verifiedLogins
import com.dino.message.corefeature.data.spref.rememberUpgrade
import com.dino.message.corefeature.data.spref.SecureKeyValueStore
import com.dino.message.corefeature.presentation.navigation.AccountKeyApi
import com.dino.message.corefeature.presentation.navigation.AccountPublicKey
import com.dino.message.corefeature.presentation.navigation.replacePhoneKey
import com.dino.message.corefeature.presentation.navigation.RotateShellKey
import com.dino.message.corefeature.presentation.navigation.ShellCredentials
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.dino.message.corefeature.presentation.navigation.ShellSession
import com.dino.message.corefeature.presentation.navigation.ShellSessionExpiredException
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal class NativeShellSession(
    private val http: HttpClient,
    private val store: SecureKeyValueStore,
    private val storageDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val sessionKey: String = "desktop_auth_session",
    private val revokeInstallation: (suspend (String, String?) -> Unit)? = null,
) : ShellSession, AccountKeyApi {
    override var attachmentTransport: com.dino.message.corefeature.data.upload.AttachmentTransport? = null
    private val refreshLock = Mutex()
    private data class Identity(val account: String, val token: String, val partition: String, val login: Any)
    fun upgradedLogins(account: String): Set<String> =
        if (account == identity.value?.partition) store.verifiedLogins(account) else emptySet()

    override fun keyOwner(username: String) = messagingAccount(username) ?: throw ShellSessionExpiredException()
    override fun keyLogin() = featureLogin() ?: throw ShellSessionExpiredException()
    override val verifiedPeers = com.dino.message.corefeature.data.spref.VerifiedPeers(store)
    override fun featureLogin() = identity.value?.login
    override fun messagingAccount(username: String) = identity.value?.takeIf { it.account == username }?.partition

    private fun authenticatedIdentity(saved: SavedSession, token: String, previous: Identity? = null): Identity {
        val partition = com.dino.message.corefeature.domain.session.messagingPartition(saved.username, token, saved.loginId)
            ?: throw ShellSessionExpiredException()
        if (saved.claimedPartition != null && saved.claimedPartition != partition)
            throw ShellSessionExpiredException()
        if (previous != null && previous.partition != partition && !previous.partition.startsWith("login:"))
            throw ShellSessionExpiredException()
        return Identity(saved.username, token, partition, previous?.takeIf { it.partition == partition }?.login ?: Any())
    }
    private val identity = kotlinx.coroutines.flow.MutableStateFlow<Identity?>(null)
    override val featureLogins = identity.map { it?.login }.distinctUntilChanged()
    private val accessToken get() = identity.value?.token
    val currentAccount get() = identity.value?.account

    override suspend fun restore(): String? = refreshLock.withLock { restoreLocked() }

    private suspend fun restoreLocked(): String? {
        val saved = readSavedSession() ?: return null
        val response = http.post("api/auth/refresh") { bearerAuth(saved.refreshToken) }
        if (response.status.value in setOf(401, 403, 422)) {
            clearSession()
            return null
        }
        check(response.status.isSuccess()) { "Could not restore session" }
        val restored = authenticatedIdentity(saved, response.body<AccessToken>().access_token, identity.value)
        withContext(storageDispatcher) {
            if (saved.claimedPartition == null) {
                val previous = "login:${saved.loginId}:${saved.username}"
                val verified = com.dino.message.corefeature.domain.session.verifiedUpgrade(
                    saved.username, previous, saved.refreshToken, restored.token,
                )
                if (verified == restored.partition)
                    store.rememberUpgrade(verified, previous)
            }
            store.putString(sessionKey, Json.encodeToString(saved.copy(
                claimedPartition = restored.partition.takeIf { it.startsWith("acct:") },
            )))
        }
        identity.value = restored
        return saved.username
    }

    override suspend fun signIn(username: String, password: String): String = refreshLock.withLock {
        val response = http.post("api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(ShellCredentials(username, password))
        }
        check(response.status.isSuccess()) { "Sign-in failed" }
        val tokens = response.body<LoginTokens>()
        check(tokens.refresh_token.isNotBlank()) { "Missing refresh token" }
        val saved = SavedSession(username, tokens.refresh_token)
        val signedIn = authenticatedIdentity(saved, tokens.access_token)
        withContext(storageDispatcher) {
            store.putString(sessionKey, Json.encodeToString(saved.copy(
                claimedPartition = signedIn.partition.takeIf { it.startsWith("acct:") },
            )))
        }
        identity.value = signedIn
        username
    }

    override fun ownsFeatureSession(username: String) = currentAccount == username

    override fun featureAccessToken(expectedAccount: String?): String =
        identity.value?.takeIf { expectedAccount == null || it.account == expectedAccount }?.token.orEmpty()

    override suspend fun renewFeatureAccessToken(previous: String, expectedAccount: String?): String =
        refreshLock.withLock {
            if (expectedAccount != null && currentAccount != expectedAccount) throw ShellSessionExpiredException()
            if (accessToken.orEmpty() == previous) restoreLocked()
            featureAccessToken(expectedAccount)
        }

    override suspend fun signOut() {
        val credentials = refreshLock.withLock {
            val previous = accessToken
            val refresh = try {
                if (previous != null && revokeInstallation != null) readSavedSession()?.refreshToken else null
            } finally {
                clearSession()
            }
            previous?.let { it to refresh }
        }
        if (credentials != null) revokeInstallation?.invoke(credentials.first, credentials.second)
    }

    private suspend fun readSavedSession(): SavedSession? = withContext(storageDispatcher) {
        store.getString(sessionKey)?.let { Json.decodeFromString<SavedSession>(it) }
    }

    private suspend fun clearSession() {
        identity.value = null
        withContext(storageDispatcher) { store.remove(sessionKey).apply() }
    }

    override suspend fun currentKey(): AccountPublicKey {
        val response = authenticated { token ->
            http.get("api/auth/keys/status?include_public_key=1") { bearerAuth(token) }
        }
        check(response.status.isSuccess()) { "Could not read the account key." }
        return response.body()
    }

    override suspend fun rotate(password: String, publicKey: String) {
        val login = keyLogin()
        val account = currentKey().username
        val owner = keyOwner(account)
        val credentials = http.post("api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(ShellCredentials(account, password))
        }
        check(credentials.status.isSuccess()) { "Password verification failed." }
        val confirmedToken = credentials.body<LoginTokens>().access_token
        val confirmed = com.dino.message.corefeature.domain.session.messagingPartition(
            account, confirmedToken, owner.substringAfter(':').substringBefore(':'),
        )
        if (login !== keyLogin() || confirmed != owner) throw ShellSessionExpiredException()
        val response = http.post("api/auth/keys/rotate") {
            bearerAuth(confirmedToken)
            contentType(ContentType.Application.Json)
            setBody(RotateShellKey(publicKey = publicKey))
        }
        check(response.status.isSuccess()) { "Could not replace the account key." }
    }

    override suspend fun replace(expected: String?, password: String, publicKey: String) {
        val credential = refreshLock.withLock {
            accessToken ?: restoreLocked()?.let { accessToken }
        } ?: throw ShellSessionExpiredException()
        http.replacePhoneKey(credential, expected, password, publicKey)
    }

    private suspend fun authenticated(request: suspend (String) -> HttpResponse): HttpResponse {
        val previous = refreshLock.withLock {
            identity.value ?: restoreLocked()?.let { identity.value }
        } ?: throw ShellSessionExpiredException()
        val response = request(previous.token)
        if (featureLogin() !== previous.login) throw ShellSessionExpiredException()
        if (response.status.value != 401) return response
        val refreshed = renewFeatureAccessToken(previous.token, previous.account)
        if (refreshed.isBlank()) throw ShellSessionExpiredException()
        return request(refreshed).also {
            if (featureLogin() !== previous.login) throw ShellSessionExpiredException()
        }
    }

    @Serializable
    private data class AccessToken(val access_token: String)

    @Serializable
    private data class SavedSession(
        val username: String, val refreshToken: String,
        val claimedPartition: String? = null,
        val loginId: String = com.dino.message.corefeature.data.remote.util.CommonUuid.randomUuidString(),
    )

    @Serializable
    private data class LoginTokens(val refresh_token: String, val access_token: String)

}
