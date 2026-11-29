package com.dino.message.chatfeature.presentation.screen

import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dino.message.chatfeature.presentation.component.MediaAccessLevel
import com.dino.message.chatfeature.presentation.component.MediaPermissionHandler
import com.dino.message.chatfeature.presentation.component.MobileConversationPlatform
import com.dino.message.corefeature.data.upload.AndroidUploadContentProvider
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.UploadMediaCategory
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import org.koin.compose.koinInject
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun rememberAndroidConversationPlatform(): MobileConversationPlatform {
    val context = LocalContext.current
    val provider = koinInject<AndroidUploadContentProvider>()
    val pending = remember { arrayOfNulls<(Result<ReadableMediaFile?>) -> Unit>(1) }
    val selected = remember { arrayOfNulls<UploadMediaCategory>(1) }
    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val callback = pending[0]
        pending[0] = null
        selected[0] = null
        callback?.invoke(runCatching { uri?.let { provider.readableMediaFile(it) } })
    }

    fun openPicker() {
        val type = if (selected[0] == UploadMediaCategory.Video) ActivityResultContracts.PickVisualMedia.VideoOnly
            else ActivityResultContracts.PickVisualMedia.ImageOnly
        attachmentPicker.launch(PickVisualMediaRequest(type))
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (MediaPermissionHandler.resolveAccessLevel(grants) != MediaAccessLevel.DENIED) {
            openPicker()
        } else {
            val callback = pending[0]
            pending[0] = null
            selected[0] = null
            callback?.invoke(Result.failure(IllegalStateException()))
        }
    }

    val picker = remember(attachmentPicker, permissions, context) {
        UploadMediaPicker { types, callback ->
            check(pending[0] == null) { "A conversation media selection is already pending" }
            pending[0] = callback
            selected[0] = types.single()
            try {
                if (MediaPermissionHandler.checkAccessLevel(context) != MediaAccessLevel.DENIED) openPicker()
                else permissions.launch(MediaPermissionHandler.getRequiredPermissions())
            } catch (error: Exception) {
                if (callback === pending[0]) {
                    pending[0] = null
                    selected[0] = null
                }
                callback(Result.failure(error))
            }
        }
    }
    return remember(picker) {
        MobileConversationPlatform(
            picker, resizeForKeyboard = { ResizeForChatKeyboard() },
            formatTimestamp = ::formatChatTimestamp,
            supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
        )
    }
}

@Composable
private fun ResizeForChatKeyboard() {
    val activity = LocalContext.current as? Activity ?: return
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> WindowKeyboardController.enableResize(activity)
                Lifecycle.Event.ON_PAUSE -> WindowKeyboardController.restore(activity)
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        if (owner.lifecycle.currentState == Lifecycle.State.RESUMED) WindowKeyboardController.enableResize(activity)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            WindowKeyboardController.restore(activity)
        }
    }
}

private fun formatChatTimestamp(timestamp: String): String = runCatching {
    val instant = Instant.parse(timestamp)
    val short = Duration.between(instant, Instant.now()) < Duration.ofDays(1)
    instant.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(if (short) "HH:mm" else "yyyy-MM-dd HH:mm"))
}.getOrDefault(timestamp)
