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

    private val codec = KmpBase64Codec()
    private val lock = Mutex()
    private val listing = storage as? ListableAttachmentStageStorage

    suspend fun <T> exclusive(action: suspend () -> T): T =
        if (listing == null) action() else lock.withLock { action() }

    suspend fun read(slot: Slot, id: String? = null): Entry? {
        val job = if (listing != null && id != null) readKey(jobKey(slot, id)) else null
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
        if (existing != null) return existing
        if (listing == null) {
            check(read(slot) == null) { "Retry or discard the pending ${slot.label.lowercase()} upload first." }
        }

        var remaining = 100L * 1024 * 1024
        val metadata = mutableListOf<StagedMedia>()
        val payload = files.map { media ->
            val bytes = media.file.openInput.open().use { source ->
                val buffer = Buffer()
                while (!source.exhausted() && buffer.size <= remaining) {
                    if (source.readAtMostTo(buffer, remaining + 1 - buffer.size) <= 0) break
                }
                require(buffer.size in 1..remaining) { "The selected media exceeds the upload size limit." }
                buffer.readByteArray()
            }
            try {
                remaining -= bytes.size
                metadata += StagedMedia(
                    media.fileName, media.mimeType, bytes.size.toLong(), media.file.metadata?.durationMs,
                    media.trackTitle, media.trackArtist,
                )
                codec.encodeNoWrap(bytes)
            } finally {
                bytes.fill(0)
            }
        }
        val entry = Entry(id, StoredMediaSubmission(command, metadata), payload)
        try {
            storage.write(account, key, Json.encodeToString(entry))
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            if (read(slot, id) == null) throw IllegalStateException("Could not save the upload for restart recovery.", error)
        }
        return entry
    }

    fun files(entry: Entry): List<CreatePostMedia> {
        check(entry.submission.files.size == entry.data.size)
        return entry.submission.files.mapIndexed { index, metadata ->
            val file = ReadableMediaFile(
                MediaFileHandle("${entry.id}:$index", metadata.displayName, metadata.mimeType, metadata.sizeBytes),
                UploadInputProvider { Buffer().apply { write(codec.decodeNoWrap(entry.data[index])) } },
                PlatformMediaMetadata(durationMs = metadata.durationMs),
            )
            CreatePostMedia(file, metadata.trackTitle, metadata.trackArtist)
        }
    }

    suspend fun remove(slot: Slot, id: String) {
        if (listing != null) storage.remove(account, jobKey(slot, id), id)
        storage.remove(account, slot.storageKey, id)
    }
}
