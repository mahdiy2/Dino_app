package com.dino.message.threadfeature.presentation.viewmodel

import com.dino.message.threadfeature.domain.model.DeleteContentResult
import com.dino.message.threadfeature.domain.model.CreatedPost
import com.dino.message.corefeature.data.upload.MediaSubmissionOutbox
import com.dino.message.corefeature.data.upload.MediaSubmissionCommand
import androidx.compose.runtime.mutableStateOf
import com.dino.message.corefeature.domain.upload.MediaMimePolicy
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.resolveMediaFileMimeType
import kotlinx.coroutines.CancellationException
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import com.dino.message.threadfeature.domain.model.Post
import com.dino.message.threadfeature.domain.model.PostMedia
import com.dino.message.threadfeature.domain.model.QuotedPostPreview
import com.dino.message.threadfeature.domain.usecase.CreatePostUseCase
import com.dino.message.threadfeature.domain.usecase.EditPostUseCase
import com.dino.message.threadfeature.domain.usecase.GetPostUseCase
import com.dino.message.threadfeature.presentation.util.resolveMusicMetadata
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SelectedMusicTrack(
    val file: ReadableMediaFile,
    val displayName: String,
    val title: String,
    val artist: String?,
)

class PostMusicViewModel constructor(
    private val stringResolver: StringResolver,
    uiEventBus: UiEventBus,
    private val sPrefManager: AuthSessionStore,
    private val mediaOutbox: MediaSubmissionOutbox,
    private val createPostUseCase: CreatePostUseCase,
    private val editPostUseCase: EditPostUseCase,
    private val getPostUseCase: GetPostUseCase,
    quotedPostIdArg: Long,
    editPostIdArg: Long,
) : ScopedStateHolder(),
    HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    val quotedPostId: Long? = quotedPostIdArg.takeIf { it > 0L }
    val editPostId: Long? = editPostIdArg.takeIf { it > 0L }
    val isEditMode: Boolean = editPostId != null

    val postDraft = mutableStateOf("")
    val followersOnly = mutableStateOf(false)
    val selectedTrack = mutableStateOf<SelectedMusicTrack?>(null)
    val existingTrack = mutableStateOf<PostMedia?>(null)

    private val _queuedForUpload = MutableStateFlow(false)
    val queuedForUpload = _queuedForUpload.asStateFlow()

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()
    private val _isInitialPostLoading = MutableStateFlow(false)
    val isInitialPostLoading: StateFlow<Boolean> = _isInitialPostLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private val _quotedPost = MutableStateFlow<QuotedPostPreview?>(null)
    val quotedPost: StateFlow<QuotedPostPreview?> = _quotedPost.asStateFlow()
    private val _isQuotedPostLoading = MutableStateFlow(false)
    val isQuotedPostLoading: StateFlow<Boolean> = _isQuotedPostLoading.asStateFlow()
    private val _quotedPostError = MutableStateFlow<String?>(null)
    val quotedPostError: StateFlow<String?> = _quotedPostError.asStateFlow()

    init {
        if (isEditMode) {
            loadPostForEditing()
        } else {
            loadQuotedPostPreviewIfNeeded()
        }
    }

    fun onPostDraftChanged(value: String) {
        postDraft.value = value
        if (_error.value != null) _error.value = null
    }

    fun onFollowersOnlyChanged(value: Boolean) {
        followersOnly.value = value
    }

    fun onMusicPicked(file: ReadableMediaFile) {
        val originalMime = MediaMimePolicy.normalizeMimeType(file.handle.mimeType)
        val normalizedMime = sequenceOf(
            originalMime,
            file.metadata?.mimeType.orEmpty(),
            resolveMediaFileMimeType(file.handle.displayName, null),
        ).firstOrNull { it.startsWith("audio/") }
        if (normalizedMime == null || MediaMimePolicy.isBlockedForSecurity(originalMime)) {
            file.release()
            _error.value = "Selected file is not a supported music file"
            return
        }

        val resolved = resolveMusicMetadata(
            displayName = file.handle.displayName,
            title = file.metadata?.title,
            artist = file.metadata?.artist,
            titleFallback = "Unknown track",
        )
        selectedTrack.value?.file?.release()
        selectedTrack.value = SelectedMusicTrack(
            file.copy(handle = file.handle.copy(mimeType = normalizedMime)),
            file.handle.displayName, resolved.title, resolved.artist,
        )
        if (isEditMode) existingTrack.value = null
        _error.value = null
    }

    fun clearSelectedTrack() {
        releaseSelectedTrack()
        existingTrack.value = null
    }

    private fun releaseSelectedTrack() {
        selectedTrack.value?.file?.release()
        selectedTrack.value = null
    }

    fun submitPost() {
        if (_isSubmitting.value) return

        val track = selectedTrack.value
        val originalTrack = existingTrack.value
        if (track == null && originalTrack == null) {
            _error.value = "Please select one music track"
            return
        }

        val text = postDraft.value.trim()

        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                val submissionMedia = listOfNotNull(track?.let {
                    CreatePostMedia(it.file, trackTitle = it.title, trackArtist = it.artist)
                })
                val submitFlow = if (isEditMode) {
                    val postId = editPostId ?: return@launch
                    val keepMediaIds = originalTrack?.let { listOf(it.id) } ?: emptyList()
                    val submitImmediately = {
                        editPostUseCase.execute(postId, text, submissionMedia, keepMediaIds, followersOnly = null)
                    }
                    if (submissionMedia.isEmpty()) submitImmediately()
                    else mediaOutbox.submit(
                        MediaSubmissionCommand.Post(postId, text, null, null, keepMediaIds, music = true),
                        submissionMedia,
                        DeleteContentResult.serializer(),
                        onQueued = { _queuedForUpload.value = true },
                        legacy = submitImmediately,
                    )
                } else {
                    val followers = followersOnly.value
                    val submitImmediately = {
                        createPostUseCase.execute(text, submissionMedia, followers, quotedPostId)
                    }
                    if (submissionMedia.isEmpty()) submitImmediately()
                    else mediaOutbox.submit(
                        MediaSubmissionCommand.Post(null, text, followers, quotedPostId, emptyList(), music = true),
                        submissionMedia,
                        CreatedPost.serializer(),
                        onQueued = { _queuedForUpload.value = true },
                        legacy = submitImmediately,
                    )
                }

                submitFlow.collect { res ->
                    when (res) {
                        is Resource.Loading -> Unit
                        is Resource.Success -> {
                            _error.value = null
                            sPrefManager.markThreadRefreshAfterPost()
                            postDraft.value = ""
                            followersOnly.value = false
                            releaseSelectedTrack()
                            existingTrack.value = null
                            navigateUp(viewModelScope)
                        }
                        is Resource.Error -> {
                            _error.value = res.message.resolveWith(stringResolver)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _error.value = "Failed to upload post. Please try again."
            } finally {
                _isSubmitting.value = false
                _queuedForUpload.value = false
            }
        }
    }

    fun closeScreen() {
        navigateUp(viewModelScope)
    }

    private fun loadQuotedPostPreviewIfNeeded() {
        val quotedPostId = quotedPostId ?: return

        viewModelScope.launch {
            getPostUseCase.execute(quotedPostId).collect { res ->
                when (res) {
                    is Resource.Loading -> {
                        _isQuotedPostLoading.value = true
                        _quotedPostError.value = null
                    }

                    is Resource.Success -> {
                        _isQuotedPostLoading.value = false
                        _quotedPostError.value = null
                        _quotedPost.value = res.data.toQuotedPostPreview()
                    }

                    is Resource.Error -> {
                        _isQuotedPostLoading.value = false
                        _quotedPostError.value = res.message.resolveWith(stringResolver)
                    }
                }
            }
        }
    }

    private fun loadPostForEditing() {
        val postId = editPostId ?: return

        viewModelScope.launch {
            getPostUseCase.execute(postId).collect { res ->
                when (res) {
                    is Resource.Loading -> {
                        _isInitialPostLoading.value = true
                        _error.value = null
                    }

                    is Resource.Success -> {
                        _isInitialPostLoading.value = false
                        _error.value = null
                        postDraft.value = res.data.text
                        existingTrack.value = res.data.media.firstOrNull {
                            it.mime_type.startsWith("audio/", ignoreCase = true)
                        }
                    }

                    is Resource.Error -> {
                        _isInitialPostLoading.value = false
                        _error.value = res.message.resolveWith(stringResolver)
                    }
                }
            }
        }
    }

    override fun clear() {
        super.clear()
        releaseSelectedTrack()
    }

    private fun Post.toQuotedPostPreview(): QuotedPostPreview = QuotedPostPreview(
        id = id,
        text = text,
        author = author,
        created_at = created_at,
        editedAt = editedAt,
        isEdited = isEdited,
        media = media
    )
}
