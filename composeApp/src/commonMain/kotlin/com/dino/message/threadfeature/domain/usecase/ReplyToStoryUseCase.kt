package com.dino.message.threadfeature.domain.usecase

import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.threadfeature.domain.model.StoryReplyResult
import com.dino.message.threadfeature.domain.repository.ThreadRepository
import kotlinx.coroutines.flow.flow

class ReplyToStoryUseCase constructor(
    private val threadRepository: ThreadRepository
) {
    fun saved(after: String) = threadRepository.savedReplies(after)
    suspend fun resolve(id: String, cancel: Boolean) = threadRepository.resolveReply(id, cancel)

    fun execute(storyId: Long, replyText: String, onSaved: () -> Unit = {}) = flow<Resource<StoryReplyResult>> {
        emit(Resource.Loading())
        emit(threadRepository.replyToStory(storyId, replyText, onSaved))
    }
}
