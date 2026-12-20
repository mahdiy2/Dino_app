package com.dino.message.corefeature.data.socket

import kotlinx.serialization.Serializable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.collect

data class PendingSubmission(val queueId: String, val clientId: String, val failure: String?, val created: Long)


@Serializable
data class SocketOutboundQueueRecord(
    val queueId: String,
    val event: String,
    val ownerUsername: String,
    val payloadType: String,
    val payloadBody: String?,
    val dedupeKey: String?,
    val attempts: Int,
    val nextAttemptAtMs: Long,
    val createdAtMs: Long,
)

interface SocketOutboundQueueStore {
    fun activeIds(account: String): Flow<List<String>> = kotlinx.coroutines.flow.emptyFlow()
    fun observe(account: String, conversation: String): Flow<List<PendingSubmission>> = flowOf(emptyList())
    suspend fun accept(account: String, queueId: String, mid: String) = deleteByQueueId(queueId)
    suspend fun reject(account: String, queueId: String, failure: String) = updateRetryState(queueId, 0, Long.MAX_VALUE)
    suspend fun resolve(account: String, queueId: String, cancel: Boolean): Boolean = false
    suspend fun getAll(): List<SocketOutboundQueueRecord>
    suspend fun restore(account: String): List<SocketOutboundQueueRecord> =
        getAll().filter { it.ownerUsername == account }.sortedBy { it.createdAtMs }
    suspend fun insert(item: SocketOutboundQueueRecord): Boolean
    suspend fun deleteByQueueId(queueId: String)
    suspend fun updateRetryState(queueId: String, attempts: Int, nextAttemptAtMs: Long)
    suspend fun clearAll()
}

// Re-subscribe from the latest committed snapshot after transient reads fail.
suspend fun SocketOutboundQueueStore.watchActiveIds(account: String, apply: suspend (List<String>) -> Unit) {
    activeIds(account).onEach(apply).retryWhen { cause, attempt ->
        if (cause !is Exception || cause is kotlinx.coroutines.CancellationException) return@retryWhen false
        kotlinx.coroutines.delay(1_000L shl attempt.coerceAtMost(5).toInt())
        true
    }.collect()
}
