package com.dino.message.corefeature.data.socket

import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

class SocketOutboundRetryQueueTest {
    @Test fun rollbackRetriesBoundAttemptsAndTemporaryProbesOnly() {
        val queue = SocketOutboundRetryQueue(1, 1000, 15000, 10, { 0L }, queueIdProvider())
        val wire = kotlinx.serialization.json.JsonObject(mapOf("recipient_binding" to kotlinx.serialization.json.JsonPrimitive("a".repeat(64))))
        queue.notePrivateAttempt("id", wire)
        assertTrue(queue.retryBoundRejection("id", "recipient_unverified"))
        assertTrue(!queue.retryBoundRejection("id", "recipient_changed"))
        assertTrue(!queue.retryBoundRejection("other", "recipient_unverified"))
        queue.notePrivateAttempt("id", SocketRetryPolicy.privateWire("send_message", wire))
        assertTrue(!queue.retryBoundRejection("id", "recipient_unverified"))
        val probe = SocketRetryPolicy.privateWire("send_message", wire)
        queue.notePrivateAttempt("id", probe, temporaryProbe = true)
        assertTrue(queue.retryBoundRejection("id", "recipient_unverified"))
        assertTrue(!queue.retryBoundRejection("id", "recipient_changed"))
        queue.notePrivateAttempt("id", probe)
        assertTrue(!queue.retryBoundRejection("id", "recipient_unverified"))
    }


    @Test
    fun externalAdmissionPreservesClaimAndCompletionRetiresIt() {
        val queue = SocketOutboundRetryQueue(1, 1000, 15000, 10, { 0L }, queueIdProvider())
        queue.enqueue("send_message", null, "one", "private:bob")
        val claim = assertNotNull(queue.claimReady())
        val next = claim.copy(queueId = "late", dedupeKey = "two")
        queue.reconcile(listOf(claim.copy(), next))
        assertTrue(queue.claimed(claim))
        assertNull(queue.claimReady())
        queue.reconcile(listOf(next))
        assertTrue(!queue.claimed(claim))
        assertEquals(next, queue.claimReady())
    }

    @Test
    fun preparingBeforeCommitDoesNotExposeOrReserveAnUnstoredMessage() {
        val queue = SocketOutboundRetryQueue(1, 1000, 15000, 1, { 0L }, queueIdProvider())
        val failed = queue.prepare("send_message", null, "op")
        assertTrue(failed is SocketOutboundRetryQueue.EnqueueResult.Queued)
        assertNull(queue.peekReady())
        assertEquals(0, queue.size)
        val retry = queue.prepare("send_message", null, "op")
        assertTrue(retry is SocketOutboundRetryQueue.EnqueueResult.Queued)
        queue.restoreItem(retry.item)
        assertEquals(retry.item, queue.peekReady())
        assertEquals(SocketOutboundRetryQueue.EnqueueResult.AlreadyQueued, queue.prepare("send_message", null, "op"))
        assertEquals(SocketOutboundRetryQueue.EnqueueResult.QueueFull, queue.prepare("send_message", null, "next"))
    }

    @Test
    fun onlyFourIndependentHeadsCanPrepareAndRestoresInvalidateClaims() {
        val queue = SocketOutboundRetryQueue(1, 1000, 15000, 10, { 0L }, queueIdProvider())
        for (i in listOf(1, 1, 2, 3, 4, 5)) queue.enqueue("send_message", null, null, "group:$i")
        val claims = List(4) { assertNotNull(queue.claimReady()) }
        assertEquals(listOf("group:1", "group:2", "group:3", "group:4"), claims.map { it.conversation })
        assertNull(queue.claimReady())
        assertNull(queue.millisUntilNextReady())
        queue.defer(claims.first().queueId, 1000)
        queue.release(claims.first())
        assertEquals("group:5", queue.claimReady()?.conversation)
        queue.replaceAll(claims.map { it.copy() })
        assertTrue(claims.none(queue::claimed))
        assertEquals("group:1", queue.claimReady()?.conversation)
    }

    @Test
    fun retriesBlockOnlyTheSameConversation() {
        val queue = SocketOutboundRetryQueue(1, 1000, 15000, 10, { 0L }, queueIdProvider())
        val first = queue.enqueue("send_message", null, "one", "private:bob") as SocketOutboundRetryQueue.EnqueueResult.Queued
        queue.enqueue("send_message", null, "two", "private:bob")
        queue.enqueue("send_message", null, "three", "private:eve")
        queue.markFailure(first.item.queueId)
        val eve = assertNotNull(queue.peekReady())
        assertEquals("three", eve.dedupeKey)
        queue.markSuccess(eve.queueId)
        assertNull(queue.peekReady())
        assertEquals("one", queue.peekReady(1000)?.dedupeKey)
        queue.markSuccess(first.item.queueId)
        assertEquals("two", queue.peekReady()?.dedupeKey)
    }

