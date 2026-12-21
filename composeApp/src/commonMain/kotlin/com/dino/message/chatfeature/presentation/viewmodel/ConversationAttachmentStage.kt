package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.corefeature.data.crypto.KmpAesGcmCrypto
import com.dino.message.corefeature.data.crypto.KmpBase64Codec
import com.dino.message.corefeature.data.crypto.createPlatformMessageCrypto
import com.dino.message.corefeature.domain.upload.AttachmentUploadPolicy
import com.dino.message.corefeature.domain.upload.MediaFileHandle
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.UploadInputProvider
import com.dino.message.corefeature.data.remote.util.CommonUuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal interface ConversationAttachmentStage {
    suspend fun save(id: String, caption: String, file: ReadableMediaFile, publicKey: String, recipientBinding: String? = null)
    suspend fun restore(privateKey: String): StagedAttachment?
    suspend fun remove(id: String)
}

internal data class StagedAttachment(val id: String, val caption: String, val file: ReadableMediaFile, val recipientBinding: String? = null)

internal interface AttachmentStageStorage {
    suspend fun read(account: String, conversation: String): String?
    suspend fun write(account: String, conversation: String, value: String)
    suspend fun remove(account: String, conversation: String, id: String)
}

internal interface ListableAttachmentStageStorage : AttachmentStageStorage {
    suspend fun keys(account: String, prefix: String): List<String>
}

