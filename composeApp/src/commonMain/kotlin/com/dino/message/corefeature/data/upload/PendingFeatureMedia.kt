package com.dino.message.corefeature.data.upload

import com.dino.message.chatfeature.presentation.viewmodel.AttachmentStageStorage
import com.dino.message.chatfeature.presentation.viewmodel.ListableAttachmentStageStorage
import com.dino.message.corefeature.data.crypto.KmpBase64Codec
import com.dino.message.corefeature.domain.upload.MediaFileHandle
import com.dino.message.corefeature.domain.upload.PlatformMediaMetadata
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.UploadInputProvider
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlinx.io.RawSource
import kotlinx.io.buffered
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal class PendingFeatureMedia(
    private val storage: AttachmentStageStorage,
    private val account: String,
) {
    enum class Slot(val label: String) {
        Post("Post"), Story("Story"), Profile("Profile media"),
        PrivateAttachment("Private chat"), GroupAttachment("Group chat");

        val storageKey: String get() = "feature-media:$name"
    }

    @Serializable
    data class Entry(
        val id: String,
        val submission: StoredMediaSubmission,
        val data: List<String>,
    )

    @Serializable
    private data class UploadResult(val id: String, val response: String)

    private fun uploadKey(slot: Slot, id: String) = "upload-result:${slot.name}:$id"

    suspend fun uploaded(slot: Slot, id: String): String? =
        storage.read(account, uploadKey(slot, id))?.let {
            Json.decodeFromString<UploadResult>(it).takeIf { result -> result.id == id }?.response
        }

    suspend fun checkpoint(slot: Slot, id: String, response: String) {
        val previous = uploaded(slot, id)
        if (previous != null) {
            check(previous == response) { "Upload receipt differs from the saved result." }
            return
        }
        try {
            storage.write(account, uploadKey(slot, id), Json.encodeToString(UploadResult(id, response)))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (uploaded(slot, id) != response) throw error
        }
    }

    private val codec = KmpBase64Codec()
    private val lock = Mutex()
    private val listing = storage as? ListableAttachmentStageStorage

    suspend fun <T> exclusive(action: suspend () -> T): T =
        if (listing == null) action() else lock.withLock { action() }

    suspend fun read(slot: Slot, id: String? = null): Entry? {
        val job = if (listing != null && id != null) readKey(jobKey(slot, id)) else null
        check(job == null || job.id == id) { "Saved upload does not match the requested operation." }
        return job ?: readKey(slot.storageKey)?.takeIf { id == null || id == it.id }
    }

    suspend fun listIds(slot: Slot): List<String> {
        val prefix = "${slot.storageKey}:"
        val ids = listing?.keys(account, prefix).orEmpty().map { it.removePrefix(prefix) }
        return (listOfNotNull(read(slot)?.id) + ids).distinct()
    }

    private suspend fun readKey(key: String): Entry? = storage.read(account, key)?.let(Json::decodeFromString)

    private fun jobKey(slot: Slot, id: String) = "${slot.storageKey}:$id"

    suspend fun save(slot: Slot, id: String, command: MediaSubmissionCommand, files: List<CreatePostMedia>): Entry {
        val key = if (listing == null) slot.storageKey else jobKey(slot, id)
        val existing = read(slot, id)
        if (existing != null) {
            check(existing.submission.command == command) { "Upload ID already belongs to a different submission." }
            return existing
        }
        if (listing == null) {
            check(read(slot) == null) { "Retry or discard the pending ${slot.label.lowercase()} upload first." }
        }

        var remaining = 100L * 1024 * 1024
        val metadata = mutableListOf<StagedMedia>()
        val payload = files.map { media ->
            // Keep the existing JSON format. Full blocks are a multiple of
            // three bytes, so only the final Base64 block can include padding.
            val encoded = StringBuilder()
            var measured = 0L
            media.file.openInput.open().use { source ->
                val buffer = Buffer()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val limit = minOf(48L * 1024, remaining + 1)
                    while (buffer.size < limit) {
                        val count = source.readAtMostTo(buffer, limit - buffer.size)
                        if (count < 0) break
                        check(count > 0) { "Media source stopped responding" }
                    }
                    if (buffer.size == 0L) break
                    require(buffer.size <= remaining) { "The selected media exceeds the upload size limit." }
                    val bytes = buffer.readByteArray()
                    try {
                        encoded.append(codec.encodeNoWrap(bytes))
                        remaining -= bytes.size
                        measured += bytes.size
                    } finally {
                        bytes.fill(0)
                    }
                    if (bytes.size < limit) break
                }
            }
            require(measured > 0) { "The selected media is empty." }
            metadata += StagedMedia(
                media.fileName, media.mimeType, measured, media.file.metadata?.durationMs,
                media.trackTitle, media.trackArtist,
            )
            encoded.toString()
        }
        val entry = Entry(id, StoredMediaSubmission(command, metadata), payload)
        try {
            storage.write(account, key, Json.encodeToString(entry))
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            if (read(slot, id) != entry) throw IllegalStateException("Could not save the upload for restart recovery.", error)
        }
        return entry
    }

    fun files(entry: Entry): List<CreatePostMedia> {
        check(entry.submission.files.size == entry.data.size)
        return entry.submission.files.mapIndexed { index, metadata ->
            val file = ReadableMediaFile(
                MediaFileHandle("${entry.id}:$index", metadata.displayName, metadata.mimeType, metadata.sizeBytes),
                UploadInputProvider { StagedSource(entry.data[index], metadata.sizeBytes).buffered() },
                PlatformMediaMetadata(durationMs = metadata.durationMs),
            )
            CreatePostMedia(file, metadata.trackTitle, metadata.trackArtist)
        }
    }

    private inner class StagedSource(private val encoded: String, expected: Long) : RawSource {
        private var offset = 0
        private val decoded = Buffer()
        private var closed = false

        init {
            require(expected in 1..100L * 1024 * 1024 && encoded.length.toLong() == ((expected + 2) / 3) * 4)
            val padding = ((3 - expected % 3) % 3).toInt()
            require(encoded.indexOf('=') == if (padding == 0) -1 else encoded.length - padding)
            require(encoded.endsWith("=".repeat(padding)))
        }

        override fun readAtMostTo(sink: Buffer, byteCount: Long): Long {
            check(!closed)
            require(byteCount >= 0)
            if (byteCount == 0L) return 0
            if (decoded.size == 0L) {
                if (offset == encoded.length) return -1
                val end = minOf(offset + 64 * 1024, encoded.length)
                val bytes = codec.decodeNoWrap(encoded.substring(offset, end))
                try {
                    decoded.write(bytes)
                } finally {
                    bytes.fill(0)
                }
                offset = end
            }
            return decoded.readAtMostTo(sink, byteCount)
        }

        override fun close() {
            closed = true
            decoded.clear()
        }
    }

    suspend fun remove(slot: Slot, id: String) {
        if (listing != null) storage.remove(account, jobKey(slot, id), id)
        storage.remove(account, slot.storageKey, id)
        storage.remove(account, uploadKey(slot, id), id)
    }
}