    @Test
    fun submissionsSurviveExtendedOutages() {
        val queue = SocketOutboundRetryQueue(1, 1000, 15000, 10, { 0L }, queueIdProvider())
        val item = (queue.enqueue("send_message", "body", "op") as SocketOutboundRetryQueue.EnqueueResult.Queued).item
        repeat(1000) {
            val retry = queue.markFailure(item.queueId) as SocketOutboundRetryQueue.FailureResult.RetryScheduled
            assertTrue(retry.delayMs in 1..15000)
            assertEquals("op", retry.item.dedupeKey)
        }
        assertEquals(1, queue.size)
    }

    @Test
    fun enqueueWithSameDedupeKey_onlyQueuesOnce() {
        val queue = SocketOutboundRetryQueue(
            maxRetries = 3,
            initialBackoffMs = 1_000,
            maxBackoffMs = 8_000,
            maxQueueSize = 10,
            timeProvider = { 100L },
            queueIdProvider = queueIdProvider(),
        )

        val first = queue.enqueue("send_group_message", payload = "a", dedupeKey = "msg-1")
        val second = queue.enqueue("send_group_message", payload = "a", dedupeKey = "msg-1")

        assertTrue(first is SocketOutboundRetryQueue.EnqueueResult.Queued)
        assertEquals(SocketOutboundRetryQueue.EnqueueResult.AlreadyQueued, second)
        assertEquals(1, queue.size)
    }

    @Test
    fun markFailure_appliesBackoffAndDropsAfterMaxRetries() {
        var now = 0L
        val queue = SocketOutboundRetryQueue(
            maxRetries = 2,
            initialBackoffMs = 1_000,
            maxBackoffMs = 10_000,
            maxQueueSize = 10,
            timeProvider = { now },
            queueIdProvider = queueIdProvider(),
        )

        val queued = queue.enqueue("ephemeral", payload = "hello", dedupeKey = "msg-2")
        val queuedItem = (queued as SocketOutboundRetryQueue.EnqueueResult.Queued).item

        assertNotNull(queue.peekReady(now))

        val firstFailure = queue.markFailure(queuedItem.queueId)
        assertTrue(firstFailure is SocketOutboundRetryQueue.FailureResult.RetryScheduled)
        val firstRetry = firstFailure as SocketOutboundRetryQueue.FailureResult.RetryScheduled
        assertEquals(1_000, firstRetry.delayMs)
        assertNull(queue.peekReady(now))

        now += 1_000
        assertNotNull(queue.peekReady(now))

        val secondFailure = queue.markFailure(queuedItem.queueId)
        assertTrue(secondFailure is SocketOutboundRetryQueue.FailureResult.RetryScheduled)
        val secondRetry = secondFailure as SocketOutboundRetryQueue.FailureResult.RetryScheduled
        assertEquals(2_000, secondRetry.delayMs)

        now += 2_000
        assertNotNull(queue.peekReady(now))

        val dropped = queue.markFailure(queuedItem.queueId)
        assertTrue(dropped is SocketOutboundRetryQueue.FailureResult.Dropped)
        assertEquals(0, queue.size)
    }

    @Test
    fun enqueue_whenQueueFull_returnsQueueFull() {
        val queue = SocketOutboundRetryQueue(
            maxRetries = 1,
            initialBackoffMs = 500,
            maxBackoffMs = 1_000,
            maxQueueSize = 1,
            timeProvider = { 0L },
            queueIdProvider = queueIdProvider(),
        )

        queue.enqueue("send_message", payload = "first", dedupeKey = "m1")
        val full = queue.enqueue("send_message", payload = "second", dedupeKey = "m2")

        assertEquals(SocketOutboundRetryQueue.EnqueueResult.QueueFull, full)
        assertEquals(1, queue.size)
    }

    @Test
    fun replaceAll_restoresDedupeAndOrdering() {
        val queue = SocketOutboundRetryQueue(
            maxRetries = 1,
            initialBackoffMs = 500,
            maxBackoffMs = 1_000,
            maxQueueSize = 10,
            timeProvider = { 0L },
            queueIdProvider = queueIdProvider(),
        )

        val restored = listOf(
            SocketOutboundRetryQueue.QueueItem(
                queueId = "restored-1",
                event = "send_message",
                payload = "a",
                dedupeKey = "msg-1",
                attempts = 0,
                nextAttemptAtMs = 500L,
            ),
            SocketOutboundRetryQueue.QueueItem(
                queueId = "restored-2",
                event = "send_message",
                payload = "b",
                dedupeKey = "msg-2",
                attempts = 1,
                nextAttemptAtMs = 100L,
            ),
        )

        queue.replaceAll(restored)

        val ready = queue.peekReady(nowMs = 100L)
        assertEquals("msg-2", ready?.dedupeKey)

        val duplicate = queue.enqueue(
            event = "send_message",
            payload = "duplicate",
            dedupeKey = "msg-1",
        )
        assertEquals(SocketOutboundRetryQueue.EnqueueResult.AlreadyQueued, duplicate)
    }

    private fun queueIdProvider(): () -> String {
        var nextId = 0
        return { "queue-${nextId++}" }
    }
}
