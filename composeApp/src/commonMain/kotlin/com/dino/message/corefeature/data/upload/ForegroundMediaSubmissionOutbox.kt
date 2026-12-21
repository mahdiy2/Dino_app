package com.dino.message.corefeature.data.upload

import com.dino.message.corefeature.domain.model.asStringResourceContent
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlin.coroutines.EmptyCoroutineContext

/** Uses the native mobile app's persisted draft storage and the server replay contract. */
internal class ForegroundMediaSubmissionOutbox(
    private val replay: ForegroundMediaReplay,
    private val executor: MediaSubmissionExecutor,
    private val scheduleRecovery: () -> Unit = {},
    private val finish: suspend (MediaSubmissionCommand, String, String) -> Boolean = { _, _, _ -> true },
) : MediaSubmissionOutbox {
    override fun <T> submit(
        command: MediaSubmissionCommand,
        media: List<CreatePostMedia>,
        serializer: KSerializer<T>,
        operationId: String,
        onQueued: (String) -> Unit,
        legacy: (() -> Flow<Resource<T>>)?,
    ): Flow<Resource<T>> = flow {
        emit(Resource.Loading())
        val admitted = try {
            replay.admitChat(command, media, operationId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emit(Resource.Error("Could not save this attachment for recovery.".asStringResourceContent()))
            return@flow
        }
        if (admitted) {
            scheduleRecovery()
            onQueued(operationId)
        }
        replay.exclusive {
            // A background pass may already have handed off or the user may
            // have discarded this operation. Never recreate the manifest here.
            if (admitted && !replay.stillStaged(operationId)) return@exclusive
            val prepared = try {
                replay.prepare(command to media.map { it.file.handle }, command, media, operationId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                emit(Resource.Error((error.message ?: "Could not prepare the upload.").asStringResourceContent()))
                return@exclusive
            }
            if (prepared.context == EmptyCoroutineContext && legacy != null) {
                emitAll(legacy())
                return@exclusive
            }
            if (!admitted) prepared.stagedId?.let(onQueued)
            val cached = prepared.stagedId?.let { replay.uploaded(it) }
            val result = if (cached != null) Resource.Success(cached)
                else withContext(prepared.context) { executor.submit(command, prepared.files) }
            when (result) {
                is Resource.Success -> {
                    val decoded = Json.decodeFromString(serializer, result.data)
                    if (prepared.stagedId != null && (command is MediaSubmissionCommand.PrivateAttachment ||
                            command is MediaSubmissionCommand.GroupAttachment)) {
                        replay.checkpoint(prepared.stagedId, result.data)
                    }
                    if (prepared.stagedId != null && !finish(command, prepared.stagedId, result.data)) {
                        emit(Resource.Error("Could not queue the uploaded attachment. Retry from Media submissions.".asStringResourceContent()))
                        return@exclusive
                    }
                    replay.completed(prepared)
                    emit(Resource.Success(decoded))
                }
                is Resource.Error -> emit(Resource.Error(result.message))
                is Resource.Loading -> emit(Resource.Loading())
            }
        }
    }
}
