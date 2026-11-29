package com.dino.message.corefeature.presentation.platform

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun saveAndroidMedia(
    context: Context,
    sourceUrl: String,
    destination: Uri,
    name: String,
    mimeType: String,
    directory: String,
): Boolean = withContext(Dispatchers.IO) {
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
    } ?: return@withContext false
    source.use { input ->
        val output = resolver.insert(destination, metadata) ?: return@withContext false
        var saved = false
        try {
            resolver.openOutputStream(output)?.use { input.copyTo(it) } ?: return@withContext false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                if (resolver.update(output, ready, null, null) == 0) return@withContext false
            }
            saved = true
            true
        } finally {
            if (!saved) resolver.delete(output, null, null)
        }
    }
}