internal class EncryptedConversationAttachmentStage(
    private val storage: AttachmentStageStorage,
    private val account: String,
    private val conversation: String,
) : ConversationAttachmentStage {
    private val crypto = createPlatformMessageCrypto()
    private val base64 = KmpBase64Codec()
    private val aes = KmpAesGcmCrypto()

    @Serializable
    private data class Metadata(
        val account: String,
        val conversation: String,
        val id: String,
        val caption: String,
        val name: String,
        val mimeType: String,
        val dataKey: String,
        val recipientBinding: String? = null,
        val batch: String? = null,
        val length: Long? = null,
    )

    @Serializable
    private data class Envelope(val id: String, val metadata: String, val key: String, val data: String, val batch: String? = null)

    override suspend fun save(id: String, caption: String, file: ReadableMediaFile, publicKey: String, recipientBinding: String?) {
        val handle = file.handle
        val mime = AttachmentUploadPolicy.normalizeMimeType(handle.mimeType)
        require(AttachmentUploadPolicy.validate(mime, handle.sizeBytes) == null)
        val maxBytes = requireNotNull(AttachmentUploadPolicy.maxSizeForMimeType(mime)).toInt()
        if (storage is EncryptedAttachmentFiles) return withContext(Dispatchers.Default) {
            val batch = CommonUuid.randomUuidString()
            val path = storage.encryptedPath(account, conversation, batch, true)
            var committing = false
            try {
                val dataKey = aes.generateKey(32)
                try {
                    val size = file.openInput.open().use { writeAttachment(path, it, dataKey, maxBytes) }
                    val metadata = Metadata(account, conversation, id, caption, handle.displayName, mime,
                        base64.encodeNoWrap(dataKey), recipientBinding, batch, size)
                    val wrapped = crypto.encryptMessage(Json.encodeToString(metadata), crypto.decodePublicKey(publicKey))
                    val manifest = Json.encodeToString(Envelope(id, wrapped.encryptedMessage, wrapped.encryptedKey, "", batch))
                    committing = true
                    try {
                        storage.write(account, conversation, manifest)
                    } catch (error: Exception) {
                        // Only remove this attempt's bytes after a successful read proves
                        // the atomic manifest points elsewhere. Retain ambiguous commits.
                        val saved = withContext(NonCancellable) {
                            storage.read(account, conversation)?.let { Json.decodeFromString<Envelope>(it) }
                        }
                        committing = saved?.batch == batch
                        if (!committing || error is kotlinx.coroutines.CancellationException) throw error
                        check(saved == Json.decodeFromString<Envelope>(manifest))
                    }
                } finally {
                    dataKey.fill(0)
                }
            } finally {
                if (!committing) SystemFileSystem.delete(path, mustExist = false)
            }
        }
        val bytes = file.openInput.open().use { input ->
            // The picker provides the size, and the stream is also bounded independently.
            val data = Buffer()
            var remaining = maxBytes.toLong() + 1
            while (remaining > 0 && !input.exhausted()) {
                val read = input.readAtMostTo(data, remaining)
                if (read <= 0) break
                remaining -= read
            }
            require(data.size in 1..maxBytes.toLong()) { "Attachment exceeds the staging limit" }
            data.readByteArray()
        }
        val dataKey = aes.generateKey(32)
        try {
            val metadata = Metadata(account, conversation, id, caption, handle.displayName, mime, base64.encodeNoWrap(dataKey), recipientBinding)
            val wrapped = crypto.encryptMessage(Json.encodeToString(metadata), crypto.decodePublicKey(publicKey))
            val encrypted = aes.encrypt(bytes, dataKey, 12, 128)
            storage.write(account, conversation, Json.encodeToString(Envelope(
                id, wrapped.encryptedMessage, wrapped.encryptedKey, base64.encodeNoWrap(encrypted),
            )))
        } finally {
            bytes.fill(0)
            dataKey.fill(0)
        }
    }

    override suspend fun restore(privateKey: String): StagedAttachment? {
        val stored = storage.read(account, conversation) ?: return null
        val envelope = Json.decodeFromString<Envelope>(stored)
        val metadata = Json.decodeFromString<Metadata>(
            crypto.decryptMessage(envelope.metadata, envelope.key, crypto.decodePrivateKey(privateKey)),
        )
        check(metadata.account == account && metadata.conversation == conversation && metadata.id == envelope.id)
        check(envelope.batch == metadata.batch)
        metadata.batch?.let { batch ->
            val length = requireNotNull(metadata.length)
            require(AttachmentUploadPolicy.validate(metadata.mimeType, length) == null && length > 0)
            val path = (storage as EncryptedAttachmentFiles).encryptedPath(account, conversation, batch, false)
            val key = base64.decodeNoWrap(metadata.dataKey)
            return StagedAttachment(metadata.id, metadata.caption, ReadableMediaFile(
                MediaFileHandle(metadata.id, metadata.name, metadata.mimeType, length),
                UploadInputProvider { openAttachment(path, key, length) }, release = { key.fill(0) },
            ), metadata.recipientBinding)
        }
        val dataKey = base64.decodeNoWrap(metadata.dataKey)
        val bytes = try {
            aes.decrypt(base64.decodeNoWrap(envelope.data), dataKey, 12, 128)
        } finally {
            dataKey.fill(0)
        }
        return StagedAttachment(
            metadata.id,
            metadata.caption,
            ReadableMediaFile(
                MediaFileHandle(metadata.id, metadata.name, metadata.mimeType, bytes.size.toLong()),
                UploadInputProvider { Buffer().apply { write(bytes) } },
                release = { bytes.fill(0) },
            ),
            metadata.recipientBinding,
        )
    }

    override suspend fun remove(id: String) {
        if (storage !is EncryptedAttachmentFiles) return storage.remove(account, conversation, id)
        val manifest = storage.read(account, conversation)?.let { Json.decodeFromString<Envelope>(it) } ?: return
        if (manifest.id != id) return
        withContext(NonCancellable + Dispatchers.Default) {
            storage.remove(account, conversation, id)
            manifest.batch?.let { batch ->
                val current = storage.read(account, conversation)?.let { Json.decodeFromString<Envelope>(it) }
                if (current?.batch != batch) {
                    SystemFileSystem.delete(storage.encryptedPath(account, conversation, batch, false), mustExist = false)
                }
            }
        }
    }
}
