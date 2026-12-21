package com.dino.message.corefeature.data.socket

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Queue records are scoped to the supplied application database and browser origin. */
class IndexedDbSocketOutboundQueueStore(
    private val databaseName: String = "dino-realtime",
) : SocketOutboundQueueStore, PreparedTextStore {
    private fun changes() = callbackFlow {
        val closeObserver = observeQueue(databaseName) { trySend(Unit) }
        trySend(Unit)
        awaitClose { closeObserver() }
    }.conflate()

    override fun activeIds(account: String) = changes().map {
        Json.decodeFromString<List<String>>(execute("active", account))
    }.distinctUntilChanged()

    override fun observe(account: String, conversation: String) = changes().map {
        val rows = Json.decodeFromString<List<List<String>>>(execute("pending", account))
        rows.mapNotNull { (id, event, payload, failure, created) ->
            val body = runCatching { Json.parseToJsonElement(payload) as? JsonObject }.getOrNull()
                ?: return@mapNotNull null
            if (SocketRetryPolicy.conversation(event, body) != conversation) return@mapNotNull null
            val client = if (SocketRetryPolicy.isSubmission(event))
                (body["client_message_id"] as? JsonPrimitive)?.content
            else SocketRetryPolicy.autoDedupeKey(event, body)
            PendingSubmission(id, client ?: return@mapNotNull null, failure.ifEmpty { null }, created.toLong())
        }.sortedBy { it.created }
    }.distinctUntilChanged().retryWhen { cause, attempt ->
        if (cause !is Exception || cause is kotlinx.coroutines.CancellationException) return@retryWhen false
        kotlinx.coroutines.delay(1_000L shl attempt.coerceAtMost(5).toInt())
        true
    }

    override suspend fun resolve(account: String, queueId: String, cancel: Boolean): Boolean =
        execute(if (cancel) "discard" else "resume", Json.encodeToString(listOf(account, queueId))) == "true"

    override suspend fun loadHeld(owner: String, id: String): String? =
        execute("held", Json.encodeToString(listOf(owner, id))).ifEmpty { null }

    override suspend fun loadDraft(owner: String, id: String): String? =
        execute("draft", Json.encodeToString(listOf(owner, id))).ifEmpty { null }

    override suspend fun saveDraft(owner: String, id: String, expected: String, payload: String): Boolean =
        execute("prepare", Json.encodeToString(listOf(owner, id, expected, payload))) == "true"

    override suspend fun reject(account: String, queueId: String, failure: String) {
        execute("hold", Json.encodeToString(listOf(account, queueId, failure)))
    }

    override suspend fun getAll(): List<SocketOutboundQueueRecord> =
        Json.decodeFromString<List<SocketOutboundQueueRecord>>(execute("read"))
            .map { if (it.nextAttemptAtMs >= 9_007_199_254_740_991L) it.copy(nextAttemptAtMs = Long.MAX_VALUE) else it }
            .sortedWith(compareBy({ it.nextAttemptAtMs }, { it.createdAtMs }))

    override suspend fun insert(item: SocketOutboundQueueRecord): Boolean =
        execute("insert", Json.encodeToString(item)) == "true"

    override suspend fun deleteByQueueId(queueId: String) {
        execute("delete", queueId)
    }

    override suspend fun updateRetryState(queueId: String, attempts: Int, nextAttemptAtMs: Long) {
        execute("update", queueId, attempts, nextAttemptAtMs.toDouble())
    }

    override suspend fun clearAll() {
        execute("clear")
    }

    private suspend fun execute(
        operation: String, argument: String = "", attempts: Int = 0, nextAttempt: Double = 0.0,
    ): String = suspendCancellableCoroutine { continuation ->
        transact(databaseName, operation, argument, attempts, nextAttempt,
            { continuation.resume(it) }, { continuation.resumeWithException(IllegalStateException(it)) })
    }
}

@JsFun("""
(name, changed) => {
    const channel = typeof BroadcastChannel === 'function' ? new BroadcastChannel('queue:' + name) : null;
    if (channel) channel.onmessage = changed;
    window.addEventListener('focus', changed);
    return () => {
        if (channel) channel.close();
        window.removeEventListener('focus', changed);
    };
}
""")
private external fun observeQueue(name: String, changed: () -> Unit): () -> Unit

