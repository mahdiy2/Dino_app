package com.dino.message.chatfeature.domain.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class MessageAttachment(
    val type: String,
    val url: String? = null,
    @JsonNames("mime_type") val mimeType: String? = null,
    @JsonNames("file_name") val fileName: String? = null,
    @JsonNames("size_bytes") val sizeBytes: Long? = null,
    @JsonNames("object_name") val objectName: String? = null,
    @JsonNames("story_id") val storyId: Long? = null,
    @JsonNames("story_link") val storyLink: String? = null,
    @JsonNames("story_media_type") val storyMediaType: String? = null,
    @JsonNames("story_media_url") val storyMediaUrl: String? = null,
    @JsonNames("story_reference_preview") val storyReferencePreview: StoryReferencePreview? = null
)

@Serializable
data class StoryReferencePreview(
    val storyId: Long? = null,
    val mediaType: String? = null,
    val mediaUrl: String? = null
)
