package com.dino.message.corefeature.data.upload

import com.dino.message.threadfeature.domain.model.CreatePostMedia

internal fun stagedMetadata(media: CreatePostMedia, bytes: Long) = StagedMedia(
    media.fileName, media.mimeType, bytes, media.file.metadata?.durationMs, media.trackTitle, media.trackArtist,
)
