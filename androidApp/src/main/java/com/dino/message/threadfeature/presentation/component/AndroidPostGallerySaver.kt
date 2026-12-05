package com.dino.message.threadfeature.presentation.component

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.dino.message.corefeature.presentation.platform.saveAndroidMedia
import com.dino.message.threadfeature.domain.model.PostMedia

internal class AndroidPostGallerySaver(
    private val context: Context,
    private val saveDocument: suspend (String, String) -> Uri?,
) : PostGallerySaver {
    override suspend fun save(media: PostMedia): Boolean {
        val video = media.mime_type.startsWith("video/", ignoreCase = true)
        val now = System.currentTimeMillis()
        val primary = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val destination = when {
            video && primary -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            video -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            primary -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val name = if (video) "VID_$now.mp4" else "IMG_$now.jpg"
        val type = if (video) "video/mp4" else "image/jpeg"
        val directory = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        return saveAndroidMedia(context, media.url, destination, name, type, directory, saveDocument)
    }
}
