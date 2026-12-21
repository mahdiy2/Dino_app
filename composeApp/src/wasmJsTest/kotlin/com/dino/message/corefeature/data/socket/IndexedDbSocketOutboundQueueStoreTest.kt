package com.dino.message.corefeature.data.socket

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IndexedDbSocketOutboundQueueStoreTest {
    @Test
    fun competingPreparationAndLateRetryCannotReviveHeldDraft() = runTest {
        val name = "dino-preparation-test-${Random.nextLong()}"
        val first = IndexedDbSocketOutboundQueueStore(name)
        val second = IndexedDbSocketOutboundQueueStore(name)
        val row = SocketOutboundQueueRecord("1", "send_message", "alice", "json_object", "original", "key", 0, 1, 1)
        assertTrue(first.insert(row))
        assertEquals("original", second.loadDraft("alice", "1"))
        assertFalse(second.saveDraft("other", "1", "original", "changed"))
        assertTrue(first.saveDraft("alice", "1", "original", "prepared"))
        assertFalse(second.saveDraft("alice", "1", "original", "stale"))
        second.reject("alice", "1", "recipient_changed")
        first.updateRetryState("1", 3, 10)
        assertFalse(first.saveDraft("alice", "1", "prepared", "late"))
        assertEquals(null, first.loadDraft("alice", "1"))
        assertEquals("prepared", first.loadHeld("alice", "1"))
        assertEquals(null, first.loadHeld("other", "1"))
        assertEquals(row.copy(payloadBody = "prepared", nextAttemptAtMs = Long.MAX_VALUE), second.getAll().single())
    }

    @Test
    fun onlyOwnerCanResumeOrDiscardAndObserveHeldOperations() = runTest {
        val store = IndexedDbSocketOutboundQueueStore("dino-resolution-test-${Random.nextLong()}")
        val payload = """{"to":"bob","client_message_id":"client"}"""
        val row = SocketOutboundQueueRecord("1", "send_message", "alice", "json_object", payload, "key", 0, 1, 1)
        assertTrue(store.insert(row))
        store.reject("alice", "1", "recipient_changed")
        assertTrue(store.activeIds("alice").first().isEmpty())
        assertTrue(store.observe("other", "private:bob").first().isEmpty())
        assertTrue(store.observe("alice", "private:other").first().isEmpty())
        val held = store.observe("alice", "private:bob").first().single()
        assertEquals("recipient_changed", held.failure)
        assertFalse(store.resolve("other", "1", false))
        assertTrue(store.resolve("alice", "1", false))
        assertFalse(store.resolve("alice", "1", false))
        assertEquals(listOf("1"), store.activeIds("alice").first())
        assertEquals(payload, store.loadDraft("alice", "1"))
        assertFalse(store.resolve("other", "1", true))
        assertTrue(store.resolve("alice", "1", true))
        assertTrue(store.getAll().isEmpty())
    }

    @Test
    fun persistsRecordsAndRetryStateAcrossInstances() = runTest {
        val name = "dino-realtime-test-${Random.nextLong()}"
        val first = IndexedDbSocketOutboundQueueStore(name)
        val row = SocketOutboundQueueRecord("1", "send_message", "alice", "string", "body", "key", 0, 1, 1)
        assertTrue(first.insert(row))
        val reopened = IndexedDbSocketOutboundQueueStore(name)
        assertFalse(reopened.insert(row.copy(queueId = "2")))
        reopened.updateRetryState("1", 2, 9000)
        assertEquals(listOf(row.copy(attempts = 2, nextAttemptAtMs = 9000)), first.getAll())
        first.clearAll()
        assertTrue(reopened.getAll().isEmpty())
    }
}
