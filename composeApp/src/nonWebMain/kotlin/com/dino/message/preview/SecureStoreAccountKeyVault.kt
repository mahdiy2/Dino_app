package com.dino.message.preview

import com.dino.message.authfeature.domain.model.AccountKeyRecord
import com.dino.message.authfeature.domain.model.AccountKeyVault
import com.dino.message.corefeature.data.spref.SecureKeyValueStore
import com.dino.message.corefeature.presentation.navigation.preserveDraftKey
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

internal class SecureStoreAccountKeyVault(
    private val store: SecureKeyValueStore,
    private val storageDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AccountKeyVault {
    var onChange: (() -> Unit)? = null

    override suspend fun exists(account: String) = withContext(storageDispatcher) {
        store.getString("account_key:$account") != null
    }

    override suspend fun read(account: String, passphrase: String) = withContext(storageDispatcher) {
        store.getString("account_key:$account")?.let {
            val record = Json.decodeFromString<AccountKeyRecord>(it)
            record.copy(replacedOnPhone = record.replacedOnPhone || store.getString(replacementKey(account)) == "true")
        }
    }

    override suspend fun remove(account: String) {
        withContext(storageDispatcher) {
            store.remove("account_key:$account").remove(replacementKey(account)).apply()
        }
        onChange?.invoke()
    }

    override suspend fun write(account: String, passphrase: String, record: AccountKeyRecord) {
        withContext(storageDispatcher) {
            store.preserveDraftKey(account, record)
            store.putStringsDurably(mapOf(
                replacementKey(account) to record.replacedOnPhone.toString(),
                "account_key:$account" to Json.encodeToString(record.copy(replacedOnPhone = false)),
            ))
        }
        onChange?.invoke()
    }

    private fun replacementKey(account: String) = "phone_key_replaced:$account"
}
