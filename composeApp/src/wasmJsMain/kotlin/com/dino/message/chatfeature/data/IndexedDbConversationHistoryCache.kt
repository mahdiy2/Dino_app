package com.dino.message.chatfeature.data

import com.dino.message.chatfeature.presentation.viewmodel.ConversationHistoryCache
import com.dino.message.chatfeature.presentation.viewmodel.ConversationHistoryStateHolder.Page
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class IndexedDbConversationHistoryCache(
    private val database: String = "secmessage-conversation-history",
) : ConversationHistoryCache {
    override suspend fun read(account: String, conversation: String): Page? =
        access(account, conversation, null)?.let { Json.decodeFromString<Page>(it) }

    override suspend fun write(account: String, conversation: String, page: Page) {
        val encryptedRows = page.rows.filterNot { it.plaintext }
        val encryptedPage = page.copy(
            rows = encryptedRows.sortedBy { it.timestamp }.takeLast(200),
            nextCursor = page.nextCursor.takeIf { encryptedRows.size <= 200 },
        )
        access(account, conversation, Json.encodeToString(encryptedPage))
    }

    private suspend fun access(account: String, conversation: String, data: String?): String? =
        suspendCancellableCoroutine { continuation ->
            accessHistory(database, account, conversation, data, continuation::resume) {
                continuation.resumeWithException(IllegalStateException(it))
            }
        }
}

@JsFun("""
(name, account, conversation, data, resolve, reject) => {
    const open = indexedDB.open(name, 1);
    open.onerror = () => reject(String(open.error));
    open.onupgradeneeded = () => open.result.createObjectStore('conversations');
    open.onsuccess = () => {
        const db = open.result;
        const tx = db.transaction('conversations', data === null ? 'readonly' : 'readwrite');
        const store = tx.objectStore('conversations');
        const key = [account, conversation];
        const request = data === null ? store.get(key) : store.put(data, key);
        tx.oncomplete = () => { db.close(); resolve(data === null ? request.result ?? null : null); };
        tx.onabort = () => { db.close(); reject(String(tx.error)); };
    };
}
""")
private external fun accessHistory(
    name: String,
    account: String,
    conversation: String,
    data: String?,
    resolve: (String?) -> Unit,
    reject: (String) -> Unit,
)
