package com.dino.message.chatfeature.data

import java.nio.file.Files
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@OptIn(ExperimentalPathApi::class)
class DesktopAttachmentStageStorageTest {
    @Test
    fun pendingAttachmentSurvivesReopenAndOnlyItsOwnIdCanRemoveIt() = runTest {
        val directory = Files.createTempDirectory("secmessage-attachment-test")
        try {
            val payload = """{"id":"upload-1","data":"ciphertext"}"""
            DesktopAttachmentStageStorage(directory).write("alice", "private:bob", payload)

            val reopened = DesktopAttachmentStageStorage(directory)
            assertEquals(payload, reopened.read("alice", "private:bob"))
            assertNull(reopened.read("eve", "private:bob"))
            assertNull(reopened.read("alice", "group:1"))
            assertFailsWith<IllegalStateException> {
                reopened.write("alice", "private:bob", """{"id":"upload-2"}""")
            }
            reopened.remove("alice", "private:bob", "upload-2")
            assertEquals(payload, reopened.read("alice", "private:bob"))
            reopened.remove("alice", "private:bob", "upload-1")
            assertNull(reopened.read("alice", "private:bob"))
        } finally {
            directory.deleteRecursively()
        }
    }
}
