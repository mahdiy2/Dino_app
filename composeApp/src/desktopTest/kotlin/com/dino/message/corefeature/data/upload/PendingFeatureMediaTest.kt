package com.dino.message.corefeature.data.upload

import com.dino.message.chatfeature.data.DesktopAttachmentStageStorage
import com.dino.message.corefeature.domain.upload.MediaFileHandle
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import java.nio.file.Files
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.readByteArray

@OptIn(ExperimentalPathApi::class)
class PendingFeatureMediaTest {
    @Test
    fun reopeningKeepsTheOriginalOperationAndFileWithoutCrossingAccountsOrSlots() = runTest {
        val directory = Files.createTempDirectory("pending-feature-media")
        try {
            val thumbnail = byteArrayOf(12, 23, 34)
            val media = CreatePostMedia(ReadableMediaFile(
                MediaFileHandle("original", "photo.png", "image/png", thumbnail.size.toLong()),
                { Buffer().apply { write(thumbnail) } },
            ))
            val command = MediaSubmissionCommand.Story(listOf("bob"))
            val slot = PendingFeatureMedia.Slot.Story
            val store = PendingFeatureMedia(DesktopAttachmentStageStorage(directory), "alice")
            store.save(slot, "operation", command, listOf(media))
            thumbnail.fill(0)

            val reopened = PendingFeatureMedia(DesktopAttachmentStageStorage(directory), "alice")
            val staged = assertNotNull(reopened.read(slot))
            assertEquals("operation", staged.id)
            assertEquals(command, staged.submission.command)
            val restored = reopened.files(staged).single()
            assertEquals("photo.png", restored.fileName)
            assertContentEquals(byteArrayOf(12, 23, 34), restored.file.openInput.open().use { it.readByteArray() })
            assertNull(reopened.read(PendingFeatureMedia.Slot.Post))
            assertNull(PendingFeatureMedia(DesktopAttachmentStageStorage(directory), "bob").read(slot))
            assertFailsWith<IllegalStateException> { reopened.save(slot, "other", command, listOf(media)) }
            reopened.remove(slot, "other")
            assertEquals(staged, reopened.read(slot))
            reopened.remove(slot, "operation")
            assertNull(reopened.read(slot))
        } finally {
            directory.deleteRecursively()
        }
    }
}
