package com.dino.message.profilefeature.presentation.viewmodel

import com.dino.message.profilefeature.domain.model.Profile
import androidx.compose.runtime.mutableStateOf
import com.dino.message.corefeature.domain.model.AppStringKey
import com.dino.message.corefeature.domain.settings.AppSettingsStore
import com.dino.message.corefeature.domain.system.AppClock
import com.dino.message.profilefeature.domain.model.ProfileMediaUploadPolicy
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.presentation.util.PROFILE_IMAGE_SHAPE_CIRCLE
import com.dino.message.corefeature.presentation.util.hasBadgeAccess
import com.dino.message.corefeature.presentation.util.normalizeProfileImageShape
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.profilefeature.domain.model.ProfileUpdateImage
import com.dino.message.profilefeature.domain.usecase.GetMyProfileUseCase
import com.dino.message.profilefeature.domain.usecase.UpdateMyProfileUseCase
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.UploadMediaCategory
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.dino.message.corefeature.data.upload.MediaUploadProgress
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ProfileEdit(
    val name: String?,
    val bio: String,
    val shape: String?,
    val image: ProfileUpdateImage?,
    val video: ProfileUpdateImage?,
    val removeImage: Boolean,
    val removeVideo: Boolean,
) {
    fun submitWith(update: UpdateMyProfileUseCase) = update.execute(
        name = name, bio = bio, profileImageShape = shape, profileImage = image, profileVideo = video,
        removeProfileImage = removeImage, removeProfileVideo = removeVideo,
    )
}

fun interface ProfileEditUploader {
    fun submit(edit: ProfileEdit, onQueued: () -> Unit): Flow<Resource<Profile>>
}

