package com.dino.message.preview

import com.dino.message.corefeature.data.upload.AttachmentTransferResult
import com.dino.message.corefeature.data.upload.AttachmentTransport
import com.dino.message.corefeature.data.upload.AttachmentWaiter
import com.dino.message.corefeature.data.upload.transferredAttachment
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.io.readAtMostTo
import platform.Foundation.NSData
import platform.Foundation.create
import kotlin.coroutines.resume

class IosAttachmentReceiptValidator {
    fun isValid(body: String): Boolean = transferredAttachment(body) != null
}

interface IosAttachmentUploader {
    fun enqueue(upload: IosAttachmentUpload)
}

class IosUploadCompletion internal constructor(private val done: (AttachmentTransferResult) -> Unit) {
    fun finish(status: Int, body: String?) = done(AttachmentTransferResult(status, body))
}

class IosAttachmentUpload internal constructor(
    val endpoint: String,
    val account: String,
    val operationId: String,
    val token: String,
    val filename: String,
    val mime: String,
    private val file: ReadableMediaFile,
    val completion: IosUploadCompletion,
) {
    @Throws(Exception::class)
    fun openStream(): IosAttachmentStream {
        val expected = checkNotNull(file.handle.sizeBytes)
        require(expected in 1..100L * 1024 * 1024)
        return IosAttachmentStream(file.openInput.open(), expected)
    }
}

/** Swift owns one reader per pass. Do not retain native copies of entire videos. */
class IosAttachmentStream internal constructor(
    private val input: kotlinx.io.Source,
    private var remaining: Long,
) {
    private val bytes = ByteArray(64 * 1024)

    @OptIn(ExperimentalForeignApi::class)
    @Throws(Exception::class)
    fun nextChunk(): NSData? {
        val count = input.readAtMostTo(bytes)
        if (count < 0) {
            check(remaining == 0L)
            return null
        }
        check(count > 0 && count <= remaining)
        remaining -= count
        return bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = count.toULong()) }
    }

    fun close() {
        bytes.fill(0)
        runCatching { input.close() }
    }
}

internal class IosAttachmentTransport(
    private val baseUrl: String,
    private val uploader: IosAttachmentUploader,
) : AttachmentTransport {
    @OptIn(ExperimentalForeignApi::class)
    override suspend fun upload(
        path: String, account: String, operationId: String, token: String,
        file: ReadableMediaFile, mime: String,
    ): AttachmentTransferResult = withContext(Dispatchers.Default) {
        require(path == "api/messages/attachments" || Regex("api/groups/[1-9][0-9]*/attachments").matches(path))
        // Cancelling a screen detaches the waiter. The OS owns the file transfer,
        // and the staged operation remains replayable under the same ID.
        suspendCancellableCoroutine { continuation ->
            val waiter = AttachmentWaiter { result -> continuation.resume(result) }
            continuation.invokeOnCancellation { waiter.detach() }
            val completion = IosUploadCompletion(waiter::finish)
            uploader.enqueue(IosAttachmentUpload(baseUrl + path, account, operationId, token,
                file.handle.displayName, mime, file, completion))
        }
    }
}
