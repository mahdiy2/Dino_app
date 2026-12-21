package com.dino.message.chatfeature.data

import com.dino.message.chatfeature.presentation.viewmodel.EncryptedAttachmentFiles
import com.dino.message.chatfeature.presentation.viewmodel.AttachmentStageStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import java.util.HexFormat

/** Stores one encrypted pending attachment per account and conversation. */
internal class DesktopAttachmentStageStorage(private val directory: Path) : AttachmentStageStorage, EncryptedAttachmentFiles {
    override suspend fun encryptedPath(account: String, conversation: String, batch: String, create: Boolean) =
        withContext(Dispatchers.IO) {
            require(Regex("[a-f0-9-]{36}").matches(batch))
            val scope = "chat:${account.length}:$account$conversation:$batch"
            val name = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(scope.encodeToByteArray()))
            val file = directory.resolve("$name.media")
            if (create) {
                Files.createDirectories(directory)
                Files.createFile(file)
            }
            kotlinx.io.files.Path(file.toString())
        }

    override suspend fun read(account: String, conversation: String): String? =
        access(account, conversation) { file -> if (Files.exists(file)) Files.readString(file) else null }

    override suspend fun write(account: String, conversation: String, value: String) {
        access(account, conversation) { file ->
            check(!Files.exists(file)) { "An attachment is already staged for this conversation" }
            val temporary = Files.createTempFile(directory, "attachment-", ".pending")
            try {
                Files.writeString(temporary, value)
                FileChannel.open(temporary, WRITE).use { it.force(true) }
                try {
                    Files.move(temporary, file, ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temporary, file)
                }
            } finally {
                Files.deleteIfExists(temporary)
            }
        }
    }

    override suspend fun remove(account: String, conversation: String, id: String) {
        access(account, conversation) { file ->
            if (Files.exists(file)) {
                val stored = Json.parseToJsonElement(Files.readString(file)).jsonObject
                if (stored["id"]?.jsonPrimitive?.content == id) Files.deleteIfExists(file)
            }
        }
    }

    private suspend fun <T> access(account: String, conversation: String, action: (Path) -> T): T =
        withContext(Dispatchers.IO) {
            processLock.withLock {
                Files.createDirectories(directory)
                val scope = "${account.length}:$account$conversation"
                val digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(scope.encodeToByteArray()))
                FileChannel.open(directory.resolve("$digest.lock"), CREATE, WRITE).use { channel ->
                    channel.lock().use { action(directory.resolve("$digest.json")) }
                }
            }
        }

    private companion object {
        val processLock = Mutex()
    }
}