class EditProfileViewModel constructor(
    private val stringResolver: StringResolver,
    uiEventBus: UiEventBus,
    private val dataStoreUtil: AppSettingsStore,
    private val getMyProfileUseCase: GetMyProfileUseCase,
    private val uploader: ProfileEditUploader,
    private val appClock: AppClock,
) : ScopedStateHolder(),
    HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    val nameDraft = mutableStateOf("")
    val bioDraft = mutableStateOf("")
    val selectedImage = mutableStateOf<ReadableMediaFile?>(null)
    val selectedVideo = mutableStateOf<ReadableMediaFile?>(null)
    val currentProfileImageUrl = mutableStateOf<String?>(null)
    val currentProfileVideoUrl = mutableStateOf<String?>(null)
    val removeProfileImageRequested = mutableStateOf(false)
    val removeProfileVideoRequested = mutableStateOf(false)
    val selectedProfileImageShape = mutableStateOf(PROFILE_IMAGE_SHAPE_CIRCLE)
    val currentProfileBadge = mutableStateOf<String?>(null)

    private var disposed = false
    private val _canEdit = MutableStateFlow(false)
    val canEdit = _canEdit.asStateFlow()
    private val _pickingMedia = MutableStateFlow(false)
    val pickingMedia = _pickingMedia.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _queuedForUpload = MutableStateFlow(false)
    val queuedForUpload = _queuedForUpload.asStateFlow()
    private val _uploadProgress = MutableStateFlow<Float?>(null)
    val uploadProgress = _uploadProgress.asStateFlow()
    private var saveJob: Job? = null

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private val _photoError = MutableStateFlow<String?>(null)
    val photoError = _photoError.asStateFlow()
    private val _videoError = MutableStateFlow<String?>(null)
    val videoError = _videoError.asStateFlow()

    init {
        loadProfile()
    }

    fun onNameChanged(value: String) {
        nameDraft.value = value
        if (_error.value != null) _error.value = null
    }

    fun onBioChanged(value: String) {
        bioDraft.value = value
        if (_error.value != null) _error.value = null
    }

    fun pickMedia(picker: UploadMediaPicker, category: UploadMediaCategory) {
        if (_pickingMedia.value || _isSaving.value) return
        _pickingMedia.value = true
        try {
            picker.pick(setOf(category)) { result ->
                _pickingMedia.value = false
                result.onSuccess { file ->
                    if (file != null) {
                        if (disposed) file.release() else acceptMedia(file, category)
                    }
                }.onFailure { showUnreadableMedia(category) }
            }
        } catch (cancelled: CancellationException) {
            _pickingMedia.value = false
            throw cancelled
        } catch (_: Exception) {
            _pickingMedia.value = false
            showUnreadableMedia(category)
        }
    }

    private fun mediaError(category: UploadMediaCategory) =
        if (category == UploadMediaCategory.Image) _photoError else _videoError

    private fun showUnreadableMedia(category: UploadMediaCategory) {
        if (disposed) return
        val error = if (category == UploadMediaCategory.Image) AppStringKey.ProfilePhotoUnreadable
        else AppStringKey.ProfileVideoUnreadable
        mediaError(category).value = stringResolver.resolve(error)
    }

    private fun acceptMedia(file: ReadableMediaFile, category: UploadMediaCategory) {
        val validation = if (category == UploadMediaCategory.Image) {
            ProfileMediaUploadPolicy.validateImage(file.handle.mimeType)
        } else {
            ProfileMediaUploadPolicy.validateVideo(
                mimeType = file.handle.mimeType,
                sizeBytes = file.handle.sizeBytes,
                durationMs = file.metadata?.durationMs,
                requireDuration = true,
            )
        }
        if (validation != null) {
            file.release()
            mediaError(category).value = validation.resolveWith(stringResolver)
            return
        }
        if (category == UploadMediaCategory.Image) {
            selectedImage.value?.release?.invoke()
            selectedImage.value = file
            removeProfileImageRequested.value = false
        } else {
            selectedVideo.value?.release?.invoke()
            selectedVideo.value = file
            removeProfileVideoRequested.value = false
        }
        mediaError(category).value = null
        _error.value = null
    }

    fun removeProfileImage() {
        selectedImage.value?.release?.invoke()
        selectedImage.value = null
        currentProfileImageUrl.value = null
        removeProfileImageRequested.value = true
        _photoError.value = null
        _error.value = null
    }

    fun removeProfileVideo() {
        selectedVideo.value?.release?.invoke()
        selectedVideo.value = null
        currentProfileVideoUrl.value = null
        removeProfileVideoRequested.value = true
        _videoError.value = null
        _error.value = null
    }

    fun onProfileImageShapeSelected(shape: String) {
        selectedProfileImageShape.value = normalizeProfileImageShape(shape)
    }

    fun closeScreen() {
        if (_isSaving.value) return
        navigateUp(viewModelScope)
    }

    fun saveProfile() {
        if (_isSaving.value || !_canEdit.value || _pickingMedia.value) return
        _isSaving.value = true

        _uploadProgress.value = null
        _error.value = null
        saveJob = viewModelScope.launch {
            val edit = ProfileEdit(
                name = nameDraft.value.trim().ifEmpty { null },
                bio = bioDraft.value,
                shape = selectedProfileImageShape.value.takeIf { hasBadgeAccess(currentProfileBadge.value) },
                image = selectedImage.value?.let(::ProfileUpdateImage),
                video = selectedVideo.value?.let(::ProfileUpdateImage),
                removeImage = removeProfileImageRequested.value,
                removeVideo = removeProfileVideoRequested.value,
            )
            try {
                withContext(MediaUploadProgress { _uploadProgress.value = it }) {
                    uploader.submit(edit) { _queuedForUpload.value = true }.collect { result ->
                        when (result) {
                            is Resource.Success -> navigateUp(viewModelScope)
                            is Resource.Loading -> Unit
                            is Resource.Error -> _error.value = when (result.httpStatus) {
                                503 -> stringResolver.resolve(if (edit.image != null || edit.video != null) {
                                    AppStringKey.ProfileMediaUnavailable
                                } else AppStringKey.ProfileSaveFailed)
                                500 -> stringResolver.resolve(AppStringKey.ProfileSaveFailed)
                                else -> result.message.resolveWith(stringResolver)
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _error.value = stringResolver.resolve(AppStringKey.ProfileSaveFailed)
            } finally {
                _isSaving.value = false
                _queuedForUpload.value = false
            }
        }
    }

    fun cancelSave() {
        if (!_queuedForUpload.value) saveJob?.cancel()
    }

    fun retryLoad() {
        if (!_isLoading.value && !_canEdit.value) loadProfile()
    }

    private fun loadProfile() = viewModelScope.launch {
        getMyProfileUseCase.execute().collect { res ->
            when (res) {
                is Resource.Success -> {
                    _isLoading.value = false
                    _canEdit.value = true
                    nameDraft.value = res.data.name.orEmpty()
                    bioDraft.value = res.data.bio.orEmpty()
                    currentProfileImageUrl.value = res.data.profile_image_url
                    selectedProfileImageShape.value = normalizeProfileImageShape(res.data.profile_image_shape)
                    currentProfileBadge.value = res.data.badge
                    currentProfileVideoUrl.value = res.data.profile_video_url
                    removeProfileImageRequested.value = false
                    removeProfileVideoRequested.value = false
                    dataStoreUtil.saveBadgeAccessCache(
                        hasBadge = hasBadgeAccess(res.data.badge),
                        syncedAtEpochMillis = appClock.currentTimeMillis(),
                    )
                    _error.value = null
                }

                is Resource.Loading -> {
                    _isLoading.value = true
                }

                is Resource.Error -> {
                    _isLoading.value = false
                    _error.value = res.message.resolveWith(stringResolver)
                }
            }
        }
    }

    override fun clear() {
        disposed = true
        super.clear()
        val files = listOfNotNull(selectedImage.value, selectedVideo.value)
        val job = saveJob
        if (job == null) files.forEach { it.release() }
        else job.invokeOnCompletion { files.forEach { it.release() } }
    }
}
