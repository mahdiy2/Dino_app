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
import kotlin.test.assertIs
import com.dino.message.corefeature.domain.result.Resource
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.collect
import kotlinx.serialization.builtins.serializer
import com.dino.message.chatfeature.presentation.viewmodel.ListableAttachmentStageStorage
import kotlinx.io.Buffer
import kotlinx.io.readByteArray

@OptIn(ExperimentalPathApi::class)
class PendingFeatureMediaTest {
    @Test fun retryLoopCoalescesWakesRecoversAndStopsAtLogout() = runTest {
        var current = true
        var calls = 0
        val recovery = ChatMediaRecovery(backgroundScope, { current }) {
            calls++
            if (calls == 1) error("Interrupted transfer")
            calls >= 3
        }
        repeat(5) { recovery.request() }
        testScheduler.runCurrent()
        assertEquals(1, calls)
        testScheduler.advanceTimeBy(12_001)
        assertEquals(3, calls)
        current = false
        recovery.request()
        testScheduler.runCurrent()
        assertEquals(3, calls)
    }

    @Test fun nativeChatAdmissionPrecedesBusyTransferAndOfflineProbe() = runTest {
        val dir = Files.createTempDirectory("queued-upload")
        try {
            val storage = object : ListableAttachmentStageStorage, ProtectedMediaStorage {
                private val delegate = DesktopAttachmentStageStorage(dir)
                override suspend fun keys(account: String, prefix: String) = emptyList<String>()
                override suspend fun read(account: String, conversation: String) = delegate.read(account, conversation)
                override suspend fun write(account: String, conversation: String, value: String) =
                    delegate.write(account, conversation, value)
                override suspend fun remove(account: String, conversation: String, id: String) =
                    delegate.remove(account, conversation, id)
                override suspend fun mediaPath(account: String, batch: String, index: Int, create: Boolean): kotlinx.io.files.Path {
                    val path = dir.resolve("$batch-$index.media")
                    if (create) Files.createFile(path)
                    return kotlinx.io.files.Path(path.toString())
                }
            }
            val slot = PendingFeatureMedia.Slot.GroupAttachment
            val store = PendingFeatureMedia(storage, "alice")
            val queued = CompletableDeferred<String>()
            var wakes = 0
            var probes = 0
            val replay = ForegroundMediaReplay({ probes++; null }, store, slot) { error("Offline") }
            val outbox = ForegroundMediaSubmissionOutbox(replay, MediaSubmissionExecutor { _, _ -> error("Offline") },
                scheduleRecovery = { wakes++ })
            val source = CreatePostMedia(ReadableMediaFile(MediaFileHandle("src", "voice.ogg", "audio/ogg", 1),
                { Buffer().apply { writeByte(1) } }))
            val job = store.exclusive {
                val transfer = async {
                    outbox.submit(MediaSubmissionCommand.GroupAttachment(1, "{}"), listOf(source), String.serializer(),
                        "op", onQueued = { check(queued.complete(it)) }).collect { check(it !is Resource.Success) }
                }
                assertEquals("op", queued.await())
                assertEquals(1, wakes)
                assertEquals(0, probes)
                assertNotNull(store.read(slot, "op"))
                transfer
            }
            job.await()
            assertEquals(1, probes)
            assertNotNull(store.read(slot, "op"))
        } finally { dir.deleteRecursively() }
    }

