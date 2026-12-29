package com.dino.message.preview

import com.dino.message.chatfeature.data.IosAttachmentStageStorage
import com.dino.message.corefeature.data.db.buildMessageDatabase
import com.dino.message.corefeature.data.upload.MediaSubmissionCommand
import com.dino.message.corefeature.data.upload.PendingFeatureMedia
import com.dino.message.corefeature.domain.upload.MediaFileHandle
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import com.dino.message.crashfeature.data.remote.dto.CrashLogUploadRequest
import com.dino.message.corefeature.presentation.navigation.AppRoute
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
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
        assertEquals(
            IosNotificationDestination("alice", AppRoute.ActivityNotification),
            IosNotificationDestination.parse("alice", "announcement", null, 0),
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
    fun multipleAttachmentJobsRecoverTheirOwnBytesAndSocketIdsAfterRestart() = runTest {
        val directory = "${NSTemporaryDirectory()}/feature-media-${NSUUID().UUIDString}"
        val first = "12345678-1234-1234-1234-123456789001"
        val second = "12345678-1234-1234-1234-123456789002"
        val slot = PendingFeatureMedia.Slot.PrivateAttachment
        val command = MediaSubmissionCommand.PrivateAttachment(
            "bob", """{"client_message_id":"$first"}""",
        )
        val bytes = byteArrayOf(1, 2, 3)
        val media = CreatePostMedia(ReadableMediaFile(
            MediaFileHandle("fixture", "fixture.png", "image/png", bytes.size.toLong()),
            { Buffer().apply { write(bytes) } },
        ))
        try {
            val storage = PendingFeatureMedia(IosAttachmentStageStorage(directory), "alice")
            storage.save(slot, first, command, listOf(media))
            storage.save(slot, second, command.copy(preparedMessage = """{"client_message_id":"$second"}"""), listOf(media))

            val reopened = PendingFeatureMedia(IosAttachmentStageStorage(directory), "alice")
            assertEquals(listOf(first, second), reopened.listIds(slot))
            val entry = checkNotNull(reopened.read(slot, first))
            assertEquals(command, entry.submission.command)
            assertTrue(bytes.contentEquals(reopened.files(entry).single().file.openInput.open().use { it.readByteArray() }))
            assertTrue(PendingFeatureMedia(IosAttachmentStageStorage(directory), "bob").listIds(slot).isEmpty())
            reopened.remove(slot, first)
            assertEquals(listOf(second), reopened.listIds(slot))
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
