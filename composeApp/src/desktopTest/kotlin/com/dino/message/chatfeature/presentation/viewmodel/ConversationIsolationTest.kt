package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.corefeature.data.crypto.createPlatformMessageCrypto
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.chatfeature.domain.model.ReceiverPublicKey
import com.dino.message.corefeature.domain.model.asStringResourceContent
import com.dino.message.corefeature.domain.upload.MediaFileHandle
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.UploadInputProvider
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.domain.upload.UploadMediaCategory
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.corefeature.data.socket.SharedRealtimeGateway
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import com.dino.message.chatfeature.data.DesktopAttachmentStageStorage
import java.nio.file.Files
import kotlinx.io.readByteArray
import kotlinx.io.Buffer
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationIsolationTest {
    @Test fun disposingDuringStagingKeepsFileUntilHandoffAndHonorsLoginRetirement() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for (retire in listOf(false, true)) {
                val resume = CompletableDeferred<Unit>()
                var login = true
                var released = 0
                var sent = 0
                var removed = 0
                val file = ReadableMediaFile(MediaFileHandle("picker", "file.png", "image/png", 1),
                    UploadInputProvider { Buffer().apply { writeByte(1) } }, release = { released++ })
                val storage = object : ConversationAttachmentStage {
                    override suspend fun save(id: String, caption: String, file: ReadableMediaFile,
                                              publicKey: String, recipientBinding: String?) = resume.await()
                    override suspend fun restore(privateKey: String): StagedAttachment? = null
                    override suspend fun remove(id: String) { removed++ }
                }
                val holder = ConversationHistoryStateHolder(
                    fetch = { error("Unexpected history request") }, crypto = createPlatformMessageCrypto(),
                    events = UiEventBus(), currentLogin = { login }, verifyRecipient = null, attachmentStage = storage,
                    sendMessage = { _, _, _, _, _ ->
                        assertEquals(0, released)
                        sent++
                        SharedRealtimeGateway.SendResult.QUEUED
                    })
                holder.pickAttachment(UploadMediaPicker { _, result -> result(Result.success(file)) }, UploadMediaCategory.Image)
                holder.send("caption", "fixture") { fail("Disposed composer was cleared") }
                holder.clear()
                assertEquals(0, released)
                login = !retire
                resume.complete(Unit)
                advanceUntilIdle()
                assertEquals(if (retire) 0 else 1, sent)
                assertEquals(sent, removed)
                assertEquals(1, released)
            }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun encryptedFileSurvivesRestartAndRejectsTruncationOrReordering() = runTest {
        val dir = Files.createTempDirectory("chat-stage")
        try {
            val keys = createPlatformMessageCrypto().generateRsaKeyPair()
            fun stage() = EncryptedConversationAttachmentStage(DesktopAttachmentStageStorage(dir), "acct:alice", "private:bob")
            val bytes = ByteArray(300_001) { it.toByte() }
            val file = ReadableMediaFile(MediaFileHandle("picker", "file.png", "image/png", 1),
                UploadInputProvider { Buffer().apply { write(bytes) } })
            stage().save("stable", "caption", file, keys.publicKeyBase64, "a".repeat(64))
            val restored = assertNotNull(stage().restore(keys.privateKeyBase64))
            assertEquals(bytes.size.toLong(), restored.file.handle.sizeBytes)
            assertEquals("a".repeat(64), restored.recipientBinding)
            assertEquals("caption", restored.caption)
            fun read() = restored.file.openInput.open().use { it.readByteArray() }
            repeat(2) { assertContentEquals(bytes, read()) }
            assertFails { stage().save("competing", "", file, keys.publicKeyBase64) }
            assertContentEquals(bytes, read())
            val media = dir.toFile().listFiles()!!.single { it.extension == "media" }
            assertTrue(dir.toFile().listFiles()!!.single { it.extension == "json" }.length() < 8192)
            val encrypted = media.readBytes()
            media.writeBytes(encrypted.copyOf(encrypted.size - 1))
            assertFails { read() }
            val record = 128 * 1024 + 32
            encrypted.copyInto(encrypted, 0, record, record * 2)
            media.writeBytes(encrypted)
            assertFails { read() }
            restored.file.release()
            stage().remove("different")
            assertTrue(media.exists())
            stage().remove("stable")
            assertFalse(media.exists())
            assertNull(stage().restore(keys.privateKeyBase64))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun offlineRestoreUsesOnlyTheOriginalPeerPartition() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val peer = "a".repeat(64)
        var status = 503
        val holder = ConversationHistoryStateHolder(
            fetch = { error("Offline history must not fetch by username") },
            crypto = createPlatformMessageCrypto(), events = UiEventBus(),
            currentLogin = { true }, verifyRecipient = {
                if (status == 200) Resource.Success(ReceiverPublicKey("fixture", null))
                else Resource.Error("unavailable".asStringResourceContent(), httpStatus = status)
            }, cachedRecipient = peer,
            readCache = { suffix ->
                assertEquals(":recipient:$peer", suffix)
                ConversationHistoryStateHolder.Page(listOf(
                    ConversationHistoryStateHolder.Row("id", "bob", "", null, null, false, null)), null)
            })
        try {
            holder.load(null, restore = true)
            advanceUntilIdle()
            assertTrue(holder.state.value.showingCachedHistory)
            assertEquals("id", holder.state.value.rows.single().row.id)
            status = 200
            holder.load(null, restore = true)
            advanceUntilIdle()
            assertTrue(holder.state.value.recipientVerified)
            assertEquals("id", holder.state.value.rows.single().row.id)
            status = 403
            holder.load(null, restore = true)
            advanceUntilIdle()
            assertTrue(holder.state.value.rows.isEmpty())
            assertFalse(holder.state.value.recipientVerified)
            status = 503
            holder.load(null, restore = true)
            advanceUntilIdle()
            assertTrue(holder.state.value.rows.isEmpty())
            assertFalse(holder.state.value.recipientVerified)
        } finally {
            holder.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun replacementDuringFetchClearsCachedRowsAndNeverCachesTheNewPageAsOriginal() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val first = "a".repeat(64)
        var peer: String? = null
        val reads = mutableListOf<String>()
        val writes = mutableListOf<String>()
        var fetches = 0
        val page = ConversationHistoryStateHolder.Page(listOf(
            ConversationHistoryStateHolder.Row("id", "bob", "time", null, null, false, null),
        ), "cursor")
        val holder = ConversationHistoryStateHolder(
            fetch = { fetches++; peer = "b".repeat(64); Resource.Success(page) },
            crypto = createPlatformMessageCrypto(), events = UiEventBus(),
            currentLogin = { true }, verifyRecipient = { Resource.Success(ReceiverPublicKey("fixture", peer)) },
            readCache = { reads += it; page }, writeCache = { suffix, _ -> writes += suffix },
        )
        try {
            holder.load(null, restore = true)
            advanceUntilIdle()
            assertTrue(reads.isEmpty())
            peer = first
            holder.load(null, restore = true)
            advanceUntilIdle()
            holder.load(null, restore = true)
            advanceUntilIdle()
            assertEquals(listOf(":recipient:$first"), reads)
            assertEquals(1, fetches)
            assertTrue(writes.isEmpty())
            assertTrue(holder.state.value.rows.isEmpty())
            assertNull(holder.state.value.cursor)
            assertFalse(holder.state.value.recipientVerified)
        } finally {
            holder.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun restartKeepsOriginalBindingAndLegacyStageRemainsUnbound() = runTest {
        val storage = object : AttachmentStageStorage {
            var stored: String? = null
            override suspend fun read(account: String, conversation: String) = stored
            override suspend fun write(account: String, conversation: String, value: String) { stored = value }
            override suspend fun remove(account: String, conversation: String, id: String) { stored = null }
        }
        val keys = createPlatformMessageCrypto().generateRsaKeyPair()
        fun stage() = EncryptedConversationAttachmentStage(storage, "acct:alice", "private:bob")
        val file = ReadableMediaFile(MediaFileHandle("picker", "file.png", "image/png", 1),
            UploadInputProvider { Buffer().apply { writeByte(1) } })
        for (binding in listOf("a".repeat(64), null)) {
            stage().save("stable", "caption", file, keys.publicKeyBase64, binding)
            if (binding != null) assertFalse(binding in storage.stored.orEmpty())
            val restored = assertNotNull(stage().restore(keys.privateKeyBase64))
            assertEquals(binding, restored.recipientBinding)
            assertEquals("stable", restored.id)
            restored.file.release()
            stage().remove("stable")
        }
    }
}
