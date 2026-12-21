package com.dino.message.chatfeature.data

import com.dino.message.chatfeature.presentation.viewmodel.EncryptedConversationAttachmentStage
import com.dino.message.corefeature.data.crypto.createPlatformMessageCrypto
import com.dino.message.corefeature.domain.upload.MediaFileHandle
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.UploadInputProvider
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
class IndexedDbAttachmentStageStorageTest {
    @Test
    fun persistsEncryptedAttachmentAndRestoresItsStableIdAfterReopening() = runTest {
        val database = "attachment-stage-test-${Uuid.random()}"
        val keys = createPlatformMessageCrypto().generateRsaKeyPair()
        val bytes = byteArrayOf(1, 2, 127, -1)
        val file = ReadableMediaFile(
            MediaFileHandle("picker", "private.png", "image/png", bytes.size.toLong()),
            UploadInputProvider { Buffer().apply { write(bytes) } },
        )

        val first = IndexedDbAttachmentStageStorage(database)
        EncryptedConversationAttachmentStage(first, "alice", "private:bob")
            .save("stable-id", "private caption", file, keys.publicKeyBase64, "a".repeat(64))
        val persisted = assertNotNull(first.read("alice", "private:bob"))
        assertFalse(persisted.contains("private.png"))
        assertFalse(persisted.contains("private caption"))

        val reopened = IndexedDbAttachmentStageStorage(database)
        assertNull(reopened.read("carol", "private:bob"))
        assertNull(reopened.read("alice", "group:1"))
        val sameStage = EncryptedConversationAttachmentStage(reopened, "alice", "private:bob")
        sameStage.remove("unrelated-id")
        val restored = assertNotNull(sameStage.restore(keys.privateKeyBase64))
        try {
            assertEquals("stable-id", restored.id)
            assertEquals("a".repeat(64), restored.recipientBinding)
            assertEquals("private caption", restored.caption)
            assertEquals("private.png", restored.file.handle.displayName)
            assertContentEquals(bytes, restored.file.openInput.open().use { it.readByteArray() })
        } finally {
            restored.file.release()
            sameStage.remove(restored.id)
        }
        assertNull(sameStage.restore(keys.privateKeyBase64))
    }
}
