package com.dino.message.profilefeature.domain.model

import com.dino.message.corefeature.domain.model.AppStringKey
import com.dino.message.corefeature.domain.model.StringResourceContent
import com.dino.message.corefeature.domain.model.asStringResourceContent
import com.dino.message.corefeature.domain.upload.MediaMimePolicy
import com.dino.message.corefeature.domain.upload.UploadMediaCategory

object ProfileMediaUploadPolicy {
    private const val MAX_VIDEO_SIZE_BYTES = 15L * 1024L * 1024L
    private const val MAX_VIDEO_DURATION_MS = 5_000L

    fun validateImage(mimeType: String): StringResourceContent? =
        MediaMimePolicy.validateUploadMimeType(mimeType, setOf(UploadMediaCategory.Image))
            ?.let { AppStringKey.ProfilePhotoUnsupported.asStringResourceContent() }

    fun validateVideo(
        mimeType: String,
        sizeBytes: Long?,
        durationMs: Long?,
        requireDuration: Boolean = false,
    ): StringResourceContent? {
        val mime = MediaMimePolicy.normalizeMimeType(mimeType)
        if (MediaMimePolicy.validateUploadMimeType(mime, setOf(UploadMediaCategory.Video)) != null) {
            return AppStringKey.ProfileVideoUnsupported.asStringResourceContent()
        }
        if (mime == "video/mp4" || mime == "video/quicktime") {
            if (durationMs == null && requireDuration) {
                return AppStringKey.ProfileVideoDurationUnknown.asStringResourceContent()
            }
            if (durationMs != null && durationMs > MAX_VIDEO_DURATION_MS) {
                return AppStringKey.ProfileVideoTooLong.asStringResourceContent()
            }
        }
        if (sizeBytes != null && sizeBytes > MAX_VIDEO_SIZE_BYTES) {
            return AppStringKey.ProfileVideoTooLarge.asStringResourceContent()
        }
        return null
    }
}
