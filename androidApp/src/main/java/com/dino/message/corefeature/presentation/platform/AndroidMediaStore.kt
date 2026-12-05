package com.dino.message.corefeature.presentation.platform

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.CompletableDeferred
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberAndroidSaveDocument(): suspend (String, String) -> Uri? {
    val pending = remember { arrayOfNulls<CompletableDeferred<Uri?>>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        pending[0]?.complete(result.data?.data.takeIf { result.resultCode == Activity.RESULT_OK })
        pending[0] = null
    }
    return remember(launcher) {
        save@{ name, mimeType ->
            if (pending[0] != null) return@save null
            val result = CompletableDeferred<Uri?>()
            pending[0] = result
            try {
                launcher.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = mimeType
                    putExtra(Intent.EXTRA_TITLE, name)
                })
            } catch (error: Exception) {
                pending[0] = null
                throw error
            }
            result.await()
        }
    }
}

internal suspend fun saveAndroidMedia(
    context: Context,
    sourceUrl: String,
    destination: Uri,
    name: String,
    mimeType: String,
    directory: String,
    saveDocument: suspend (String, String) -> Uri?,
): Boolean {
    val document = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        withContext(Dispatchers.Main.immediate) { saveDocument(name, mimeType) } ?: return false
    } else null
    return withContext(Dispatchers.IO) {
        writeAndroidMedia(context, sourceUrl, destination, name, mimeType, directory, document)
    }
}

private fun writeAndroidMedia(
    context: Context,
    sourceUrl: String,
    destination: Uri,
    name: String,
    mimeType: String,
    directory: String,
    document: Uri?,
): Boolean {
    val resolver = context.contentResolver
    val metadata = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$directory/SecMessage")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
    }
    val source = when {
        sourceUrl.startsWith("content://", ignoreCase = true) ||
            sourceUrl.startsWith("file://", ignoreCase = true) -> resolver.openInputStream(Uri.parse(sourceUrl))
        else -> URL(sourceUrl).openStream()
    } ?: return false
    source.use { input ->
        val output = document ?: resolver.insert(destination, metadata) ?: return false
        var saved = false
        try {
            resolver.openOutputStream(output)?.use { input.copyTo(it) } ?: return false
            if (document == null) {
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                if (resolver.update(output, ready, null, null) == 0) return false
            }
            saved = true
            return true
        } finally {
            if (!saved) runCatching { resolver.delete(output, null, null) }
        }
    }
}