    @Test fun fileBackedStageReopensWithoutEncodedPayloadAndCleansOnlyAfterRemoval() = runTest {
        val dir = Files.createTempDirectory("protected-stage")
        try {
            val manifests = DesktopAttachmentStageStorage(dir)
            var failBeforeCommit = true
            val storage = object : com.dino.message.chatfeature.presentation.viewmodel.AttachmentStageStorage by
                manifests, ProtectedMediaStorage {
                override suspend fun write(account: String, conversation: String, value: String) {
                    if (failBeforeCommit) error("Disk full")
                    manifests.write(account, conversation, value)
                    error("Lost completion")
                }
                override suspend fun mediaPath(account: String, batch: String, index: Int, create: Boolean): kotlinx.io.files.Path {
                    val path = dir.resolve("$account-$batch-$index.media")
                    if (create) Files.createFile(path)
                    return kotlinx.io.files.Path(path.toString())
                }
            }
            val slot = PendingFeatureMedia.Slot.PrivateAttachment
            val bytes = ByteArray(2 * 1024 * 1024 + 3) { it.toByte() }
            val input = CreatePostMedia(ReadableMediaFile(MediaFileHandle("src", "voice.ogg", "audio/ogg", 1),
                { Buffer().apply { write(bytes) } }))
            val command = MediaSubmissionCommand.PrivateAttachment("bob", "{}")
            val store = PendingFeatureMedia(storage, "alice")
            assertFailsWith<IllegalStateException> { store.save(slot, "job", command, listOf(input)) }
            assertEquals(0, dir.toFile().listFiles()!!.count { it.extension == "media" })
            failBeforeCommit = false
            val saved = store.save(slot, "job", command, listOf(input))
            assertEquals(listOf(""), saved.data)
            val path = dir.resolve("alice-${assertNotNull(saved.batch)}-0.media")
            val reopened = PendingFeatureMedia(storage, "alice")
            val file = reopened.files(assertNotNull(reopened.read(slot, "job"))).single().file
            repeat(2) { assertContentEquals(bytes, file.openInput.open().use { it.readByteArray() }) }
            reopened.remove(slot, "other")
            assertEquals(bytes.size.toLong(), Files.size(path))
            Files.write(path, byteArrayOf(1))
            assertFailsWith<IllegalStateException> { file.openInput.open() }
            reopened.remove(slot, "job")
            assertEquals(false, Files.exists(path))
            assertNull(reopened.read(slot))
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun transferReceiptCacheRequiresDecodableAttachmentAndLocation() {
        for (invalid in listOf(
            "{", "{}", """{"attachment":{}}""",
            """{"attachment":{"type":"image","url":" "}}""",
            """{"attachment":{"type":"","object_name":"clip"}}""",
            """{"attachment":{"type":"image","url":"/media/file","size_bytes":[]}}""",
        )) assertNull(transferredAttachment(invalid))
        assertEquals("clip", transferredAttachment(
            """{"attachment":{"type":"voice","object_name":"clip","future":1}}"""
        )?.objectName)
        assertEquals("/media/file", transferredAttachment(
            """{"attachment":{"type":"video","url":"/media/file"}}"""
        )?.url)
    }

    @Test
    fun duplicateTransferCallbacksAndCancelledWaitersAreIgnored() {
        val statuses = mutableListOf<Int>()
        val first = AttachmentWaiter { statuses += it.status }
        val cancelled = AttachmentWaiter { statuses += it.status }
        cancelled.detach()
        cancelled.finish(AttachmentTransferResult(500, null))
        first.finish(AttachmentTransferResult(201, null))
        first.finish(AttachmentTransferResult(401, null))
        assertEquals(listOf(201), statuses)
    }

    @Test
    fun onlyStagedAttachmentsUseTheBoundTransferAndLateCallbacksCannotCrossOwners() = runTest {
        val file = ReadableMediaFile(MediaFileHandle("job:0", "voice.m4a", "audio/mp4", 3),
            { Buffer().apply { write(byteArrayOf(1, 2, 3)) } })
        var owner = "alice"
        var status = 201
        var switch = false
        var attempts = 0
        val transport = AttachmentTransport { path, account, id, token, input, mime ->
            attempts++
            assertEquals("api/groups/1/attachments", path)
            assertEquals("alice", account)
            assertEquals("job", id)
            assertEquals("access", token)
            assertEquals("audio/mp4", mime)
            assertEquals(file, input)
            if (switch) owner = "bob"
            AttachmentTransferResult(status, """{"attachment":{"type":"voice","object_name":"clip"}}""")
        }
        val replay = MediaReplayRequest("job", { "access" }, { owner == "alice" }, "alice", transport)
        suspend fun submit(input: ReadableMediaFile) =
            replay.transfer("api/groups/1/attachments", input, "audio/mp4")
        assertNull(submit(file.copy(handle = file.handle.copy(id = "other:0"))))
        assertEquals(0, attempts)
        assertIs<Resource.Success<*>>(submit(file))
        status = 401
        assertNull(submit(file))
        status = 201
        switch = true
        assertIs<Resource.Error<*>>(submit(file))
        assertIs<Resource.Error<*>>(submit(file))
        assertEquals(3, attempts)
    }

    @Test
    fun multiBlockStageIsCompatibleWithSingleBase64AndRejectsMismatchedLengths() = runTest {
        val dir = Files.createTempDirectory("block-stage")
        try {
            val store = PendingFeatureMedia(DesktopAttachmentStageStorage(dir), "alice")
            val slot = PendingFeatureMedia.Slot.PrivateAttachment
            for (extra in 0..2) {
                val bytes = ByteArray(3 * 48 * 1024 + extra) { it.toByte() }
                val input = CreatePostMedia(ReadableMediaFile(MediaFileHandle("src", "voice.ogg", "audio/ogg", 1),
                    { Buffer().apply { write(bytes) } }))
                val entry = store.save(slot, "job", MediaSubmissionCommand.PrivateAttachment("bob", "{}"), listOf(input))
                assertEquals(java.util.Base64.getEncoder().encodeToString(bytes), entry.data.single())
                assertEquals(bytes.size.toLong(), entry.submission.files.single().sizeBytes)
                val restored = store.files(assertNotNull(store.read(slot))).single()
                repeat(2) {
                    assertContentEquals(bytes, restored.file.openInput.open().use { it.readByteArray() })
                }
                val short = entry.copy(data = listOf(entry.data.single().dropLast(4)))
                assertFailsWith<IllegalArgumentException> { store.files(short).single().file.openInput.open() }
                store.remove(slot, "job")
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun legacyCompletionAndCapabilityRollbackCannotConsumeAnEarlierDraft() = runTest {
        val directory = Files.createTempDirectory("held-media")
        try {
            val store = PendingFeatureMedia(DesktopAttachmentStageStorage(directory), "alice")
            val slot = PendingFeatureMedia.Slot.Story
            val command = MediaSubmissionCommand.Story(listOf("bob"))
            val files = listOf(CreatePostMedia(ReadableMediaFile(
                MediaFileHandle("src", "photo.png", "image/png", 1), { Buffer().apply { writeByte(1) } })))
            var supported: Boolean? = null
            val replay = ForegroundMediaReplay({ supported }, store, slot) {
                MediaReplayRequest(it, { "access" }, { true })
            }
            assertFailsWith<IllegalStateException> { replay.prepare("original", command, files, "operation") }
            val saved = assertNotNull(store.read(slot))
            supported = false
            assertFailsWith<IllegalStateException> { replay.prepare("original", command, files) }
            val legacy = replay.prepare("different", command, files)
            replay.completed(legacy)
            assertEquals(saved, store.read(slot))
            assertFailsWith<IllegalStateException> {
                store.save(slot, "operation", MediaSubmissionCommand.Story(emptyList()), files)
            }
            store.checkpoint(slot, "operation", "first")
            assertFailsWith<IllegalStateException> { store.checkpoint(slot, "operation", "other") }
            assertEquals("first", store.uploaded(slot, "operation"))
            supported = true
            val ready = replay.prepare("original", command, files)
            assertEquals("operation", ready.stagedId)
            replay.completed(ready)
            assertNull(store.read(slot))
        } finally {
            directory.deleteRecursively()
        }
    }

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
            store.checkpoint(slot, "operation", "uploaded")
            thumbnail.fill(0)

            val reopened = PendingFeatureMedia(DesktopAttachmentStageStorage(directory), "alice")
            assertEquals("uploaded", reopened.uploaded(slot, "operation"))
            assertNull(PendingFeatureMedia(DesktopAttachmentStageStorage(directory), "bob").uploaded(slot, "operation"))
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
            assertNull(reopened.uploaded(slot, "operation"))
        } finally {
            directory.deleteRecursively()
        }
    }
}
