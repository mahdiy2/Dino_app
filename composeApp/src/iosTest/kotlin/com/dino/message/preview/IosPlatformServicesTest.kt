package com.dino.message.preview

import com.dino.message.chatfeature.data.IosAttachmentStageStorage
import com.dino.message.corefeature.data.db.buildMessageDatabase
import com.dino.message.crashfeature.data.remote.dto.CrashLogUploadRequest
import com.dino.message.corefeature.presentation.navigation.AppRoute
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.test.runTest
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IosPlatformServicesTest {
    @Test
    fun notificationDestinationsAcceptOnlySupportedRoutes() {
        assertEquals(
            IosNotificationDestination("alice", AppRoute.Chat("bob")),
            IosNotificationDestination.parse("alice", "private", "bob", 0),
        )
        assertEquals(
            IosNotificationDestination("alice", AppRoute.GroupChat(3)),
            IosNotificationDestination.parse("alice", "group", null, 3),
        )
        assertEquals(
            IosNotificationDestination("alice", AppRoute.ActivityNotification),
            IosNotificationDestination.parse("alice", "activity", null, 0),
        )
        assertNull(IosNotificationDestination.parse("alice", "private", "https://example.invalid", 0))
        assertNull(IosNotificationDestination.parse("alice", "group", null, -1))
        assertNull(IosNotificationDestination.parse("", "activity", null, 0))
    }

    @OptIn(ExperimentalForeignApi::class)
    @Test
    fun stagedMediaSurvivesReopeningAndStaysWithinItsAccount() = runTest {
        val directory = "${NSTemporaryDirectory()}/media-stage-${NSUUID().UUIDString}"
        val value = """{"id":"draft-1","data":"encrypted"}"""
        try {
            IosAttachmentStageStorage(directory).write("alice", "private:bob", value)
            val reopened = IosAttachmentStageStorage(directory)
            assertEquals(value, reopened.read("alice", "private:bob"))
            assertNull(reopened.read("bob", "private:bob"))
            assertNull(reopened.read("alice", "private:carol"))
            reopened.remove("alice", "private:bob", "other")
            assertEquals(value, reopened.read("alice", "private:bob"))
            reopened.remove("alice", "private:bob", "draft-1")
            assertNull(reopened.read("alice", "private:bob"))
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(directory, null)
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    @Test
    fun crashReportSurvivesReopeningAndRetainsItsIdUntilAccepted() = runTest {
        val path = "${NSTemporaryDirectory()}/crash-queue-${NSUUID().UUIDString}.db"
        val attempts = mutableListOf<CrashLogUploadRequest>()
        try {
            val original = buildMessageDatabase(path)
            try {
                val queue = IosCrashQueue(original.crashLogDao()) {
                    attempts.add(it)
                    false
                }
                queue.record("fixture-crash", 1_700_000_000.0, "1.0", "iOS", 6)
                assertFalse(queue.retry())
                assertEquals(1, original.crashLogDao().getOldestPending(10).single().sendAttempts)
            } finally {
                original.close()
            }

            val reopened = buildMessageDatabase(path)
            try {
                val queue = IosCrashQueue(reopened.crashLogDao()) {
                    attempts.add(it)
                    true
                }
                assertTrue(queue.retry())
                assertTrue(reopened.crashLogDao().getOldestPending(10).isEmpty())
            } finally {
                reopened.close()
            }
            assertEquals(2, attempts.size)
            assertEquals(attempts.first(), attempts.last())
            assertEquals("fixture-crash", attempts.first().eventId)
            assertNull(attempts.first().username)
        } finally {
            for (suffix in listOf("", "-wal", "-shm", "-journal")) {
                NSFileManager.defaultManager.removeItemAtPath(path + suffix, null)
            }
        }
    }

}
