package com.dino.message.corefeature.data.upload

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import java.io.File
import java.io.FilterOutputStream
import java.io.InputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.io.Source
import kotlinx.io.readAtMostTo

// A separate alias survives preference resets. Reads must never create a replacement key.
private object MediaWrappingKey {
    private const val ALIAS = "dino.pending-media.v1"

    @Synchronized
    fun load(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (store.containsAlias(ALIAS)) return store.getKey(ALIAS, null) as SecretKey
        check(create) { "Media key unavailable" }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        return generator.generateKey()
    }
}

/** Streaming AEAD authenticates segment order and the final segment. The Room row
 * carries only the wrapped per-file key, bound to the measured plaintext size. */
class ProtectedMediaStage(
    private val wrappingKey: (Boolean) -> SecretKey = MediaWrappingKey::load,
) {
    private fun stream(key: ByteArray) = AesGcmHkdfStreaming(key, "HmacSha256", 32, 64 * 1024, 0)
    private fun binding(scope: String, size: Long) = "dino-media-v1:$size:$scope".encodeToByteArray()

    suspend fun write(file: File, scope: String, input: Source, limit: Long): Pair<Long, String> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey(true))
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        try {
            var bytes = 0L
            file.outputStream().use { raw ->
                // Tink closes its destination when writing the final authentication tag.
                val destination = object : FilterOutputStream(raw) {
                    override fun close() = flush()
                    override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
                }
                stream(key).newEncryptingStream(destination, scope.encodeToByteArray()).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.readAtMostTo(buffer)
                        if (count < 0) break
                        check(count > 0 && count <= limit - bytes)
                        output.write(buffer, 0, count)
                        bytes += count
                    }
                }
                raw.fd.sync()
            }
            check(cipher.iv.size == 12)
            cipher.updateAAD(binding(scope, bytes))
            val envelope = cipher.iv + cipher.doFinal(key)
            return bytes to Base64.getEncoder().encodeToString(envelope)
        } finally {
            key.fill(0)
        }
    }

    fun open(file: File, scope: String, size: Long, envelope: String): InputStream {
        val data = Base64.getDecoder().decode(envelope)
        require(data.size == 60 && size >= 0)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey(false), GCMParameterSpec(128, data, 0, 12))
        cipher.updateAAD(binding(scope, size))
        val key = cipher.doFinal(data, 12, data.size - 12)
        val aead = try { stream(key) } finally { key.fill(0) }
        check(file.length() == aead.expectedCiphertextSize(size))
        val raw = file.inputStream()
        return try {
            aead.newDecryptingStream(raw, scope.encodeToByteArray())
        } catch (failure: Throwable) {
            raw.close()
            throw failure
        }
    }
}
