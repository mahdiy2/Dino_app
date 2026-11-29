package com.dino.message.preview

import com.dino.message.authfeature.domain.model.AccountKeyRecord
import com.dino.message.authfeature.domain.model.AccountKeyVault
import com.dino.message.corefeature.data.spref.SecureKeyValueStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

internal class SecureStoreAccountKeyVault(
    private val store: SecureKeyValueStore,
    private val storageDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AccountKeyVault {
    override suspend fun exists(account: String) = withContext(storageDispatcher) {
        store.getString("account_key:$account") != null
    }

    override suspend fun read(account: String, passphrase: String) = withContext(storageDispatcher) {
        store.getString("account_key:$account")?.let { Json.decodeFromString<AccountKeyRecord>(it) }
    }

    override suspend fun remove(account: String) {
        withContext(storageDispatcher) { store.remove("account_key:$account").apply() }
    }

    override suspend fun write(account: String, passphrase: String, record: AccountKeyRecord) {
        withContext(storageDispatcher) {
            store.putString("account_key:$account", Json.encodeToString(record))
        }
    }
}
