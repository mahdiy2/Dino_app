package com.dino.message.corefeature.data.upload

import com.dino.message.chatfeature.data.remote.dto.MessageAttachment
import com.dino.message.chatfeature.data.remote.dto.UploadAttachmentResponse
import com.dino.message.corefeature.domain.model.asStringResourceContent
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import com.dino.message.corefeature.data.remote.util.appendTokenToHeader
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

class AttachmentTransferResult(val status: Int, val body: String?)

private val transferJson = Json { ignoreUnknownKeys = true }

/** Both native receipt caches and live handoff must accept the same response shape. */
internal fun transferredAttachment(body: String): MessageAttachment? {
    val attachment = try {
        transferJson.decodeFromString<UploadAttachmentResponse>(body).attachment
    } catch (_: IllegalArgumentException) {
        return null
    }
    return attachment.takeIf {
        it.type.isNotBlank() && (!it.objectName.isNullOrBlank() || !it.url.isNullOrBlank())
    }
}

/** Release the suspended caller on cancellation while the OS transfer continues. */
internal class AttachmentWaiter(done: (AttachmentTransferResult) -> Unit) {
    private val callback = kotlinx.coroutines.flow.MutableStateFlow<((AttachmentTransferResult) -> Unit)?>(done)

    fun detach() { callback.value = null }

    fun finish(result: AttachmentTransferResult) {
        val current = callback.value ?: return
        if (callback.compareAndSet(current, null)) current(result)
    }
}

fun interface AttachmentTransport {
    suspend fun upload(
        path: String, account: String, operationId: String, token: String,
        file: ReadableMediaFile, mime: String,
    ): AttachmentTransferResult
}

/** Binds all attempts of one persisted submission to its owner and operation ID. */
class MediaReplayRequest(
    val operationId: String,
    private val authorization: () -> String?,
    private val tokenBelongsToAccount: (String) -> Boolean,
    private val expectedAccount: String? = null,
    private val attachmentTransport: AttachmentTransport? = null,
    private val validateRefresh: (String) -> Boolean = tokenBelongsToAccount,
    private val validateReplacement: (String) -> Boolean = tokenBelongsToAccount,
    private val saveAttachment: (suspend (String) -> Unit)? = null,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<MediaReplayRequest>

    var lastStatus: Int? = null
        private set

    fun recordStatus(status: Int?) {
        lastStatus = status
    }

    fun requireCurrentAccount(): String =
        authorization()?.takeIf(tokenBelongsToAccount) ?: throw MediaReplayAccountChanged()

    fun requireRefreshToken(token: String) {
        requireCurrentAccount()
        if (!validateRefresh(token)) throw MediaReplayAccountChanged()
    }

    fun requireReplacementToken(token: String) {
        requireCurrentAccount()
        if (!validateReplacement(token)) throw MediaReplayAccountChanged()
    }

    /** Only replay-capable requests with the original durable file can leave the foreground. */
    suspend fun transfer(path: String, file: ReadableMediaFile, mime: String): Resource<MessageAttachment>? {
        val transport = attachmentTransport ?: return null
        val owner = expectedAccount ?: return null
        if (file.handle.id != "$operationId:0") return null
        val failure = Resource.Error<MessageAttachment>("Upload saved for retry.".asStringResourceContent())
        return try {
            val result = transport.upload(path, owner, operationId, requireCurrentAccount(), file, mime)
            requireCurrentAccount()
            recordStatus(result.status)
            // Let the existing authenticated HTTP path renew expired credentials.
            if (result.status == 401) return null
            if (result.status !in 200..299 || result.body == null) return failure
            val attachment = transferredAttachment(result.body) ?: return failure
            Resource.Success(attachment)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failure
        }
    }

    // Only an authenticated replay of this operation may outlive its login.
    // The callback writes into the original row and cannot perform handoff.
    private var authorized = false

    fun canCheckpoint(id: String?) = saveAttachment != null && authorized && operationId == id

    suspend fun checkpoint(attachment: MessageAttachment) {
        if (!authorized) return
        try {
            saveAttachment?.invoke(Json.encodeToString(attachment))
        } catch (failure: Exception) {
            // Local checkpoint failure is transient, independent of HTTP success.
            recordStatus(null)
            throw failure
        }
    }

    fun authorize(builder: HttpRequestBuilder) {
        val token = requireCurrentAccount()
        builder.appendTokenToHeader(token)
        expectedAccount?.let { builder.header("X-Dino-Expected-Account", it) }
        builder.header("Idempotency-Key", operationId)
        builder.header("X-Dino-Media-Replay", "1")
        authorized = true
    }
}

class MediaReplayAccountChanged : IllegalStateException("The upload belongs to another session")

suspend fun currentMediaReplayRequest(): MediaReplayRequest? = coroutineContext[MediaReplayRequest]
