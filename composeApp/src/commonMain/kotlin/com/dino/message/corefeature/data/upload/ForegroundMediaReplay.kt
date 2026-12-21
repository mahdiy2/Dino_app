package com.dino.message.corefeature.data.upload

import com.dino.message.corefeature.data.remote.util.CommonUuid
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** Retains a replay key while the same form and files are retried. */
internal class ForegroundMediaReplay(
    private val capability: suspend () -> Boolean?,
    private val pending: PendingFeatureMedia?,
    private val slot: PendingFeatureMedia.Slot,
    private val createRequest: (String) -> MediaReplayRequest,
) {
    private var supportsReplay: Boolean? = null
    private var previousDraft: Any? = null
    private var operationId: String? = null

    suspend fun <T> exclusive(action: suspend () -> T): T =
        if (pending == null) action() else pending.exclusive(action)

    // Native listable stores publish a unique manifest last, so admission can
    // proceed while an earlier network transfer holds the recovery mutex.
    suspend fun admitChat(command: MediaSubmissionCommand, files: List<CreatePostMedia>, id: String): Boolean {
        if (pending?.independentFiles != true || (command !is MediaSubmissionCommand.PrivateAttachment &&
                command !is MediaSubmissionCommand.GroupAttachment)) return false
        pending.save(slot, id, command, files)
        return true
    }

    suspend fun stillStaged(id: String) = pending?.read(slot, id) != null

    data class Prepared(
        val context: CoroutineContext,
        val files: List<CreatePostMedia>,
        val stagedId: String? = null,
    )

    suspend fun prepare(
        draft: Any, command: MediaSubmissionCommand, files: List<CreatePostMedia>,
        initialOperationId: String? = null,
    ): Prepared {
        // Persist chat sends before any network probe, including during server rollback.
        val chat = command is MediaSubmissionCommand.PrivateAttachment || command is MediaSubmissionCommand.GroupAttachment
        val admitted = if (chat && pending != null && initialOperationId != null)
            pending.save(slot, initialOperationId, command, files) else null
        val replay = supportsReplay ?: capability()?.also { if (it) supportsReplay = true }
        val retryId = initialOperationId ?: operationId?.takeIf { draft == previousDraft }
        if (replay == false) {
            check(retryId == null || pending?.read(slot, retryId) == null) {
                "This upload is saved. Retry when the server supports upload recovery."
            }
            return Prepared(EmptyCoroutineContext, files)
        }
        if (draft != previousDraft || (initialOperationId != null && operationId != initialOperationId)) {
            previousDraft = draft
            operationId = initialOperationId ?: CommonUuid.randomUuidString()
        }
        val id = checkNotNull(operationId)
        val entry = admitted ?: pending?.save(slot, id, command, files)
        check(replay == true) {
            if (entry == null) "Could not check upload support. Check your connection and retry."
            else "Upload saved. Retry here or from the feed when connected."
        }
        val staged = entry?.let { pending?.files(it) }
        return Prepared(createRequest(id), staged ?: files, entry?.id)
    }

    suspend fun uploaded(id: String) = pending?.uploaded(slot, id)

    suspend fun checkpoint(id: String, response: String) = pending?.checkpoint(slot, id, response)

    suspend fun completed(prepared: Prepared) {
        val completedId = prepared.context[MediaReplayRequest]?.operationId ?: return
        try {
            prepared.stagedId?.let {
                check(it == completedId)
                pending?.remove(slot, it)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The upload succeeded. A remaining entry can be replayed safely from the feed.
        }
        if (operationId == completedId) {
            previousDraft = null
            operationId = null
        }
    }
}
