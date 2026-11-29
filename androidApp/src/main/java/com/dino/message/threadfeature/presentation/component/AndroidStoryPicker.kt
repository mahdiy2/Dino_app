package com.dino.message.threadfeature.presentation.component

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.dino.message.corefeature.data.upload.AndroidUploadContentProvider
import com.dino.message.corefeature.data.upload.MediaFileResolver
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import org.koin.compose.koinInject

@Composable
internal fun rememberAndroidStoryPicker(): UploadMediaPicker {
    val resolver = LocalContext.current.contentResolver
    val provider = koinInject<AndroidUploadContentProvider>()
    val pending = remember { arrayOfNulls<(Result<ReadableMediaFile?>) -> Unit>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val callback = pending[0] ?: return@rememberLauncherForActivityResult
        pending[0] = null
        callback(runCatching {
            uri?.let {
                val name = MediaFileResolver.queryDisplayName(resolver, uri)
                    ?: uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "story_media" }
                    ?: "story_media"
                val mimeType = MediaFileResolver.resolveMimeType(resolver, uri, name)
                provider.readableMediaFile(uri, displayName = name, mimeType = mimeType)
            }
        })
    }
    return remember(launcher) {
        UploadMediaPicker { _, result ->
            check(pending[0] == null) { "A story picker request is already pending" }
            pending[0] = result
            try {
                launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            } catch (error: Exception) {
                pending[0] = null
                result(Result.failure(error))
            }
        }
    }
}
