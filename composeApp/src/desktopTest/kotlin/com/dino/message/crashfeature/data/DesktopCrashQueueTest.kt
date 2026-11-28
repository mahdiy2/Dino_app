package com.dino.message.crashfeature.data

import com.dino.message.corefeature.data.db.buildMessageDatabase
import com.dino.message.crashfeature.data.remote.dto.CrashLogUploadRequest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class DesktopCrashQueueTest {
    @Test
    fun reopensFailedReportAndRetriesTheSameEventWithoutExceptionMessage() = runBlocking {
        val directory = Files.createTempDirectory("secmessage-crash-test")
        val databasePath = directory.resolve("messages.db")
        val lock = directory.resolve("retry.lock")
        val attempts = mutableListOf<CrashLogUploadRequest>()
        try {
            val database = buildMessageDatabase(databasePath.toString())
            try {
                val dao = database.crashLogDao()
                val queue = DesktopCrashQueue(dao, upload = {
                    attempts.add(it)
                    false
                }, lockFile = lock)
                queue.record(Thread.currentThread(), IllegalStateException("private fixture text"))
                queue.retryBatch()
                assertEquals(1, dao.getOldestPending(1).single().sendAttempts)
            } finally {
                database.close()
            }
            val reopened = buildMessageDatabase(databasePath.toString())
            try {
                val dao = reopened.crashLogDao()
                DesktopCrashQueue(dao, upload = {
                    attempts.add(it)
                    true
                }, lockFile = lock).retryBatch()
                assertTrue(dao.getOldestPending(1).isEmpty())
            } finally {
                reopened.close()
            }
            assertEquals(2, attempts.size)
            assertEquals(attempts.first(), attempts.last())
            assertFalse(attempts.first().toString().contains("private fixture text"))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}
