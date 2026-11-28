package com.dino.message.corefeature.data.upload

import io.ktor.client.plugins.onUpload
import io.ktor.client.request.HttpRequestBuilder
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

class MediaUploadProgress(
    val report: (Float?) -> Unit,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<MediaUploadProgress>
}

internal suspend fun currentMediaUploadProgress(): MediaUploadProgress? = coroutineContext[MediaUploadProgress]

internal fun HttpRequestBuilder.trackMediaUpload(progress: MediaUploadProgress?) {
    if (progress == null) return
    onUpload { sent, total ->
        progress.report(total?.takeIf { it > 0 }?.let { (sent.toDouble() / it).toFloat().coerceIn(0f, 1f) })
    }
}
