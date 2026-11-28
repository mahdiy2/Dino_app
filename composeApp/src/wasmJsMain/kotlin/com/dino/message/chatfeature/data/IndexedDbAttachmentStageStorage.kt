package com.dino.message.chatfeature.data

import com.dino.message.chatfeature.presentation.viewmodel.AttachmentStageStorage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class IndexedDbAttachmentStageStorage(
    private val database: String = "secmessage-attachment-outbox",
) : AttachmentStageStorage {
    override suspend fun read(account: String, conversation: String): String? = access(account, conversation, "read", null)

    override suspend fun write(account: String, conversation: String, value: String) {
        access(account, conversation, "write", value)
    }

    override suspend fun remove(account: String, conversation: String, id: String) {
        access(account, conversation, "delete", id)
    }

    private suspend fun access(account: String, conversation: String, operation: String, data: String?): String? =
        suspendCancellableCoroutine { continuation ->
            accessAttachment(database, account, conversation, operation, data,
                { continuation.resume(it) }, { continuation.resumeWithException(IllegalStateException(it)) })
        }
}

@JsFun("""
(name, account, conversation, operation, data, resolve, reject) => {
    const open = indexedDB.open(name, 1);
    open.onerror = () => reject(String(open.error));
    open.onupgradeneeded = () => open.result.createObjectStore('attachments');
    open.onsuccess = () => {
        const db = open.result;
        const tx = db.transaction('attachments', operation === 'read' ? 'readonly' : 'readwrite');
        const store = tx.objectStore('attachments');
        const key = [account, conversation];
        const request = operation === 'write' ? store.add(data, key) : store.get(key);
        if (operation === 'delete') {
            request.onsuccess = () => {
                if (request.result && JSON.parse(request.result).id === data) store.delete(key);
            };
        }
        tx.oncomplete = () => { db.close(); resolve(operation === 'read' ? request.result ?? null : null); };
        tx.onabort = () => { db.close(); reject(String(tx.error)); };
    };
}
""")
private external fun accessAttachment(
    name: String, account: String, conversation: String, operation: String, data: String?,
    resolve: (String?) -> Unit, reject: (String) -> Unit,
)
