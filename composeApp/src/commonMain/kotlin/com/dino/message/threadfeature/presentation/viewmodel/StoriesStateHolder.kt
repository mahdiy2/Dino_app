package com.dino.message.threadfeature.presentation.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dino.message.corefeature.data.upload.ForegroundMediaReplay
import com.dino.message.corefeature.data.upload.MediaUploadProgress
import com.dino.message.corefeature.data.upload.MediaSubmissionCommand
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.threadfeature.presentation.component.StoryImageEdits
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import com.dino.message.threadfeature.domain.model.StoryBundle
import com.dino.message.threadfeature.domain.model.StoryUserFeedItem
import com.dino.message.threadfeature.domain.model.validateStoryUpload
import com.dino.message.threadfeature.domain.repository.ThreadRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class StoriesStateHolder(
    private val repository: ThreadRepository,
    private val strings: StringResolver,
    private val replay: ForegroundMediaReplay,
) : ScopedStateHolder() {
    var feed by mutableStateOf(emptyList<StoryUserFeedItem>())
        private set
    var bundle by mutableStateOf<StoryBundle?>(null)
        private set
    var draft by mutableStateOf<CreatePostMedia?>(null)
        private set
    var imageEdits by mutableStateOf<StoryImageEdits?>(null)
        private set
    var mentions by mutableStateOf("")
    var reply by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set
    var uploading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    var uploadProgress by mutableStateOf<Float?>(null)
        private set

    private var request: Job? = null
    private var closed = false

    fun refresh() = runRequest {
        accept(repository.getStoryFeed()) { feed = it.user_stories }
    }

    fun show(id: Long) = runRequest {
        accept(repository.getStoryBundle(id)) {
            bundle = it
            reply = ""
        }
        if (bundle?.story?.story_id == id) repository.recordStoryView(id)
    }

    fun closeStory() {
        bundle = null
        refresh()
    }

    fun toggleLike() {
        val story = bundle?.story ?: return
        runRequest {
            accept(repository.setStoryLike(story.story_id, !story.viewer_liked)) {
                bundle = bundle?.copy(story = story.copy(viewer_liked = it.liked, like_count = it.like_count))
            }
        }
    }

    fun sendReply() {
        val story = bundle?.story ?: return
        val text = reply.trim()
        if (text.isEmpty()) return
        runRequest {
            var transferred = false
            fun clearDraft() {
                if (!transferred && bundle?.story?.story_id == story.story_id && reply.trim() == text) reply = ""
                transferred = true
            }
            accept(repository.replyToStory(story.story_id, text, ::clearDraft)) { clearDraft() }
        }
    }

    fun deleteStory() {
        val id = bundle?.story?.story_id ?: return
        runRequest {
            accept(repository.deleteStory(id)) { bundle = null }
            if (bundle == null) accept(repository.getStoryFeed()) { feed = it.user_stories }
        }
    }

    fun picked(result: Result<ReadableMediaFile?>) {
        result.fold(
            onSuccess = { file ->
                if (file == null) return
                val media = CreatePostMedia(file)
                val validation = validateStoryUpload(media)
                if (closed || busy || validation != null) {
                    file.release()
                    if (!closed && !busy) error = validation?.resolveWith(strings)
                } else {
                    draft?.file?.release()
                    imageEdits?.clear()
                    imageEdits = if (media.mimeType.startsWith("image/")) StoryImageEdits(file) else null
                    draft = media
                    error = null
                }
            },
            onFailure = { if (!closed) error = "Could not open the selected file." },
        )
    }

    fun discard() {
        if (busy) return
        draft?.file?.release()
        imageEdits?.clear()
        imageEdits = null
        draft = null
        mentions = ""
        error = null
    }

    fun publish() {
        val original = draft ?: return
        if (busy) return
        val usernames = mentions.split(',', ' ', '\n').map { it.trim().removePrefix("@") }
            .filter(String::isNotEmpty).distinct()
        uploadProgress = null
        uploading = true
        runRequest {
            try {
                val edited = try {
                    imageEdits?.export?.invoke()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    error = "Could not export the edited image. Retry or undo the edits."
                    return@runRequest
                }
                val media = edited?.let(::CreatePostMedia) ?: original
                val prepared = try {
                    replay.prepare(
                        media to usernames, MediaSubmissionCommand.Story(usernames), listOf(media),
                    )
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = failure.message ?: "Could not prepare the upload. Try again."
                    return@runRequest
                }
                val result = withContext(MediaUploadProgress { uploadProgress = it } + prepared.context) {
                    repository.uploadStory(prepared.files.single(), usernames)
                }
                accept(result) {
                    replay.completed(prepared)
                    original.file.release()
                    imageEdits?.clear()
                    imageEdits = null
                    draft = null
                    mentions = ""
                }
                if (draft == null) accept(repository.getStoryFeed()) { feed = it.user_stories }
            } finally {
                uploading = false
            }
        }
    }

    fun cancelUpload() {
        if (uploading) request?.cancel()
    }

    private fun runRequest(action: suspend () -> Unit) {
        if (busy) return
        error = null
        busy = true
        request = scope.launch {
            try {
                action()
            } finally {
                busy = false
            }
        }
    }

    private inline fun <T> accept(result: Resource<T>, onSuccess: (T) -> Unit) {
        when (result) {
            is Resource.Success -> onSuccess(result.data)
            is Resource.Error -> error = result.message.resolveWith(strings)
            is Resource.Loading -> Unit
        }
    }

    override fun clear() {
        closed = true
        super.clear()
        val release = {
            draft?.file?.release()
            imageEdits?.clear()
            Unit
        }
        request?.invokeOnCompletion { release() } ?: release()
    }
}
