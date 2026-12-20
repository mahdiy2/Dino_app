package com.dino.message.corefeature.presentation.navigation

import com.dino.message.authfeature.domain.model.AccountKeyRecord
import com.dino.message.authfeature.domain.model.AccountKeyVault
import com.dino.message.authfeature.domain.usecase.GetKeyStatusUseCase
import com.dino.message.corefeature.data.spref.SecureKeyValueStore
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.data.spref.SPrefManager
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
    private val session: SPrefManager,
    private val store: SecureKeyValueStore,
    private val keyRecords: SecureKeyValueStore,
    private val crypto: MessageCrypto,
    private val keyStatus: GetKeyStatusUseCase,
    private val http: HttpClient,
) {
    private val keyMutations = Mutex()
    private val activeAccount = MutableStateFlow<String?>(null)
    val sendingAccount = activeAccount.asStateFlow()

    private fun keyOwner(username: String, token: String): String =
        com.dino.message.corefeature.domain.session.messagingPartition(username, token, "")
            ?.takeIf { it.startsWith("acct:") } ?: username

    private fun activeOwner(username: String) =
        session.messagingAccount()?.takeIf { it.startsWith("acct:") } ?: username

    suspend fun checkForSignIn(username: String, accessToken: String): String? {
        val api = keyApi(username, accessToken)
        val login = session.loginIdentity()
        val owner = keyOwner(username, accessToken)
        val workflow = keys(username, api, owner)
        val identity = api.currentKey()
        val key = workflow.open("", identity) ?: if (identity.publicKey == null) {
            workflow.usePhone(identity, "")
        } else {
            return identity.publicKey
        }
        activate(username, key, owner, login)
        return null
    }

    suspend fun replaceOnSignIn(username: String, accessToken: String, expected: String, password: String) {
        val login = session.loginIdentity()
        val owner = keyOwner(username, accessToken)
        val key = keys(username, keyApi(username, accessToken), owner).usePhone(AccountPublicKey(username, expected), password)
        activate(username, key, owner, login)
    }

    internal suspend fun adoptRegisteredKey(username: String, key: AccountKeyRecord, token: String) =
        activate(username, key, keyOwner(username, token), session.loginIdentity())

    fun openReadOnlySession(username: String, accessToken: String? = null) {
        val login = session.loginIdentity()
        val owner = if (accessToken == null) activeOwner(username) else keyOwner(username, accessToken)
        session.setEncryptedMessagingEnabled(false)
        activeAccount.value = null
        val saved = if (owner.startsWith("acct:")) localKey(owner) else null
        preserveLocalKey()
        session.saveOwnedKeyPair(login, owner, saved?.privateKey.orEmpty(), saved?.publicKey.orEmpty())
    }

    suspend fun currentServerKey(): String? {
        val username = activeUsername()
        return keyApi(username).currentKey().publicKey
    }

    suspend fun completeReset(expected: String?, password: String) = keyMutations.withLock {
        val username = activeUsername()
        val login = session.loginIdentity()
        val owner = activeOwner(username)
        val key = keys(username, keyApi(username), owner).usePhone(AccountPublicKey(username, expected), password)
        if (session.getUserLogIn() && session.getUsername() == username) activate(username, key, owner, login)
        Unit
    }

    /** Cold workers may verify a known key, but must never initiate a reset or replacement. */
    suspend fun verifyForRecovery() = keyMutations.withLock {
        val account = session.messagingAccount()?.takeIf { it.startsWith("acct:") } ?: return@withLock
        val login = session.loginIdentity()
        if (session.canSendEncryptedMessages()) return@withLock
        val username = activeUsername()
        val api = keyApi(username)
        val identity = api.currentKey()
        if (identity.publicKey == null || login !== session.loginIdentity() || account != session.messagingAccount())
            return@withLock
        val verified = keys(username, api, account).open("", identity) ?: return@withLock
        if (login === session.loginIdentity() && account == session.messagingAccount())
            activate(username, verified, account, login)
    }

    suspend fun refreshMessagingKey() = keyMutations.withLock {
        val username = session.getUsername()?.takeIf { session.getUserLogIn() } ?: return@withLock
        val login = session.loginIdentity()
        val owner = activeOwner(username)
        val api = keyApi(username)
        val workflow = keys(username, api, owner)
        val identity = api.currentKey()
        if (login !== session.loginIdentity()) return@withLock
        val matched = workflow.open("", identity) ?: if (identity.publicKey == null) workflow.usePhone(identity, "") else null
        if (login !== session.loginIdentity() || !session.getUserLogIn() || session.getUsername() != username) return@withLock
        if (matched == null) {
            openReadOnlySession(username)
        } else {
            activate(username, matched, owner, login)
        }
    }

    suspend fun previousDraftKey(owner: String, publicKey: String): String? = withContext(Dispatchers.Default) {
        val login = session.loginIdentity()
        fun current() = login === session.loginIdentity() && owner == session.messagingAccount() &&
            owner.startsWith("acct:") && session.canSendEncryptedMessages()
        if (!current()) return@withContext null
        val slot = stagedKey(draftKeySlot(owner, publicKey))
        val encoded = keyRecords.getString(slot) ?: return@withContext null
        val record = Json.decodeFromString<AccountKeyRecord>(encoded)
        record.privateKey.takeIf { current() && record.publicKey == publicKey }
    }

    private fun activeUsername(): String =
        checkNotNull(session.getUsername()?.takeIf { session.getUserLogIn() })

    private fun localKey(username: String): AccountKeyRecord? {
        keyRecords.getString(stagedKey(username))?.let { return Json.decodeFromString(it) }
        val owner = store.getString(LOCAL_KEY_OWNER)
        if (owner != username || username.startsWith("acct:")) return null
        return legacyKey()
    }

    private fun preserveLocalKey() {
        val privateKey = session.getPrivateKey()?.takeIf { it.isNotBlank() } ?: return
        val slot = store.getString(LOCAL_KEY_OWNER)?.let(::stagedKey) ?: LEGACY_UNCLAIMED_KEY
        if (keyRecords.getString(slot) == null) {
            val record = AccountKeyRecord(privateKey, session.getPublicKey().orEmpty())
            keyRecords.putStringsDurably(mapOf(slot to Json.encodeToString(record)))
        }
    }

    private fun legacyKey(): AccountKeyRecord? =
        session.getPrivateKey()?.takeIf { it.isNotBlank() }?.let { AccountKeyRecord(it, session.getPublicKey().orEmpty()) }
            ?: keyRecords.getString(LEGACY_UNCLAIMED_KEY)?.let { Json.decodeFromString(it) }

    private suspend fun activate(username: String, key: AccountKeyRecord, owner: String, login: Any) = withContext(Dispatchers.Default) {
        check(login === session.loginIdentity())
        preserveLocalKey()
        keyRecords.preserveDraftKey(owner, key)
        check(login === session.loginIdentity())
        keyRecords.putStringsDurably(mapOf(stagedKey(owner) to Json.encodeToString(key)))
        check(login === session.loginIdentity())
        if (key.replacedOnPhone) store.putBoolean("phone_key_replaced:$username", true)
        session.saveOwnedKeyPair(login, owner, key.privateKey, key.publicKey)
        session.setEncryptedMessagingEnabled(true)
        activeAccount.value = username
    }

    private fun keys(username: String, api: AccountKeyApi, owner: String) = AccountKeyWorkflow(
        vault = object : AccountKeyVault {
            private val login = session.loginIdentity()
            override suspend fun exists(account: String) = read(account, "") != null

            override suspend fun read(account: String, passphrase: String): AccountKeyRecord? =
                if (account == username) {
                    // An older username slot is only a candidate for the cryptographic
                    // challenge in AccountKeyWorkflow.open, never a read-only login key.
                    localKey(username) ?: keyRecords.getString(LEGACY_UNCLAIMED_KEY)?.let { Json.decodeFromString(it) }
                        ?: legacyKey().takeIf { store.getString(LOCAL_KEY_OWNER) == null }
                } else {
                    (keyRecords.getString(stagedKey(account)) ?: store.getString(stagedKey(account)))?.let { Json.decodeFromString<AccountKeyRecord>(it) }
                }

            override suspend fun remove(account: String) {
                check(login === session.loginIdentity())
                keyRecords.remove(stagedKey(account)).apply()
                store.remove(stagedKey(account)).apply()
            }

            override suspend fun write(account: String, passphrase: String, record: AccountKeyRecord) =
                withContext(Dispatchers.Default) {
                    check(login === session.loginIdentity())
                    check(!session.getUserLogIn() || session.getUsername() == username)
                    keyRecords.preserveDraftKey(account, record)
                    check(login === session.loginIdentity())
                    keyRecords.putStringsDurably(mapOf(stagedKey(account) to Json.encodeToString(record)))
                }
        },
        api = object : AccountKeyApi by api {
            override fun keyOwner(username: String) = owner
            override fun keyLogin() = session.loginIdentity()
        },
        registration = null,
        crypto = crypto,
        needsPassphrase = false,
    )

    private fun keyApi(username: String, accessToken: String? = null) = object : AccountKeyApi {
        private val login = session.loginIdentity()
        override suspend fun currentKey(): AccountPublicKey {
            check(login === session.loginIdentity())
            val result = keyStatus.execute(accessToken).first { it !is Resource.Loading }
            check(login === session.loginIdentity())
            val identity = checkNotNull((result as? Resource.Success)?.data)
            check(identity.username == username && identity.hasServerPublicKey == !identity.publicKey.isNullOrBlank())
            return AccountPublicKey(username, identity.publicKey?.takeIf(String::isNotBlank))
        }

        override suspend fun rotate(password: String, publicKey: String) = error("Use checked phone replacement")

        override suspend fun replace(expected: String?, password: String, publicKey: String) {
            val token = accessToken ?: session.getToken()
            check(login === session.loginIdentity())
            http.replacePhoneKey(token, expected, password, publicKey)
        }
    }

    private fun stagedKey(slot: String) = "account_key:$slot"

    private companion object {
        const val LOCAL_KEY_OWNER = "phone_key_owner"
        const val LEGACY_UNCLAIMED_KEY = "phone_unclaimed_legacy_key"
    }
}
