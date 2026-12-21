package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.corefeature.data.crypto.KmpAesGcmCrypto
import dev.whyoleg.cryptography.BinarySize.Companion.bits
import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.AES
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.io.Buffer
import kotlinx.io.RawSource
import kotlinx.io.Source
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray

/** File names are scoped independently from feature uploads and their plaintext files. */
internal interface EncryptedAttachmentFiles {
    suspend fun encryptedPath(account: String, conversation: String, batch: String, create: Boolean): Path
}

private const val BLOCK = 128 * 1024
// Each AES-GCM record includes the IV, an encrypted record number, and the tag.
// The wrapped metadata authenticates the total length and a fresh key per file.
private const val OVERHEAD = 12 + 4 + 16

internal suspend fun writeAttachment(path: Path, input: Source, key: ByteArray, limit: Int): Long {
    val aes = KmpAesGcmCrypto()
    var total = 0L
    var index = 0
    SystemFileSystem.sink(path).buffered().use { output ->
        while (!input.exhausted()) {
            currentCoroutineContext().ensureActive()
            val block = Buffer().apply { writeInt(index++) }
            val count = minOf(BLOCK.toLong(), limit - total + 1)
            while (block.size < count + 4) {
                val n = input.readAtMostTo(block, count + 4 - block.size)
                if (n < 0) break
                check(n > 0) { "Attachment source stalled" }
            }
            total += block.size - 4
            require(total <= limit && block.size > 4)
            val bytes = block.readByteArray()
            try {
                output.write(aes.encrypt(bytes, key, 12, 128))
            } finally {
                bytes.fill(0)
            }
        }
    }
    require(total > 0)
    return total
}

internal fun openAttachment(path: Path, key: ByteArray, length: Long): Source {
    val expected = length + ((length + BLOCK - 1) / BLOCK) * OVERHEAD
    check(SystemFileSystem.metadataOrNull(path)?.size == expected) { "Incomplete attachment" }
    val cipher = CryptographyProvider.Default.get(AES.GCM).keyDecoder()
        .decodeFromByteArrayBlocking(AES.Key.Format.RAW, key).cipher(128.bits)
    val input = SystemFileSystem.source(path).buffered()
    return object : RawSource {
        val decoded = Buffer()
        var remaining = length
        var index = 0
        override fun readAtMostTo(sink: Buffer, byteCount: Long): Long {
            require(byteCount >= 0)
            if (byteCount == 0L) return 0
            if (decoded.size == 0L) {
                if (remaining == 0L) return -1
                val count = minOf(remaining, BLOCK.toLong()).toInt()
                val plain = cipher.decryptBlocking(input.readByteArray(count + OVERHEAD))
                try {
                    check(plain.size == count + 4)
                    val header = Buffer().apply { write(plain, 0, 4) }
                    check(header.readInt() == index) { "Invalid attachment record order" }
                    decoded.write(plain, 4, plain.size)
                    index++
                    remaining -= count
                } finally {
                    plain.fill(0)
                }
            }
            return decoded.readAtMostTo(sink, byteCount)
        }
        override fun close() {
            decoded.clear()
            input.close()
        }
    }.buffered()
}
