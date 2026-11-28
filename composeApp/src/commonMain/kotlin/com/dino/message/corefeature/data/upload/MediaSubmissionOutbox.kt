package com.dino.message.corefeature.data.upload

import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.KSerializer
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

interface MediaSubmissionOutbox {
    @OptIn(ExperimentalUuidApi::class)
    fun <T> submit(
        command: MediaSubmissionCommand,
        media: List<CreatePostMedia>,
        serializer: KSerializer<T>,
        operationId: String = Uuid.random().toString(),
        onQueued: (String) -> Unit = {},
        legacy: (() -> Flow<Resource<T>>)? = null,
    ): Flow<Resource<T>>
}
