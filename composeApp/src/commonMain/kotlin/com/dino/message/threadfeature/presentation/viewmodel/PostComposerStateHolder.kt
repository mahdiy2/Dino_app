package com.dino.message.threadfeature.presentation.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dino.message.corefeature.data.upload.ForegroundMediaReplay
import com.dino.message.corefeature.data.upload.MediaUploadProgress
import com.dino.message.corefeature.data.upload.MediaSubmissionCommand
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import com.dino.message.threadfeature.domain.model.MAX_POST_VIDEO_DURATION_MS
import com.dino.message.threadfeature.domain.model.PostMedia
import com.dino.message.threadfeature.domain.repository.ThreadRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.EmptyCoroutineContext

internal class PostComposerStateHolder(
    private val repository: ThreadRepository,
    private val strings: StringResolver,
    private val quotedPostId: Long?,
    val editPostId: Long?,
    val audio: Boolean,
    private val replay: ForegroundMediaReplay,
) : ScopedStateHolder() {
    var text by mutableStateOf("")
    var followersOnly by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(editPostId != null)
        private set
    var ready by mutableStateOf(editPostId == null)
        private set
    var submitting by mutableStateOf(false)
        private set

    private val selected = mutableStateListOf<CreatePostMedia>()
    val files: List<CreatePostMedia> get() = selected
    private val retained = mutableStateListOf<PostMedia>()
    val existing: List<PostMedia> get() = retained
    var uploadProgress by mutableStateOf<Float?>(null)
        private set

    private var submission: Job? = null
    private var closed = false

    val canSubmit: Boolean
        get() = ready && !submitting && if (audio) {
            selected.isNotEmpty() || retained.isNotEmpty()
        } else {
            text.isNotBlank() || selected.isNotEmpty() || retained.isNotEmpty() || quotedPostId != null
        }

    fun load() {
        val id = editPostId ?: return
        if (ready) return
        loading = true
        error = null
        scope.launch {
            try {
                when (val result = repository.getPost(id)) {
                    is Resource.Success -> {
                        text = result.data.text
                        retained.addAll(result.data.media)
                        ready = true
                    }
                    is Resource.Error -> error = result.message.resolveWith(strings)
                    is Resource.Loading -> Unit
                }
            } finally {
                loading = false
            }
        }
    }

    fun picked(result: Result<ReadableMediaFile?>) {
        result.fold(
            onSuccess = { file ->
                if (file == null) return
                val mime = file.handle.mimeType
                val validation = when {
                    audio && (selected.size + retained.size >= 1 || !mime.startsWith("audio/")) ->
                        "Choose one audio file."
                    !audio && !(mime.startsWith("image/") || mime.startsWith("video/")) ->
                        "Choose an image or video."
                    selected.size + retained.size >= 8 -> "A post can contain up to eight files."
                    mime.startsWith("video/") &&
                        (file.metadata?.durationMs ?: 0L) > MAX_POST_VIDEO_DURATION_MS ->
                        "Choose a video up to 30 seconds long."
                    else -> null
                }
                if (closed || submitting || validation != null) file.release()
                else selected.add(CreatePostMedia(file))
                if (!closed) error = validation
            },
            onFailure = { if (!closed) error = "Could not open the selected file." },
        )
    }

    fun updateTrack(file: ReadableMediaFile, title: String?, artist: String?) {
        val index = selected.indexOfFirst { it.file === file }
        if (index >= 0) selected[index] = CreatePostMedia(file, title, artist)
    }

    fun remove(media: CreatePostMedia) {
        if (!submitting && selected.remove(media)) media.file.release()
    }

    fun remove(media: PostMedia) {
        if (!submitting) retained.remove(media)
    }

    private data class Submission(
        val text: String,
        val selected: List<CreatePostMedia>,
        val retained: List<Long>,
        val followersOnly: Boolean,
    )

    fun submit(onSuccess: () -> Unit) {
        if (!canSubmit) return
        error = null
        uploadProgress = null
        submitting = true
        val draft = Submission(text.trim(), selected.toList(), retained.map(PostMedia::id), followersOnly)
        submission = scope.launch {
            try {
                val progress = MediaUploadProgress { uploadProgress = it }
                val prepared = try {
                    if (draft.selected.isEmpty()) null else replay.prepare(
                        draft, MediaSubmissionCommand.Post(
                            editPostId, draft.text, draft.followersOnly.takeIf { editPostId == null },
                            quotedPostId, draft.retained, audio,
                        ), draft.selected,
                    )
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = failure.message ?: "Could not prepare the upload. Try again."
                    return@launch
                }
                val files = prepared?.files ?: draft.selected
                val result = withContext(progress + (prepared?.context ?: EmptyCoroutineContext)) {
                    if (editPostId == null) {
                        repository.createPost(draft.text, files, draft.followersOnly, quotedPostId)
                    } else {
                        repository.editPost(editPostId, draft.text, files, draft.retained, null)
                    }
                }
                when (result) {
                    is Resource.Success -> {
                        if (prepared != null) replay.completed(prepared)
                        onSuccess()
                    }
                    is Resource.Error -> error = result.message.resolveWith(strings)
                    is Resource.Loading -> Unit
                }
            } finally {
                submitting = false
            }
        }
    }

    fun cancelSubmission() {
        submission?.cancel()
    }

    override fun clear() {
        closed = true
        super.clear()
        val filesToRelease = selected.map(CreatePostMedia::file)
        selected.clear()
        val activeSubmission = submission
        if (activeSubmission == null) {
            filesToRelease.forEach { it.release() }
        } else {
            activeSubmission.invokeOnCompletion { filesToRelease.forEach { it.release() } }
        }
    }
}
