package com.dino.message.corefeature.presentation.navigation

import com.dino.message.authfeature.domain.model.AccountKeyRecord
import com.dino.message.authfeature.domain.model.AccountKeyVault
import com.dino.message.authfeature.domain.usecase.GetKeyStatusUseCase
import com.dino.message.corefeature.data.spref.SecureKeyValueStore
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.session.AuthSessionStore
import kotlinx.coroutines.Dispatchers
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Adapts the existing Android session keys to the shared verification and rotation workflow. */
class StoredAccountKeyRecovery(
    private val session: AuthSessionStore,
    private val store: SecureKeyValueStore,
    private val keyRecords: SecureKeyValueStore,
    private val crypto: MessageCrypto,
    private val keyStatus: GetKeyStatusUseCase,
    private val http: HttpClient,
) {
    private val keyMutations = Mutex()
    private val activeAccount = MutableStateFlow<String?>(null)
    val sendingAccount = activeAccount.asStateFlow()

    suspend fun checkForSignIn(username: String, accessToken: String): String? {
        val api = keyApi(username, accessToken)
        val workflow = keys(username, api)
        val identity = api.currentKey()
        val key = workflow.open("", identity) ?: if (identity.publicKey == null) {
            workflow.usePhone(identity, "")
        } else {
            return identity.publicKey
        }
        activate(username, key)
        return null
    }

    suspend fun replaceOnSignIn(username: String, accessToken: String, expected: String, password: String) {
        val key = keys(username, keyApi(username, accessToken)).usePhone(AccountPublicKey(username, expected), password)
        activate(username, key)
    }

    internal suspend fun adoptRegisteredKey(username: String, key: AccountKeyRecord) = activate(username, key)

    fun openReadOnlySession(username: String) {
        session.setEncryptedMessagingEnabled(false)
        activeAccount.value = null
        val saved = localKey(username)
        if (store.getString(LOCAL_KEY_OWNER) == null && keyRecords.getString(LEGACY_UNCLAIMED_KEY) == null) {
            legacyKey()?.let { keyRecords.putString(LEGACY_UNCLAIMED_KEY, Json.encodeToString(it)) }
        }
        store.putString(LOCAL_KEY_OWNER, username)
        session.saveKeyPair(saved?.privateKey.orEmpty(), saved?.publicKey.orEmpty())
    }

    suspend fun currentServerKey(): String? {
        val username = activeUsername()
        return keyApi(username).currentKey().publicKey
    }

    suspend fun completeReset(expected: String?, password: String) = keyMutations.withLock {
        val username = activeUsername()
        val key = keys(username, keyApi(username)).usePhone(AccountPublicKey(username, expected), password)
        if (session.getUserLogIn() && session.getUsername() == username) activate(username, key)
        Unit
    }

    suspend fun refreshMessagingKey() = keyMutations.withLock {
        val username = session.getUsername()?.takeIf { session.getUserLogIn() } ?: return@withLock
        val api = keyApi(username)
        val identity = api.currentKey()
        val workflow = keys(username, api)
        val matched = workflow.open("", identity) ?: if (identity.publicKey == null) workflow.usePhone(identity, "") else null
        if (!session.getUserLogIn() || session.getUsername() != username) return@withLock
        if (matched == null) {
            openReadOnlySession(username)
        } else {
            activate(username, matched)
        }
    }

    private fun activeUsername(): String =
        checkNotNull(session.getUsername()?.takeIf { session.getUserLogIn() })

    private fun localKey(username: String): AccountKeyRecord? {
        keyRecords.getString(stagedKey(username))?.let { return Json.decodeFromString(it) }
        val owner = store.getString(LOCAL_KEY_OWNER)
        if (owner != username) return null
        return legacyKey()
    }

    private fun legacyKey(): AccountKeyRecord? =
        session.getPrivateKey()?.takeIf { it.isNotBlank() }?.let { AccountKeyRecord(it, session.getPublicKey().orEmpty()) }
            ?: keyRecords.getString(LEGACY_UNCLAIMED_KEY)?.let { Json.decodeFromString(it) }

    private suspend fun activate(username: String, key: AccountKeyRecord) = withContext(Dispatchers.Default) {
        keyRecords.putStringsDurably(mapOf(stagedKey(username) to Json.encodeToString(key)))
        store.putString(LOCAL_KEY_OWNER, username)
        if (key.replacedOnPhone) store.putBoolean("phone_key_replaced:$username", true)
        session.saveKeyPair(key.privateKey, key.publicKey)
        session.setEncryptedMessagingEnabled(true)
        activeAccount.value = username
    }

    private fun keys(username: String, api: AccountKeyApi) = AccountKeyWorkflow(
        vault = object : AccountKeyVault {
            override suspend fun exists(account: String) = read(account, "") != null

            override suspend fun read(account: String, passphrase: String): AccountKeyRecord? =
                if (account == username) {
                    localKey(username) ?: keyRecords.getString(LEGACY_UNCLAIMED_KEY)?.let { Json.decodeFromString(it) }
                        ?: legacyKey().takeIf { store.getString(LOCAL_KEY_OWNER) == null }
                } else {
                    (keyRecords.getString(stagedKey(account)) ?: store.getString(stagedKey(account)))?.let { Json.decodeFromString<AccountKeyRecord>(it) }
                }

            override suspend fun remove(account: String) {
                keyRecords.remove(stagedKey(account)).apply()
                store.remove(stagedKey(account)).apply()
            }

            override suspend fun write(account: String, passphrase: String, record: AccountKeyRecord) =
                withContext(Dispatchers.Default) {
                    check(!session.getUserLogIn() || session.getUsername() == username)
                    keyRecords.putStringsDurably(mapOf(stagedKey(account) to Json.encodeToString(record)))
                }
        },
        api = api,
        registration = null,
        crypto = crypto,
        needsPassphrase = false,
    )

    private fun keyApi(username: String, accessToken: String? = null) = object : AccountKeyApi {
        override suspend fun currentKey(): AccountPublicKey {
            val result = keyStatus.execute(accessToken).first { it !is Resource.Loading }
            val identity = checkNotNull((result as? Resource.Success)?.data)
            check(identity.username == username && identity.hasServerPublicKey == !identity.publicKey.isNullOrBlank())
            return AccountPublicKey(username, identity.publicKey?.takeIf(String::isNotBlank))
        }

        override suspend fun rotate(password: String, publicKey: String) = error("Use checked phone replacement")

        override suspend fun replace(expected: String?, password: String, publicKey: String) {
            http.replacePhoneKey(accessToken ?: session.getToken(), expected, password, publicKey)
        }
    }

    private fun stagedKey(slot: String) = "account_key:$slot"

    private companion object {
        const val LOCAL_KEY_OWNER = "phone_key_owner"
        const val LEGACY_UNCLAIMED_KEY = "phone_unclaimed_legacy_key"
    }
}
