package com.dino.message.corefeature.data.socket

import com.dino.message.corefeature.domain.socket.RealtimeSocketGateway
import com.dino.message.corefeature.domain.socket.RealtimeSocketGateway.EmitWithRetryResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal class SharedSocketGatewayAdapter(
    private val gateway: SharedRealtimeGateway,
    private val scope: CoroutineScope,
) : RealtimeSocketGateway {
    override val inboxProjection get() = gateway.inboxProjection

    override fun submissions(account: String, conversation: String) = gateway.submissions(account, conversation)
    override suspend fun reviewHeld(account: String, peer: String, item: com.dino.message.corefeature.data.socket.PendingSubmission): String? =
        gateway.reviewHeld(account, peer, item)

    override suspend fun resolveSubmission(account: String, id: String, cancel: Boolean) =
        gateway.resolveSubmission(account, id, cancel)

    override val queuedOutboundCount = gateway.queuedOutboundCount

    override fun connect(forceReconnect: Boolean): Boolean {
        scope.launch { gateway.connect(forceReconnect) }
        return true
    }

    override suspend fun awaitConnected(timeoutMs: Long): Boolean = withTimeoutOrNull(timeoutMs) {
        gateway.connectionState.first { it == SharedRealtimeGateway.State.CONNECTED }
        true
    } ?: false

    override fun disconnect(clearListeners: Boolean) {
        scope.launch { gateway.disconnect(clearListeners) }
    }

    override fun isConnected() = gateway.connectionState.value == SharedRealtimeGateway.State.CONNECTED

    override fun registerListener(owner: String, event: String, listener: (Array<out Any>) -> Unit) {
        scope.launch {
            gateway.registerListener(owner, event) { arguments ->
                listener(arguments.filterNotNull().toTypedArray())
            }
        }
    }

    override fun unregisterOwner(owner: String) {
        scope.launch { gateway.unregisterOwner(owner) }
    }

    override fun emit(event: String, payload: Any?): Boolean {
        if (SocketRetryPolicy.requiresRetry(event)) return false
        if (!isConnected() && event !in MessageInbox.receiptEvents) return false
        scope.launch {
            gateway.sendWithoutRetry(event, payload)
        }
        return true
    }

    override fun emitNonRetryable(event: String, payload: Any?, reason: String): Boolean {
        if (SocketRetryPolicy.requiresRetry(event) || !isConnected()) return false
        scope.launch { gateway.sendWithoutRetry(event, payload) }
        return true
    }

    override suspend fun queueWithRetry(
        event: String, payload: Any?, dedupeKey: String?,
    ): EmitWithRetryResult = when (gateway.send(event, payload, dedupeKey)) {
        SharedRealtimeGateway.SendResult.SENT -> EmitWithRetryResult.EMITTED
        SharedRealtimeGateway.SendResult.QUEUED -> EmitWithRetryResult.QUEUED
        SharedRealtimeGateway.SendResult.ALREADY_QUEUED -> EmitWithRetryResult.ALREADY_QUEUED
        SharedRealtimeGateway.SendResult.QUEUE_FULL -> EmitWithRetryResult.QUEUE_FULL
        SharedRealtimeGateway.SendResult.DISCONNECTED,
        SharedRealtimeGateway.SendResult.STORAGE_FAILED -> EmitWithRetryResult.FAILED
    }
}
