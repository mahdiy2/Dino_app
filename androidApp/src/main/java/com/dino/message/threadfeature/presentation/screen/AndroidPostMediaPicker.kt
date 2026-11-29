package com.dino.message.threadfeature.presentation.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.dino.message.R
import com.dino.message.chatfeature.presentation.component.MediaAccessLevel
import com.dino.message.chatfeature.presentation.component.MediaPermissionHandler
import com.dino.message.corefeature.data.upload.toPlatformMediaReference
import com.dino.message.corefeature.domain.upload.PlatformMediaMetadata
import com.dino.message.corefeature.domain.upload.PlatformMediaResolver
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.threadfeature.presentation.viewmodel.CreatePostViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
internal fun rememberAndroidPostMediaPicker(): PostMediaPicker {
    val context = LocalContext.current
    val resolver = koinInject<PlatformMediaResolver>()
    val scope = rememberCoroutineScope()
    val pending = remember { arrayOfNulls<(Result<List<ReadableMediaFile>>) -> Unit>(1) }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(CreatePostViewModel.MAX_MEDIA_FILES_PER_POST)
    ) { uris ->
        val result = pending[0] ?: return@rememberLauncherForActivityResult
        scope.launch {
            val files = withContext(Dispatchers.IO) {
                runCatching {
                    uris.map { uri ->
                        val picked = resolver.resolvePickedMedia(uri.toPlatformMediaReference())
                        resolver.readableMediaFile(picked.reference, picked.displayName, picked.mimeType, picked.sizeBytes)
                            .copy(metadata = PlatformMediaMetadata(durationMs = picked.durationMs))
                    }
                }
            }
            pending[0] = null
            result(files)
        }
    }
    fun launchPicker() {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (MediaPermissionHandler.resolveAccessLevel(grants) == MediaAccessLevel.DENIED) {
            val callback = pending[0]
            pending[0] = null
            callback?.invoke(Result.failure(IllegalStateException(context.getString(R.string.create_post_media_permission_required))))
        } else {
            launchPicker()
        }
    }
    return remember(picker, permissions, context) {
        PostMediaPicker { callback ->
            check(pending[0] == null) { "A post media selection is already pending" }
            pending[0] = callback
            try {
                if (MediaPermissionHandler.checkAccessLevel(context) != MediaAccessLevel.DENIED) launchPicker()
                else permissions.launch(MediaPermissionHandler.getRequiredPermissions())
            } catch (error: Exception) {
                pending[0] = null
                callback(Result.failure(error))
            }
        }
    }
}