@JsFun("""
(name, operation, argument, attempts, nextAttempt, resolve, reject) => {
    const fail = error => reject(String(error));
    const open = indexedDB.open(name, 1);
    open.onupgradeneeded = () => {
        const queue = open.result.createObjectStore('queue', { keyPath: 'queueId' });
        queue.createIndex('dedupe', 'dedupeKey', { unique: true });
    };
    open.onerror = () => fail(open.error);
    open.onsuccess = () => {
        const db = open.result;
        let result = '';
        const tx = db.transaction('queue', ['read', 'active', 'pending', 'draft', 'held'].includes(operation) ? 'readonly' : 'readwrite');
        const queue = tx.objectStore('queue');
        tx.oncomplete = () => {
            db.close();
            resolve(result);
            if (['insert', 'delete', 'hold', 'clear', 'discard', 'resume'].includes(operation) &&
                typeof BroadcastChannel === 'function') {
                const channel = new BroadcastChannel('queue:' + name);
                channel.postMessage(null);
                channel.close();
            }
        };
        tx.onabort = () => { db.close(); fail(tx.error); };
        if (operation === 'active' || operation === 'pending') {
            const request = queue.getAll();
            request.onsuccess = () => {
                const rows = request.result.filter(row => row.ownerUsername === argument);
                const held = row => row.heldReason || row.nextAttemptAtMs >= Number.MAX_SAFE_INTEGER;
                result = JSON.stringify(operation === 'active'
                    ? rows.filter(row => !held(row)).map(row => row.queueId)
                    : rows.filter(row => row.payloadType === 'json_object' && row.payloadBody)
                        .map(row => [row.queueId, row.event, row.payloadBody,
                            row.heldReason || (held(row) ? 'rejected' : ''), String(row.createdAtMs)]));
            };
        } else if (operation === 'read') {
            const request = queue.getAll();
            request.onsuccess = () => {
                // Older holds used Long.MAX_VALUE, which rounds out of range in JavaScript.
                result = JSON.stringify(request.result.map(row => {
                    const { heldReason, ...record } = row;
                    if (heldReason || !Number.isSafeInteger(record.nextAttemptAtMs))
                        record.nextAttemptAtMs = Number.MAX_SAFE_INTEGER;
                    return record;
                }));
            };
        } else if (operation === 'insert') {
            const request = queue.add(JSON.parse(argument));
            request.onsuccess = () => { result = 'true'; };
            request.onerror = event => {
                if (request.error.name === 'ConstraintError') {
                    event.preventDefault();
                    result = 'false';
                }
            };
        } else if (operation === 'delete') {
            queue.delete(argument);
        } else if (['draft', 'held', 'prepare', 'hold', 'discard', 'resume'].includes(operation)) {
            const [owner, id, expected, payload] = JSON.parse(argument);
            const request = queue.get(id);
            request.onsuccess = () => {
                const row = request.result;
                if (!row || row.ownerUsername !== owner) return;
                if (operation === 'held') {
                    if (row.event === 'send_message' && row.payloadType === 'json_object' &&
                        ['recipient_changed', 'recipient_unverified'].includes(row.heldReason))
                        result = row.payloadBody || '';
                    return;
                }
                if (operation === 'discard') {
                    queue.delete(id);
                    result = 'true';
                    return;
                }
                if (row.heldReason || row.nextAttemptAtMs >= Number.MAX_SAFE_INTEGER) {
                    if (operation === 'resume') {
                        delete row.heldReason;
                        queue.put({ ...row, attempts: 0, nextAttemptAtMs: 0 });
                        result = 'true';
                    }
                    return;
                }
                if (operation === 'hold') {
                    queue.put({ ...row, heldReason: expected, nextAttemptAtMs: Number.MAX_SAFE_INTEGER });
                } else if (row.event === 'send_message' && row.payloadType === 'json_object') {
                    if (operation === 'draft') result = row.payloadBody || '';
                    else if (row.payloadBody === expected) {
                        queue.put({ ...row, payloadBody: payload });
                        result = 'true';
                    }
                }
            };
        } else if (operation === 'update') {
            const request = queue.get(argument);
            request.onsuccess = () => {
                const row = request.result;
                if (row && !row.heldReason && row.nextAttemptAtMs < Number.MAX_SAFE_INTEGER) queue.put({ ...row, attempts, nextAttemptAtMs: nextAttempt });
            };
        } else if (operation === 'clear') {
            queue.clear();
        }
    };
}
""")
private external fun transact(
    name: String, operation: String, argument: String, attempts: Int, nextAttempt: Double,
    resolve: (String) -> Unit, reject: (String) -> Unit,
)
