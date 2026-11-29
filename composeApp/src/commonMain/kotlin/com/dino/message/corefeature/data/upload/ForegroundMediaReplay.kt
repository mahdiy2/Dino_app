package com.dino.message.corefeature.data.upload

import com.dino.message.corefeature.data.remote.util.CommonUuid
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import io.ktor.client.HttpClient
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** Retains a replay key while the same form and files are retried. */
internal class ForegroundMediaReplay(
    private val http: HttpClient,
    private val pending: PendingFeatureMedia?,
    private val slot: PendingFeatureMedia.Slot,
    private val createRequest: (String) -> MediaReplayRequest,
) {
    private var supportsReplay: Boolean? = null
    private var previousDraft: Any? = null
    private var operationId: String? = null

    suspend fun <T> exclusive(action: suspend () -> T): T =
        if (pending == null) action() else pending.exclusive(action)

    data class Prepared(
        val context: CoroutineContext,
        val files: List<CreatePostMedia>,
        val stagedId: String? = null,
    )

    suspend fun prepare(
        draft: Any, command: MediaSubmissionCommand, files: List<CreatePostMedia>,
        initialOperationId: String? = null,
    ): Prepared {
        val replay = supportsReplay ?: http.mediaReplayCapability()?.also { supportsReplay = it }
        if (replay == false) return Prepared(EmptyCoroutineContext, files)
        if (draft != previousDraft) {
            previousDraft = draft
            operationId = initialOperationId ?: CommonUuid.randomUuidString()
        }
        val id = checkNotNull(operationId)
        val entry = pending?.save(slot, id, command, files)
        check(replay == true) {
            if (entry == null) "Could not check upload support. Check your connection and retry."
            else "Upload saved. Retry here or from the feed when connected."
        }
        val staged = entry?.let { pending?.files(it) }
        return Prepared(createRequest(id), staged ?: files, entry?.id)
    }

    suspend fun completed() {
        try {
            operationId?.let { pending?.remove(slot, it) }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The upload succeeded. A remaining entry can be replayed safely from the feed.
        }
        previousDraft = null
        operationId = null
    }
}
