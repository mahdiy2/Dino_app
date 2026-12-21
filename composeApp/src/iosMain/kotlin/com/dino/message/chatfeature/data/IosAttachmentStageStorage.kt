package com.dino.message.chatfeature.data

import com.dino.message.chatfeature.presentation.viewmodel.EncryptedAttachmentFiles
import com.dino.message.chatfeature.presentation.viewmodel.ListableAttachmentStageStorage
import com.dino.message.corefeature.data.upload.ProtectedMediaStorage
import kotlinx.io.files.Path
import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.SHA256
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileProtectionKey
import platform.Foundation.NSFileProtectionCompleteUntilFirstUserAuthentication
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.posix.memcpy

/** Stores encrypted chat and feature drafts in the iOS app sandbox. */
@OptIn(ExperimentalForeignApi::class)
internal class IosAttachmentStageStorage(private val directory: String) : ListableAttachmentStageStorage, ProtectedMediaStorage, EncryptedAttachmentFiles {
    override suspend fun encryptedPath(account: String, conversation: String, batch: String, create: Boolean): Path =
        mediaPath("chat:${account.length}:$account$conversation", batch, 0, create)

    private val manager = NSFileManager.defaultManager
    private val lock = Mutex()

    override suspend fun mediaPath(account: String, batch: String, index: Int, create: Boolean): Path =
        withContext(Dispatchers.Default) {
            require(operationId.matches(batch) && index >= 0)
            val path = "$directory/${digest(account, "media:$batch:$index")}.media"
            if (create) lock.withLock {
                check(manager.createDirectoryAtPath(directory, true, null, null))
                check(!manager.fileExistsAtPath(path))
                val protection = mapOf<Any?, Any?>(
                    NSFileProtectionKey to NSFileProtectionCompleteUntilFirstUserAuthentication,
                )
                check(manager.createFileAtPath(path, null, protection)) { "Unable to protect staged media" }
            }
            Path(path)
        }

    override suspend fun read(account: String, conversation: String): String? =
        access(account, conversation, ::readFile)

    override suspend fun write(account: String, conversation: String, value: String) {
        access(account, conversation) { path ->
            check(!manager.fileExistsAtPath(path)) { "An attachment is already staged for this conversation" }
            val bytes = value.encodeToByteArray()
            bytes.usePinned { pinned ->
                val data = NSData.create(bytes = pinned.addressOf(0), length = bytes.size.toULong())
                val temporary = "$directory/${NSUUID().UUIDString}.pending"
                try {
                    val protection = mapOf<Any?, Any?>(
                        NSFileProtectionKey to NSFileProtectionCompleteUntilFirstUserAuthentication,
                    )
                    check(manager.createFileAtPath(temporary, data, protection)) { "Unable to stage media" }
                    check(manager.moveItemAtPath(temporary, path, null)) { "Unable to commit staged media" }
                } finally {
                    if (manager.fileExistsAtPath(temporary)) manager.removeItemAtPath(temporary, null)
                }
            }
        }
    }

    override suspend fun remove(account: String, conversation: String, id: String) {
        access(account, conversation) { path ->
            val stored = readFile(path) ?: return@access
            if (Json.parseToJsonElement(stored).jsonObject["id"]?.jsonPrimitive?.content == id) {
                check(manager.removeItemAtPath(path, null)) { "Unable to clear staged media" }
            }
        }
    }

    override suspend fun keys(account: String, prefix: String): List<String> =
        withContext(Dispatchers.Default) {
            lock.withLock {
                if (!manager.fileExistsAtPath(directory)) return@withLock emptyList()
                val names = checkNotNull(manager.contentsOfDirectoryAtPath(directory, null))
                val filePrefix = "${digest(account, prefix)}-"
                names.filterIsInstance<String>().mapNotNull { name ->
                    if (name.startsWith(filePrefix) && name.endsWith(".json")) {
                        prefix + name.removePrefix(filePrefix).removeSuffix(".json")
                    } else null
                }.sorted()
            }
        }

    private suspend fun <T> access(account: String, conversation: String, action: (String) -> T): T =
        withContext(Dispatchers.Default) {
            lock.withLock {
                check(manager.createDirectoryAtPath(directory, true, null, null)) { "Unable to open media staging directory" }
                val suffix = conversation.substringAfterLast(':')
                val name = if (conversation.startsWith("feature-media:") && operationId.matches(suffix)) {
                    val prefix = conversation.dropLast(suffix.length)
                    "${digest(account, prefix)}-$suffix"
                } else {
                    digest(account, conversation)
                }
                action("$directory/$name.json")
            }
        }

    private suspend fun digest(account: String, key: String): String {
        val scope = "${account.length}:$account$key"
        return CryptographyProvider.Default.get(SHA256).hasher().hash(scope.encodeToByteArray()).toHexString()
    }

    private val operationId = Regex("[a-f0-9-]{36}")

    private fun readFile(path: String): String? {
        if (!manager.fileExistsAtPath(path)) return null
        val data = checkNotNull(manager.contentsAtPath(path)) { "Unable to read staged media" }
        return ByteArray(data.length.toInt()).also { bytes ->
            if (bytes.isNotEmpty()) bytes.usePinned { pinned ->
                memcpy(pinned.addressOf(0), data.bytes, data.length)
            }
        }.decodeToString()
    }
}
