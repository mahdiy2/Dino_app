package com.dino.message.chatfeature.data.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageNotificationDeduperTest {
    @Test
    fun concurrentSocketAndPushOnlyDisplayOnce() {
        val deduper = MessageNotificationDeduper(60_000, 100)
        val barrier = java.util.concurrent.CyclicBarrier(2)
        val results = java.util.concurrent.atomic.AtomicInteger()
        List(2) { kotlin.concurrent.thread {
            barrier.await()
            if (deduper.shouldNotify("private:alice", "m1")) results.incrementAndGet()
        } }.forEach { it.join() }
        org.junit.Assert.assertEquals(1, results.get())
        assertTrue(deduper.shouldNotify("private:bob", "m1"))
    }

    @Test
    fun pageSharesLiveDedupeAndPersistsOncePerPartition() {
        var saves = 0
        var persisted = emptyMap<String, Long>()
        fun reopen() = MessageNotificationDeduper(60_000, 100, { 1000 }, { persisted }, {
            saves++
            persisted = it
        })
        val deduper = reopen()
        val channel = "group:acct:original:alice:12"
        org.junit.Assert.assertEquals(listOf(0, 1), deduper.freshIndices(channel, listOf("a", "b", "a")))
        assertFalse(reopen().shouldNotify(channel, "b"))
        org.junit.Assert.assertEquals(1, saves)
        assertTrue(deduper.shouldNotify("group:acct:replacement:alice:12", "a"))
        assertTrue(deduper.shouldNotify("group:acct:original:alice:13", "a"))
    }

    @Test
    fun shouldNotify_blocksDuplicateMessageIdWithinTtl() {
        var now = 1_000L
        val deduper = MessageNotificationDeduper(
            ttlMs = 60_000L,
            maxEntries = 100,
            clock = { now },
        )

        assertTrue(deduper.shouldNotify("private", "msg-1"))
        now += 5_000L
        assertFalse(deduper.shouldNotify("private", "msg-1"))
    }

    @Test
    fun shouldNotify_allowsSameMessageIdAcrossDifferentChannels() {
        val deduper = MessageNotificationDeduper(
            ttlMs = 60_000L,
            maxEntries = 100,
            clock = { 1_000L },
        )

        assertTrue(deduper.shouldNotify("private", "msg-1"))
        assertTrue(deduper.shouldNotify("group", "msg-1"))
    }

    @Test
    fun shouldNotify_allowsMessageIdAgainAfterTtlExpiry() {
        var now = 1_000L
        val deduper = MessageNotificationDeduper(
            ttlMs = 30_000L,
            maxEntries = 100,
            clock = { now },
        )

        assertTrue(deduper.shouldNotify("private", "msg-1"))
        now += 31_000L
        assertTrue(deduper.shouldNotify("private", "msg-1"))
    }

    @Test
    fun shouldNotify_restoresStateFromSnapshotAcrossInstances() {
        var now = 1_000L
        var persisted = emptyMap<String, Long>()
        val saveSnapshot: (Map<String, Long>) -> Unit = { snapshot ->
            persisted = snapshot.toMap()
        }

        val firstInstance = MessageNotificationDeduper(
            ttlMs = 60_000L,
            maxEntries = 100,
            clock = { now },
            snapshotLoader = { persisted },
            snapshotSaver = saveSnapshot,
        )
        assertTrue(firstInstance.shouldNotify("private", "msg-1"))

        now += 5_000L
        val secondInstance = MessageNotificationDeduper(
            ttlMs = 60_000L,
            maxEntries = 100,
            clock = { now },
            snapshotLoader = { persisted },
            snapshotSaver = saveSnapshot,
        )
        assertFalse(secondInstance.shouldNotify("private", "msg-1"))
    }
}
