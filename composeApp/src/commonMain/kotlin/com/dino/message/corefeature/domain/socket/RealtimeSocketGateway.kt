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
        FAILED;

        val accepted: Boolean get() = this == EMITTED || this == QUEUED || this == ALREADY_QUEUED
    }

    val inboxProjection: com.dino.message.corefeature.data.socket.InboxProjection? get() = null

    fun submissions(account: String, conversation: String):
        kotlinx.coroutines.flow.Flow<List<com.dino.message.corefeature.data.socket.PendingSubmission>> =
        kotlinx.coroutines.flow.flowOf(emptyList())
    suspend fun reviewHeld(account: String, peer: String, item: com.dino.message.corefeature.data.socket.PendingSubmission): String? = null
    suspend fun resolveSubmission(account: String, id: String, cancel: Boolean) = Unit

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

/** A retired screen must not send receipts or mutations via a replacement login. */
internal class ConversationGateway(
    private val gateway: RealtimeSocketGateway,
    private val current: () -> Boolean,
) : RealtimeSocketGateway by gateway {
    override suspend fun reviewHeld(account: String, peer: String, item: com.dino.message.corefeature.data.socket.PendingSubmission): String? =
        if (current()) gateway.reviewHeld(account, peer, item)?.takeIf { current() } else null

    override fun connect(forceReconnect: Boolean) = current() && gateway.connect(forceReconnect)
    override fun isConnected() = current() && gateway.isConnected()
    override suspend fun awaitConnected(timeoutMs: Long) = current() && gateway.awaitConnected(timeoutMs) && current()
    override fun emit(event: String, payload: Any?) = current() && gateway.emit(event, payload)
    override fun emitNonRetryable(event: String, payload: Any?, reason: String) =
        current() && gateway.emitNonRetryable(event, payload, reason)

    override suspend fun queueWithRetry(event: String, payload: Any?, dedupeKey: String?) =
        if (current()) gateway.queueWithRetry(event, payload, dedupeKey)
        else RealtimeSocketGateway.EmitWithRetryResult.FAILED

    override fun registerListener(owner: String, event: String, listener: (Array<out Any>) -> Unit) {
        if (current()) gateway.registerListener(owner, event) { args -> if (current()) listener(args) }
    }
}
