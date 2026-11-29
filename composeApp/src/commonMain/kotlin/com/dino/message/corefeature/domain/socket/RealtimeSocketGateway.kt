package com.dino.message.corefeature.domain.socket

import kotlinx.coroutines.flow.StateFlow

interface RealtimeSocketSubscriptions {
    fun connect(forceReconnect: Boolean = false): Boolean
    fun registerListener(
        owner: String,
        event: String,
        listener: (Array<out Any>) -> Unit,
    )
    fun unregisterOwner(owner: String)
}

interface RealtimeSocketGateway : RealtimeSocketSubscriptions {
    enum class EmitWithRetryResult {
        EMITTED,
        QUEUED,
        ALREADY_QUEUED,
        QUEUE_FULL,
        FAILED,
    }

    val queuedOutboundCount: StateFlow<Int>

    suspend fun awaitConnected(timeoutMs: Long = 7_000L): Boolean
    fun disconnect(clearListeners: Boolean = false)
    fun isConnected(): Boolean
    fun emit(event: String, payload: Any? = null): Boolean
    fun emitNonRetryable(event: String, payload: Any? = null, reason: String): Boolean
    suspend fun queueWithRetry(
        event: String,
        payload: Any? = null,
        dedupeKey: String? = null,
    ): EmitWithRetryResult
}
