package com.dino.message.corefeature.data.socket

import kotlinx.serialization.json.JsonObject
import kotlin.math.max
import kotlin.math.min

class SocketOutboundRetryQueue(
    private val maxRetries: Int,
    private val initialBackoffMs: Long,
    private val maxBackoffMs: Long,
    private val maxQueueSize: Int,
    private val timeProvider: () -> Long,
    private val queueIdProvider: () -> String,
) {

    init {
        require(maxRetries >= 0) { "maxRetries must be >= 0" }
        require(initialBackoffMs > 0) { "initialBackoffMs must be > 0" }
        require(maxBackoffMs >= initialBackoffMs) { "maxBackoffMs must be >= initialBackoffMs" }
        require(maxQueueSize > 0) { "maxQueueSize must be > 0" }
    }

    data class QueueItem(
        val queueId: String,
        val event: String,
        val payload: Any?,
        val dedupeKey: String?,
        val attempts: Int,
        val nextAttemptAtMs: Long,
        val conversation: String? = SocketRetryPolicy.conversation(event, payload as? JsonObject),
    )

    sealed class EnqueueResult {
        data class Queued(val item: QueueItem) : EnqueueResult()
        object AlreadyQueued : EnqueueResult()
        object QueueFull : EnqueueResult()
    }

    sealed class FailureResult {
        data class RetryScheduled(
            val item: QueueItem,
            val delayMs: Long,
        ) : FailureResult()

        data class Dropped(
            val item: QueueItem,
        ) : FailureResult()
    }

    private val items = mutableListOf<QueueItem>()
    private val dedupeKeys = mutableSetOf<String>()
    private val boundAttempts = mutableSetOf<String>()

    // Keep retryable probes local to this attempt. A negative ACK from a
    // gateway lacking identity evidence cannot retire a verified destination.
    fun notePrivateAttempt(id: String, wire: JsonObject?, temporaryProbe: Boolean = false) {
        if (wire != null && (("recipient_binding" in wire && "reconcile_only" !in wire) ||
                (temporaryProbe && "reconcile_only" in wire)))
            boundAttempts.add(id)
        else boundAttempts.remove(id)
    }

    fun retryBoundRejection(id: String, reason: String) =
        reason == "recipient_unverified" && id in boundAttempts


    // Claim only conversation heads. A slow key lookup must not stall unrelated sends.
    private val claims = mutableMapOf<String, QueueItem>()

    fun claimReady(): QueueItem? {
        if (claims.size >= 4) return null
        return peekReady()?.also { claims[it.queueId] = it }
    }

    fun containsItem(item: QueueItem) = items.any { it === item }
    fun claimed(item: QueueItem) = claims[item.queueId] === item && containsItem(item)

    fun release(item: QueueItem) {
        if (claims[item.queueId] === item) claims.remove(item.queueId)
    }

    val size: Int
        get() = items.size

    fun clear() {
        boundAttempts.clear()
        claims.clear()
        items.clear()
        dedupeKeys.clear()
    }

    fun matchesIds(ids: List<String>) = items.size == ids.size && items.indices.all { items[it].queueId == ids[it] }

    /** Preserve active claims, prepared payloads and in-memory ACK deadlines for unchanged rows. */
    fun reconcile(restoredItems: List<QueueItem>) {
        val existing = items.associateBy { it.queueId }
        val pending = claims.toMap()
        replaceAll(restoredItems.map { existing[it.queueId] ?: it })
        items.forEach { if (pending[it.queueId] === it) claims[it.queueId] = it }
    }

    fun replaceAll(restoredItems: List<QueueItem>) {
        boundAttempts.retainAll(restoredItems.mapTo(mutableSetOf()) { it.queueId })
        claims.clear()
        items.clear()
        dedupeKeys.clear()
        if (restoredItems.isEmpty()) {
            return
        }
        items.addAll(restoredItems)
        restoredItems.forEach { item ->
            item.dedupeKey?.let { dedupeKeys.add(it) }
        }
    }

    fun enqueue(
        event: String,
        payload: Any?,
        dedupeKey: String?,
        conversation: String? = SocketRetryPolicy.conversation(event, payload as? JsonObject),
    ): EnqueueResult {
        val result = prepare(event, payload, dedupeKey, conversation)
        if (result is EnqueueResult.Queued) restoreItem(result.item)
        return result
    }

    /** Serialize callers until publish. Uncommitted items must not be visible to a sender. */
    fun prepare(
        event: String,
        payload: Any?,
        dedupeKey: String?,
        conversation: String? = SocketRetryPolicy.conversation(event, payload as? JsonObject),
    ): EnqueueResult {
        val normalizedKey = dedupeKey?.trim()?.takeIf { it.isNotBlank() }
        if (normalizedKey != null && dedupeKeys.contains(normalizedKey)) {
            return EnqueueResult.AlreadyQueued
        }
        if (items.size >= maxQueueSize) {
            return EnqueueResult.QueueFull
        }

        val queued = QueueItem(
            queueId = queueIdProvider(),
            event = event,
            payload = payload,
            dedupeKey = normalizedKey,
            attempts = 0,
            nextAttemptAtMs = timeProvider(),
            conversation = conversation,
        )
        return EnqueueResult.Queued(queued)
    }

    fun restoreItem(item: QueueItem) {
        val index = items.indexOfFirst { it.queueId == item.queueId }
        if (index >= 0) items[index] = item else items.add(item)
        item.dedupeKey?.let { dedupeKeys.add(it) }
    }

    fun defer(queueId: String, delayMs: Long) {
        val item = items.firstOrNull { it.queueId == queueId } ?: return
        restoreItem(item.copy(nextAttemptAtMs = timeProvider() + delayMs))
    }

    fun peekReady(nowMs: Long = timeProvider()): QueueItem? {
        val head = nextEligible() ?: return null
        return if (head.nextAttemptAtMs <= nowMs) head else null
    }

    fun millisUntilNextReady(nowMs: Long = timeProvider()): Long? {
        val head = nextEligible() ?: return null
        return max(0L, head.nextAttemptAtMs - nowMs)
    }

    fun markSuccess(queueId: String): QueueItem? {
        boundAttempts.remove(queueId)
        val index = items.indexOfFirst { it.queueId == queueId }
        if (index < 0) return null
        return removeAt(index)
    }

    fun markFailure(queueId: String): FailureResult? {
        val index = items.indexOfFirst { it.queueId == queueId }
        if (index < 0) return null

        val current = removeAt(index)
        val nextAttempt = current.attempts.coerceIn(0, Int.MAX_VALUE - 1) + 1
        if (nextAttempt > maxRetries && !SocketRetryPolicy.requiresRetry(current.event)) {
            return FailureResult.Dropped(current.copy(attempts = nextAttempt))
        }

        val cap = computeBackoffDelay(nextAttempt)
        val delayMs = if (SocketRetryPolicy.requiresRetry(current.event))
            kotlin.random.Random.nextLong(cap / 2, cap) + 1 else cap
        val retryItem = current.copy(
            attempts = nextAttempt,
            nextAttemptAtMs = timeProvider() + delayMs,
        )
        items.add(index, retryItem)
        retryItem.dedupeKey?.let { dedupeKeys.add(it) }
        return FailureResult.RetryScheduled(retryItem, delayMs)
    }

    private fun removeAt(index: Int): QueueItem {
        val removed = items.removeAt(index)
        removed.dedupeKey?.let { dedupeKeys.remove(it) }
        return removed
    }

    // Keep insertion order even while an earlier message waits for keys, retry or ACK.
    // Other conversations and independent control events can still make progress.
    private fun nextEligible(): QueueItem? {
        val seen = mutableSetOf<String>()
        if (claims.size >= 4) return null
        return items.asSequence()
            .filter { it.conversation == null || seen.add(it.conversation) }
            .filter { it.queueId !in claims }
            .minByOrNull { it.nextAttemptAtMs }
    }

    private fun computeBackoffDelay(attempt: Int): Long {
        var delay = initialBackoffMs
        repeat(min(attempt - 1, 63)) {
            if (delay > maxBackoffMs / 2) return maxBackoffMs
            delay *= 2
        }
        return delay
    }
}
