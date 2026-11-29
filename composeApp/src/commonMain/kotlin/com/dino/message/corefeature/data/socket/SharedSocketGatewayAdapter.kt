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
        if (!isConnected()) return false
        scope.launch {
            if (SocketRetryPolicy.requiresRetry(event)) gateway.send(event, payload)
            else gateway.sendWithoutRetry(event, payload)
        }
        return true
    }

    override fun emitNonRetryable(event: String, payload: Any?, reason: String): Boolean {
        if (!isConnected()) return false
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
